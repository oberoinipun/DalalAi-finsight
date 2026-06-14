package com.finsight.agent;

import com.finsight.config.FinSightProperties;
import com.finsight.domain.Alert;
import com.finsight.domain.AlertType;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.RiskAnalysis;
import com.finsight.domain.RiskLevel;
import com.finsight.kafka.FinsightEventPublisher;
import com.finsight.kafka.FinsightTopics;
import com.finsight.progress.ProgressPublisher;
import com.finsight.repository.AlertRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent 4 — Alert &amp; Notification.
 *
 * <p>Compares the run's data and AI verdicts against configured thresholds and raises
 * alerts on breaches (large price move, volume spike, high AI risk score). Alerts are
 * persisted to the audit log and pushed to Slack and/or email when those channels are
 * configured.
 */
@Component
public class AlertAgent {

    private static final Logger log = LoggerFactory.getLogger(AlertAgent.class);

    private final FinSightProperties.Alerts config;
    private final AlertRepository alertRepository;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final RestClient restClient;
    private final ProgressPublisher progress;
    private final FinsightEventPublisher events;
    private final String currency;

    public AlertAgent(FinSightProperties properties,
                      AlertRepository alertRepository,
                      ObjectProvider<JavaMailSender> mailSenderProvider,
                      RestClient.Builder restClientBuilder,
                      ProgressPublisher progress,
                      FinsightEventPublisher events) {
        this.config = properties.alerts();
        this.alertRepository = alertRepository;
        this.mailSenderProvider = mailSenderProvider;
        this.restClient = restClientBuilder.build();
        this.progress = progress;
        this.events = events;
        this.currency = properties.market().currencySymbol();
    }

    public List<Alert> evaluate(String runId,
                                List<MarketSnapshot> snapshots,
                                List<RiskAnalysis> analyses) {
        Map<String, RiskAnalysis> riskBySymbol = new java.util.HashMap<>();
        analyses.forEach(a -> riskBySymbol.put(a.getSymbol(), a));

        List<Alert> alerts = new ArrayList<>();
        for (MarketSnapshot s : snapshots) {
            RiskAnalysis risk = riskBySymbol.get(s.getSymbol());

            double absMove = Math.abs(s.getChangePercent());
            if (absMove >= config.priceChangePercent()) {
                alerts.add(build(runId, s, AlertType.PRICE_MOVE, severityForMove(absMove),
                        "%s moved %.2f%% (threshold %.1f%%) to %s%.2f"
                                .formatted(s.getSymbol(), s.getChangePercent(), config.priceChangePercent(), currency, s.getCurrentPrice()),
                        config.priceChangePercent(), s.getChangePercent()));
            }

            if (s.getVolumeMultiple() >= config.volumeSpikeMultiple()) {
                alerts.add(build(runId, s, AlertType.VOLUME_SPIKE, severityForVolume(s.getVolumeMultiple()),
                        "%s volume at %.1fx average (threshold %.1fx)"
                                .formatted(s.getSymbol(), s.getVolumeMultiple(), config.volumeSpikeMultiple()),
                        config.volumeSpikeMultiple(), s.getVolumeMultiple()));
            }

            if (risk != null && risk.getRiskScore() >= config.riskScoreThreshold()) {
                alerts.add(build(runId, s, AlertType.HIGH_RISK_SCORE, risk.getRiskLevel(),
                        "%s AI risk score %d/100 (threshold %d) — %s"
                                .formatted(s.getSymbol(), risk.getRiskScore(), config.riskScoreThreshold(), risk.getRecommendation()),
                        config.riskScoreThreshold(), risk.getRiskScore()));
            }
        }

        if (alerts.isEmpty()) {
            log.info("Alert Agent: no threshold breaches");
            return List.of();
        }

        alerts.forEach(a -> {
            progress.alert(a.getSymbol(), "⚠ " + a.getMessage());
            events.publish(FinsightTopics.ALERTS, Map.of(
                    "symbol", a.getSymbol(), "type", a.getType().name(),
                    "severity", a.getSeverity().name(), "message", a.getMessage()));
        });
        List<String> channels = dispatch(alerts);
        alerts.forEach(a -> {
            a.setChannelsDelivered(channels);
            a.setDelivered(!channels.isEmpty());
        });
        List<Alert> saved = alertRepository.saveAll(alerts);
        log.info("Alert Agent: raised {} alerts, delivered via {}", saved.size(),
                channels.isEmpty() ? "log only" : channels);
        return saved;
    }

    private Alert build(String runId, MarketSnapshot s, AlertType type, RiskLevel severity,
                        String message, double threshold, double actual) {
        return Alert.builder()
                .symbol(s.getSymbol())
                .companyName(s.getCompanyName())
                .type(type)
                .severity(severity)
                .message(message)
                .threshold(threshold)
                .actualValue(actual)
                .runId(runId)
                .createdAt(Instant.now())
                .build();
    }

    /** Send a single digest to each configured channel; returns the channels that succeeded. */
    private List<String> dispatch(List<Alert> alerts) {
        List<String> delivered = new ArrayList<>();
        String digest = buildDigest(alerts);

        if (config.slackEnabled() && sendSlack(digest)) {
            delivered.add("slack");
        }
        if (config.emailEnabled() && sendEmail(digest, alerts.size())) {
            delivered.add("email");
        }
        return delivered;
    }

    private String buildDigest(List<Alert> alerts) {
        StringBuilder sb = new StringBuilder();
        sb.append(":rotating_light: *DalalAI Alerts* — ").append(alerts.size()).append(" breach(es)\n");
        for (Alert a : alerts) {
            sb.append("• [").append(a.getSeverity()).append("] ").append(a.getMessage()).append("\n");
        }
        return sb.toString();
    }

    private boolean sendSlack(String text) {
        try {
            restClient.post()
                    .uri(config.slackWebhookUrl())
                    .body(Map.of("text", text))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (Exception e) {
            log.warn("Slack delivery failed: {}", e.getMessage());
            return false;
        }
    }

    private boolean sendEmail(String body, int count) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null) {
            return false;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setTo(config.emailTo());
            msg.setSubject("DalalAI: " + count + " risk alert(s)");
            msg.setText(body);
            sender.send(msg);
            return true;
        } catch (Exception e) {
            log.warn("Email delivery failed: {}", e.getMessage());
            return false;
        }
    }

    private RiskLevel severityForMove(double absMove) {
        if (absMove >= 9) return RiskLevel.CRITICAL;
        if (absMove >= 6) return RiskLevel.HIGH;
        return RiskLevel.MEDIUM;
    }

    private RiskLevel severityForVolume(double mult) {
        if (mult >= 3.5) return RiskLevel.HIGH;
        return RiskLevel.MEDIUM;
    }
}
