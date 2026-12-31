package com.psar.ai.service.chat;

import java.util.regex.Pattern;
import java.util.List;
import java.util.ArrayList;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;

/** Classifies only explicit bounded generation tasks; ambiguous requests keep the complex allowance. */
public final class OutputBudget {
    public enum Kind { GLOBAL, POLICY_SELECTOR, SIMPLE, COMPARISON, COMPLEX }
    public static final class Incomplete extends IllegalStateException {
        private final boolean terminalUsage;

        public Incomplete() { this(false); }
        private Incomplete(boolean terminalUsage) { this.terminalUsage = terminalUsage; }

        /** Only after the provider terminator, never on an interrupted or malformed stream. */
        public static Incomplete afterProviderDone() { return new Incomplete(true); }
        public boolean providerDone() { return terminalUsage; }
    }

    private static final Pattern DEFINITION = Pattern.compile(
            "(?iu)^what does [\\p{L}\\p{N} -]{1,60} mean\\??$"
            + "|^តើ[^?។\\n]{1,60}មានន័យដូចម្តេច[?។]?$" );
    private static final Pattern COMPARISON = Pattern.compile("(?iu)^(compare\\s+|ប្រៀបធៀប).{1,120}$");
    private static final Pattern DETAILED = Pattern.compile(
            "(?iu)\\b(?:detailed|detail|step by step|explain|reasons|examples|report|table)\\b|លម្អិត|ពន្យល់|ជំហាន|ឧទាហរណ៍");

    private OutputBudget() {}

    static List<Message> conciseDefinition(List<Message> messages, int contextLimit, String language) {
        if ("km".equals(language)) {
            return guide(messages, contextLimit,
                    "Define the term directly in one short sentence of plain Khmer ending in ។ "
                    + "Aim for one clause under 50 characters. Keep essential qualifications. "
                    + "Skip examples, introductions and repetition. Do not promise a product condition or quality.");
        }
        return guide(messages, contextLimit,
                "Define the term in one short sentence. Do not promise a product condition or quality.");
    }

    static List<Message> conciseComparison(List<Message> messages, int contextLimit, String language) {
        if ("km".equals(language)) {
            return guide(messages, contextLimit,
                    "Use two short sentences in natural Khmer, one per option, each ending in ។ "
                    + "Start with one useful fact about the first option in a single clause under 50 characters. "
                    + "Give a practical difference for the second option in the requested situation. "
                    + "Keep each claim accurate on its own. Qualify model-dependent features. "
                    + "Avoid price, condition or quality assumptions, headings and follow-up questions.");
        }
        return guide(messages, contextLimit,
                "Compare both options in two short sentences. Give a practical difference and when each fits. "
                + "Skip headings, tables and follow-up questions. Do not guarantee product condition or quality.");
    }

    private static List<Message> guide(List<Message> messages, int contextLimit, String instruction) {
        if (messages.isEmpty() || !(messages.getFirst() instanceof SystemMessage system)) return messages;
        var guided = new ArrayList<>(messages);
        guided.set(0, new SystemMessage(system.getText()
                + "\n" + instruction));
        if (guided.stream().mapToInt(m -> TurnBudget.tokens(m.getText())).sum() > contextLimit) return messages;
        return List.copyOf(guided);
    }

    public static Kind classify(String text) {
        String input = text.strip();
        if (DEFINITION.matcher(input).matches()) return Kind.SIMPLE;
        if (COMPARISON.matcher(input).matches() && !DETAILED.matcher(input).find()) return Kind.COMPARISON;
        return Kind.COMPLEX;
    }
}
