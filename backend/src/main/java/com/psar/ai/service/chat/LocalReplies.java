package com.psar.ai.service.chat;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;

/** Only complete, allowlisted social turns may bypass retrieval and inference. */
final class LocalReplies {
    private enum Intent { GREETING, GRATITUDE, ACKNOWLEDGMENT }

    private static final Map<String, Intent> WORDS = Map.ofEntries(
            Map.entry("hi", Intent.GREETING), Map.entry("hello", Intent.GREETING),
            Map.entry("hey", Intent.GREETING), Map.entry("សួស្តី", Intent.GREETING),
            Map.entry("សួស្ដី", Intent.GREETING), Map.entry("ជំរាបសួរ", Intent.GREETING),
            Map.entry("thanks", Intent.GRATITUDE), Map.entry("thank you", Intent.GRATITUDE),
            Map.entry("thank you very much", Intent.GRATITUDE), Map.entry("អរគុណ", Intent.GRATITUDE),
            Map.entry("អរគុណច្រើន", Intent.GRATITUDE), Map.entry("ok", Intent.ACKNOWLEDGMENT),
            Map.entry("okay", Intent.ACKNOWLEDGMENT), Map.entry("got it", Intent.ACKNOWLEDGMENT),
            Map.entry("understood", Intent.ACKNOWLEDGMENT), Map.entry("យល់ហើយ", Intent.ACKNOWLEDGMENT),
            Map.entry("បានហើយ", Intent.ACKNOWLEDGMENT));

    private LocalReplies() {}

    static String answer(String text, String language) {
        var normalized = Normalizer.normalize(text.strip(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceFirst("[.!។！．]{1,3}$", "").strip();
        var intent = WORDS.get(normalized);
        // Questions, mixed business requests, standalone 'yes' and free-form confirmations
        // intentionally stay on the ordinary path. Acknowledgment does not imply execution.
        if (intent == null) return null;
        boolean km = "km".equals(language);
        return switch (intent) {
            case GREETING -> km ? "សួស្តី! តើខ្ញុំអាចជួយអ្វីអ្នកបានខ្លះ?" : "Hello! How can I help?";
            case GRATITUDE -> km ? "មិនអីទេ!" : "You're welcome!";
            case ACKNOWLEDGMENT -> km ? "ខ្ញុំបានទទួលសាររបស់អ្នក។" : "I've received your message.";
        };
    }
}
