package com.psar.ai.service.memory;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Deliberately narrow slot grammar. Never retain the raw request or execute a tool from state. */
public record SessionState(String workflowVersion, long revision, UUID lastCommittedTurn,
                           String step, String category, Integer budgetUsd) {
    private static final Pattern AMOUNT = Pattern.compile("(?i)^(?:budget |ថវិកា )?\\$?([1-9][0-9]{0,5})(?: usd| ដុល្លារ)?$");

    public SessionState {
        if (!"Laptop".equals(category) || revision < 1 || lastCommittedTurn == null
                || (budgetUsd != null && (budgetUsd <= 0 || budgetUsd > 999999))
                || !(budgetUsd == null ? "COLLECT_BUDGET" : "READY_TO_SEARCH").equals(step)) {
            throw new IllegalArgumentException("Invalid product search state");
        }
    }

    static boolean laptop(String text) {
        return text.toLowerCase(Locale.ROOT).contains("laptop") || text.contains("កុំព្យូទ័រយួរដៃ");
    }

    static SessionState advance(SessionState prior, Workflow workflow, String text, long revision, UUID turn) {
        if (laptop(text)) return new SessionState(workflow.version(), revision, turn, "COLLECT_BUDGET", "Laptop", null);
        if (prior == null || !workflow.version().equals(prior.workflowVersion()) || prior.revision() != revision - 1) return null;
        var amount = AMOUNT.matcher(text.strip());
        if (prior.budgetUsd() != null || !amount.matches()) return null;
        return new SessionState(workflow.version(), revision, turn, "READY_TO_SEARCH", "Laptop",
                Integer.valueOf(amount.group(1)));
    }
}
