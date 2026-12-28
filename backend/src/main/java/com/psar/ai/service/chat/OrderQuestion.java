package com.psar.ai.service.chat;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** A private order reference never becomes a policy search string. */
record OrderQuestion(UUID order, String topic, boolean followUp) {
    static final Pattern ID = Pattern.compile("(?i)\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b");
    private static final Pattern ORDER = Pattern.compile("(?iu)\\b(?:order|orders|shipped|delivered|delivery status)\\b|បញ្ជាទិញ|ដឹកជញ្ជូន");
    private static final Pattern FOLLOW = Pattern.compile("(?iu)\\b(?:it|this|that|them)\\b|វា|នេះ");

    static OrderQuestion parse(String text, String language) {
        var q = text.toLowerCase(Locale.ROOT);
        boolean km = language.equals("km");
        String topic;
        if (q.contains("warrant") || q.contains("ធានា")) topic = km ? "គោលការណ៍ធានា" : "warranty policy";
        else if (q.contains("refund") || q.contains("សងប្រាក់")) topic = km ? "គោលការណ៍សងប្រាក់" : "refund policy";
        else if (q.contains("return") || q.contains("បង្វិល") || q.contains("ប្រគល់ត្រឡប់"))
            topic = km ? "គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង" : "return policy eligibility, time limit and exceptions";
        else return null;
        boolean explicit = ORDER.matcher(text).find();
        if (!explicit && !FOLLOW.matcher(text).find()) return null;
        var ids = ID.matcher(text);
        UUID id = ids.find() ? UUID.fromString(ids.group()) : null;
        if (id != null && ids.find()) return new OrderQuestion(null,topic,false);
        return new OrderQuestion(id,topic,!explicit && id == null);
    }
}
