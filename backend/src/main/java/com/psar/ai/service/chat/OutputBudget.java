package com.psar.ai.service.chat;

import java.util.regex.Pattern;
import java.util.List;
import java.util.ArrayList;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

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

    private static final Pattern KEYBOARD = Pattern.compile("(?i)\\bkeyboards?\\b|ក្តារចុច|ក្ដារចុច");
    private static final Pattern LAMP = Pattern.compile("(?i)\\blamps?\\b|ចង្កៀង");
    private static final Pattern UMBRELLA = Pattern.compile("(?i)\\bumbrellas?\\b|ឆ័ត្រ");
    private static final Pattern LUNCH_BOX = Pattern.compile("(?i)\\blunch[ -]?box(?:es)?\\b|ប្រអប់អាហារ");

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
        String format = "km".equals(language)
                ? "Use two short sentences in natural Khmer, one per option, each ending in ។ "
                    + "Start with one useful clause under 50 characters about the first option. Give a practical difference."
                : "Compare both options in two short sentences. Give a practical difference and when each fits.";
        String grounding = "Prioritize the requested criteria. Stay within the stated use. Keep each claim accurate on its own. Qualify model-dependent features. "
                + "Never infer price, quality, condition or extra uses. If a requested fact is missing, say so.";
        String focus = messages.isEmpty() || !(messages.getLast() instanceof UserMessage user)
                ? "" : comparisonFocus(user.getText());
        String instruction = format + " " + grounding + " Skip headings, tables and follow-up questions.";
        if (!focus.isEmpty()) {
            var focused = guide(messages, contextLimit, instruction + " " + focus);
            if (focused != messages) return focused;
        }
        var general = guide(messages, contextLimit, instruction);
        return general == messages ? guide(messages, contextLimit, grounding) : general;
    }

    // Only fixed guidance enters the system message. Never copy a customer's words or earlier turns.
    private static String comparisonFocus(String question) {
        if (KEYBOARD.matcher(question).find())
            return "For wired vs wireless keyboards, discuss cable space. Do not assume USB or a battery type.";
        if (LAMP.matcher(question).find())
            return "For desk lamps, compare mounting and desktop footprint. A freestanding base need not be on the floor.";
        if (UMBRELLA.matcher(question).find())
            return "For travel umbrellas, compare carrying and storage. Length alone says nothing about coverage. Never suggest a walking aid.";
        if (LUNCH_BOX.matcher(question).find())
            return "For lunch boxes, compare carrying weight at similar sizes. Avoid absolute odor or absorption claims.";
        return "";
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
