package com.psar.ai.service.chat;

import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Only a normal provider return can release the final, possibly unpunctuated sentence. */
final class BoundedReply implements Consumer<String> {
    // Hold a period following a digit until whitespace confirms it is not a decimal.
    private static final Pattern END = Pattern.compile("[។៕!?。！？]|\\.(?=\\s)|(?<!\\p{N})\\.\\z");
    private final StringBuilder received = new StringBuilder();
    private final int limit;
    private final Consumer<String> emit;
    private int sent;

    BoundedReply(int limit, Consumer<String> emit) {
        this.limit = limit;
        this.emit = emit;
    }

    @Override public void accept(String chunk) {
        if (chunk.isEmpty()) return;
        received.append(chunk);
        boolean over = TurnBudget.tokens(received.toString()) > limit;
        var matcher = END.matcher(received).region(sent, received.length());
        int end = sent;
        while (matcher.find()) {
            // A single transport frame may contain both a safe sentence and an oversized tail.
            if (over && TurnBudget.tokens(received.substring(0, matcher.end())) > limit) break;
            end = matcher.end();
        }
        if (end > sent && TurnBudget.tokens(received.substring(0, end)) <= limit) {
            emit.accept(received.substring(sent, end));
            sent = end;
        }
        if (over) throw new OutputBudget.Incomplete();
    }

    void complete() {
        if (sent < received.length()) emit.accept(received.substring(sent));
    }
}
