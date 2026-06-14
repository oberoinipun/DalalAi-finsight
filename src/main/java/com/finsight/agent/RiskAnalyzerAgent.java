package com.finsight.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.analyzer.HeuristicAnalyzer;
import com.finsight.analyzer.LlmAnalysis;
import com.finsight.compliance.ComplianceAuditService;
import com.finsight.config.FinSightProperties;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.RiskAnalysis;
import com.finsight.domain.RiskLevel;
import com.finsight.progress.ProgressPublisher;
import com.finsight.repository.RiskAnalysisRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Agent 2 — Risk Analyzer.
 *
 * <p>Reads a market snapshot and produces a structured risk assessment using a pluggable
 * AI backend selected at startup:
 * <ul>
 *   <li><b>groq</b> — Llama 3.3 70B via Groq's free OpenAI-compatible API,</li>
 *   <li><b>claude</b> — Anthropic Claude via Spring AI,</li>
 *   <li><b>heuristic</b> — deterministic rule-based fallback (no credentials needed).</li>
 * </ul>
 * With {@code provider: auto} it picks Groq if a key is present, else Claude, else the
 * heuristic. The chosen backend is recorded on every {@link RiskAnalysis} for transparency.
 */
@Component
public class RiskAnalyzerAgent {

    private static final Logger log = LoggerFactory.getLogger(RiskAnalyzerAgent.class);

    private static final String SYSTEM_PROMPT = """
            You are a senior equity risk analyst at an investment firm. Given a single
            company's daily market snapshot, assess its near-term risk objectively and
            concisely. Base the risk score on the magnitude of the price move, abnormal
            volume, and news sentiment. Be precise and avoid hedging language. Respond
            ONLY with the requested structured data.
            """;

    private final ObjectProvider<AnthropicChatModel> anthropicProvider;
    private final ObjectProvider<OpenAiChatModel> openAiProvider;
    private final HeuristicAnalyzer heuristicAnalyzer;
    private final RiskAnalysisRepository repository;
    private final ObjectMapper objectMapper;
    private final ProgressPublisher progress;
    private final ComplianceAuditService audit;

    /** Resolved backend: "groq", "claude", or "heuristic". */
    private final String provider;
    private final String modelName;

    public RiskAnalyzerAgent(ObjectProvider<AnthropicChatModel> anthropicProvider,
                             ObjectProvider<OpenAiChatModel> openAiProvider,
                             HeuristicAnalyzer heuristicAnalyzer,
                             RiskAnalysisRepository repository,
                             ObjectMapper objectMapper,
                             ProgressPublisher progress,
                             ComplianceAuditService audit,
                             FinSightProperties properties,
                             @Value("${spring.ai.anthropic.api-key:}") String anthropicKey,
                             @Value("${spring.ai.openai.api-key:}") String groqKey,
                             @Value("${spring.ai.anthropic.chat.options.model:claude-sonnet-4-6}") String claudeModel,
                             @Value("${spring.ai.openai.chat.options.model:llama-3.3-70b-versatile}") String groqModel) {
        this.anthropicProvider = anthropicProvider;
        this.openAiProvider = openAiProvider;
        this.heuristicAnalyzer = heuristicAnalyzer;
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.progress = progress;
        this.audit = audit;

        this.provider = resolveProvider(properties.analyzer().provider(),
                StringUtils.hasText(groqKey), StringUtils.hasText(anthropicKey),
                properties.analyzer().mockWhenNoKey());
        this.modelName = switch (provider) {
            case "groq" -> groqModel;
            case "claude" -> claudeModel;
            default -> "heuristic-v1";
        };
        log.info("RiskAnalyzerAgent initialised with provider={} (model={})", provider, modelName);
    }

    private static String resolveProvider(String configured, boolean hasGroq, boolean hasClaude, boolean mockWhenNoKey) {
        String choice = configured == null ? "auto" : configured.toLowerCase(Locale.ROOT).trim();
        return switch (choice) {
            case "groq" -> hasGroq ? "groq" : "heuristic";
            case "claude" -> hasClaude ? "claude" : "heuristic";
            case "heuristic" -> "heuristic";
            default -> hasGroq ? "groq" : hasClaude ? "claude" : "heuristic"; // auto
        };
    }

