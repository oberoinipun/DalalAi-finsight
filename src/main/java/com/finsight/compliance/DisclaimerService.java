package com.finsight.compliance;

import org.springframework.stereotype.Service;

/**
 * SEBI-compliance disclaimer engine. Every AI-generated output that reaches a user must
 * carry the mandatory "not investment advice" language; this is the single source of it.
 */
@Service
public class DisclaimerService {

    private static final String DISCLAIMER =
            "DISCLAIMER: DalalAI is a research and educational tool. The information and "
            + "AI-generated analysis shown here are NOT investment advice and not a recommendation "
            + "to buy or sell any security. Investments in securities markets are subject to market "
            + "risks; read all related documents carefully. Past performance is not indicative of "
            + "future results. Consult a SEBI-registered investment adviser before investing.";

    public String text() {
        return DISCLAIMER;
    }

    /** Append the disclaimer to a block of AI-generated text. */
    public String append(String content) {
        return content + "\n\n" + DISCLAIMER;
    }
}
