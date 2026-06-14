package com.finsight.analyzer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.config.FinSightProperties;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * Shared LLM access with pluggable provider selection (Groq → Claude → none) and tolerant
 * JSON parsing of structured responses. Used by the AI agents so provider logic lives in one place.
 */
@Service
public class LlmService {

    private final ObjectProvider<AnthropicChatModel> anthropicProvider;
    private final ObjectProvider<OpenAiChatModel> openAiProvider;
    private final ObjectMapper objectMapper;
    private final String provider;
    private final String modelName;

    public LlmService(ObjectProvider<AnthropicChatModel> anthropicProvider,
                      ObjectProvider<OpenAiChatModel> openAiProvider,
                      ObjectMapper objectMapper,
                      FinSightProperties properties,
                      @Value("${spring.ai.anthropic.api-key:}") String anthropicKey,
                      @Value("${spring.ai.openai.api-key:}") String groqKey,
                      @Value("${spring.ai.anthropic.chat.options.model:claude-sonnet-4-6}") String claudeModel,
                      @Value("${spring.ai.openai.chat.options.model:llama-3.3-70b-versatile}") String groqModel) {
        this.anthropicProvider = anthropicProvider;
        this.openAiProvider = openAiProvider;
        this.objectMapper = objectMapper;

        String configured = properties.analyzer().provider();
        String choice = configured == null ? "auto" : configured.toLowerCase(Locale.ROOT).trim();
        boolean hasGroq = StringUtils.hasText(groqKey), hasClaude = StringUtils.hasText(anthropicKey);
        this.provider = switch (choice) {
            case "groq" -> hasGroq ? "groq" : "heuristic";
            case "claude" -> hasClaude ? "claude" : "heuristic";
            case "heuristic" -> "heuristic";
            default -> hasGroq ? "groq" : hasClaude ? "claude" : "heuristic";
        };
        this.modelName = switch (provider) {
            case "groq" -> groqModel;
            case "claude" -> claudeModel;
            default -> "heuristic-v1";
        };
    }

    public boolean isLive() {
        return !"heuristic".equals(provider);
    }

    public String provider() {
        return provider;
    }

    public String modelName() {
        return modelName;
    }

    /** Call the model and parse its JSON reply into {@code type}. Throws if no live model. */
    public <T> T structured(String systemPrompt, String userPrompt, Class<T> type) {
        ChatModel chatModel = "groq".equals(provider) ? openAiProvider.getIfAvailable() : anthropicProvider.getIfAvailable();
        if (chatModel == null) {
            throw new IllegalStateException("No ChatModel available for provider " + provider);
        }
        String raw = ChatClient.create(chatModel).prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .call()
                .content();
        return parse(raw, type);
    }

    private <T> T parse(String raw, Class<T> type) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Empty model response");
        }
        int start = raw.indexOf('{'), end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON object in model response");
        }
        try {
            return objectMapper.readValue(raw.substring(start, end + 1), type);
        } catch (Exception e) {
            throw new IllegalStateException("Could not parse model JSON: " + e.getMessage(), e);
        }
    }
}