    /** Analyze every snapshot and persist the results. */
    public List<RiskAnalysis> analyzeAll(List<MarketSnapshot> snapshots) {
        log.info("Risk Analyzer: assessing {} snapshots via {}", snapshots.size(), provider);
        return snapshots.stream().map(this::analyzeOne).toList();
    }

    public RiskAnalysis analyzeOne(MarketSnapshot snapshot) {
        LlmAnalysis analysis;
        boolean mock = "heuristic".equals(provider);
        String model = modelName;

        if (mock) {
            analysis = heuristicAnalyzer.analyze(snapshot);
        } else {
            try {
                analysis = callLlm(snapshot);
            } catch (Exception e) {
                log.warn("{} analysis failed for {} ({}); falling back to heuristic",
                        provider, snapshot.getSymbol(), e.getMessage());
                analysis = heuristicAnalyzer.analyze(snapshot);
                mock = true;
                model = "heuristic-v1 (fallback)";
            }
        }

        int score = Math.max(0, Math.min(100, analysis.riskScore()));
        RiskAnalysis result = RiskAnalysis.builder()
                .symbol(snapshot.getSymbol())
                .companyName(snapshot.getCompanyName())
                .snapshotId(snapshot.getId())
                .riskScore(score)
                .riskLevel(RiskLevel.fromScore(score))
                .signals(analysis.signals())
                .summary(analysis.summary())
                .recommendation(analysis.recommendation())
                .sentiment(analysis.sentiment())
                .model(model)
                .mock(mock)
                .analyzedAt(Instant.now())
                .build();
        RiskAnalysis saved = repository.save(result);
        progress.company("Risk Analyzer", saved.getSymbol(),
                "Analyzed %s → risk %d (%s), %s".formatted(
                        saved.getSymbol(), saved.getRiskScore(), saved.getRiskLevel(), saved.getSentiment()));
        // Immutable compliance trail for every AI output.
        audit.record("AI_RISK_ANALYSIS", saved.getSymbol(), saved.getModel(),
                "Risk %d (%s), %s — %s".formatted(
                        saved.getRiskScore(), saved.getRiskLevel(), saved.getSentiment(), saved.getRecommendation()));
        return saved;
    }

    private static final String FORMAT_INSTRUCTION = """

            Respond with ONLY a single JSON object — no markdown, no code fences, no commentary
            before or after. Use exactly these keys:
            {
              "riskScore": <integer 0-100>,
              "signals": [<3-5 short strings>],
              "summary": "<one concise analyst paragraph>",
              "recommendation": "<short actionable recommendation>",
              "sentiment": "POSITIVE" | "NEUTRAL" | "NEGATIVE"
            }
            """;

    private LlmAnalysis callLlm(MarketSnapshot s) {
        ChatModel chatModel = "groq".equals(provider)
                ? openAiProvider.getIfAvailable()
                : anthropicProvider.getIfAvailable();
        if (chatModel == null) {
            throw new IllegalStateException("No ChatModel available for provider " + provider);
        }

        String userPrompt = """
                Company: %s (%s)
                Current price: %.2f
                Previous close: %.2f
                Daily change: %.2f%%
                Day range: %.2f - %.2f
                Volume: %d (%.1fx 30-day average)
                Recent headlines:
                %s
                """.formatted(
                s.getCompanyName(), s.getSymbol(),
                s.getCurrentPrice(), s.getPreviousClose(), s.getChangePercent(),
                s.getDayLow(), s.getDayHigh(),
                s.getVolume(), s.getVolumeMultiple(),
                s.getNewsHeadlines() == null || s.getNewsHeadlines().isEmpty()
                        ? "- (none)"
                        : "- " + String.join("\n- ", s.getNewsHeadlines()));

        String raw = ChatClient.create(chatModel)
                .prompt()
                .system(SYSTEM_PROMPT)
                .user(userPrompt + FORMAT_INSTRUCTION)
                .call()
                .content();

        return parse(raw);
    }

    /** Tolerant JSON extraction — handles code fences and surrounding prose. */
    private LlmAnalysis parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Empty model response");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON object in model response");
        }
        String json = raw.substring(start, end + 1);
        try {
            return objectMapper.readValue(json, LlmAnalysis.class);
        } catch (Exception e) {
            throw new IllegalStateException("Could not parse model JSON: " + e.getMessage(), e);
        }
    }
}
