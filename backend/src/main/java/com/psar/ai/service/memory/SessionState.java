package com.psar.ai.service.memory;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Only validated workflow fields can cross a turn boundary. No raw messages or action decisions. */
public record SessionState(String intent, String status, String step, Slots slots, String pendingField,
                           List<String> completedSteps, String language, UUID lastCommittedTurn,
                           String workflowVersion, long revision) {
    private static final Pattern AMOUNT = Pattern.compile("(?i)^(?:budget |ថវិកា )?\\$?([1-9][0-9]{0,5})(?: usd| ដុល្លារ)?$");
    private static final Pattern NUMERIC_REPLY = Pattern.compile("(?i)^(?:budget |ថវិកា )?[$+0-9.,-]+(?: usd| ដុល្លារ)?$");
    private static final Pattern JAVA = Pattern.compile("(?i)\\bjava\\b");
    private static final List<String> IDENTIFIED = List.of("IDENTIFY_INTENT");
    private static final List<String> BUDGET_SET = List.of("IDENTIFY_INTENT", "COLLECT_BUDGET");

    public record Slots(String category, String use, Integer budgetUsd) {
        public Slots {
            if (!"Laptop".equals(category) || (use != null && !"Java development".equals(use))
                    || (budgetUsd != null && (budgetUsd <= 0 || budgetUsd > 999999))) {
                throw new IllegalArgumentException("Invalid search fields");
            }
        }
    }

    public SessionState {
        boolean waiting = slots != null && slots.budgetUsd() == null;
        if (slots == null || !"PRODUCT_SEARCH".equals(intent) || revision < 1 || lastCommittedTurn == null
                || !("en".equals(language) || "km".equals(language)) || workflowVersion == null
                || !(waiting ? "COLLECT_BUDGET" : "READY_TO_SEARCH").equals(step)
                || !(waiting ? "WAITING_FOR_USER" : "READY").equals(status)
                || !Objects.equals(waiting ? "budget" : null, pendingField)
                || !(waiting ? IDENTIFIED : BUDGET_SET).equals(completedSteps)) {
            throw new IllegalArgumentException("Invalid product search state");
        }
        completedSteps = List.copyOf(completedSteps);
    }

    static boolean laptop(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("laptop") || lower.contains("notebook computer")
                || lower.contains("portable computer") || text.contains("កុំព្យូទ័រយួរដៃ")
                || text.contains("កុំព្យូទ័រចល័ត");
    }

    static boolean amount(String text) {
        return AMOUNT.matcher(text.strip()).matches();
    }

    static SessionState advance(SessionState prior, Workflow workflow, ChatMemory.Input input, long revision, UUID turn) {
        String text = input.text();
        Slots fields;
        if (laptop(text)) {
            fields = new Slots("Laptop", JAVA.matcher(text).find() ? "Java development" : null, null);
        } else {
            if (prior == null || !workflow.version().equals(prior.workflowVersion())
                    || prior.revision() != revision - 1 || prior.lastCommittedTurn().equals(turn)) return null;
            var amount = AMOUNT.matcher(text.strip());
            if (amount.matches()) {
                fields = new Slots("Laptop", prior.slots().use(), Integer.valueOf(amount.group(1)));
            } else if (prior.slots().budgetUsd() == null && NUMERIC_REPLY.matcher(text.strip()).matches()) {
                fields = prior.slots();
            } else {
                return null;
            }
        }
        boolean waiting = fields.budgetUsd() == null;
        return new SessionState(workflow.intent(), waiting ? "WAITING_FOR_USER" : "READY",
                workflow.steps().get(waiting ? 0 : 1), fields, waiting ? "budget" : null,
                waiting ? IDENTIFIED : BUDGET_SET, input.language(), turn, workflow.version(), revision);
    }

    String description() {
        return "Laptop search: " + step + (slots.use() == null ? "" : " for " + slots.use())
                + (slots.budgetUsd() == null ? ". Ask for a whole USD budget from 1 to 999999." : " USD " + slots.budgetUsd());
    }
}
