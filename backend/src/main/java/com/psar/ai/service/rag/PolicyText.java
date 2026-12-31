package com.psar.ai.service.rag;

import com.psar.ai.service.chat.TurnBudget;
import com.psar.common.exception.BadRequestException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

final class PolicyText {
    private PolicyText() {}
    static final String PIPELINE = "pdfbox3-jtokkit-v1-500-75";
    private static final Semaphore PARSERS = new Semaphore(2);
    private static final Pattern CLUSTER = Pattern.compile("\\X");
    private static final Pattern TERM = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+(?:[-.][\\p{L}\\p{N}\\p{M}]+)*");
    private static final Pattern HEADING = Pattern.compile("^(?:#{1,6} |\\d+(?:\\.\\d+)*[.)]?\\s|[A-Z][A-Z /&-]{3,}$).*");

    record Chunk(int page, String heading, String content) {
        String input() { return heading.isBlank() ? content : heading + "\n" + content; }
    }

    static String hash(byte[] input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static boolean khmer(String s) { return s.codePoints().anyMatch(c -> c >= 0x1780 && c <= 0x17ff); }

    // Khmer text may have no word spaces. Index overlapping pairs of grapheme clusters as well.
    static List<String> terms(String input) {
        var matcher = TERM.matcher(Normalizer.normalize(input, Normalizer.Form.NFC).toLowerCase(Locale.ROOT));
        var words = new LinkedHashSet<String>();
        while (matcher.find()) {
            var word = matcher.group();
            if (word.length() <= 100) words.add(word);
            if (khmer(word)) {
                var clusters = CLUSTER.matcher(word);
                String previous = "";
                while (clusters.find()) {
                    if (!previous.isEmpty()) words.add(previous + clusters.group());
                    previous = clusters.group();
                }
            }
        }
        return List.copyOf(words);
    }

    static String[] codes(List<String> words) {
        return words.stream().filter(w -> w.matches("[a-z0-9.-]{2,80}") && w.matches(".*[0-9].*"))
                .toArray(String[]::new);
    }

    static List<Chunk> parse(byte[] data) {
        if (data.length < 5 || data.length > 10*1024*1024 ||
                !new String(data,0,5,StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new BadRequestException("Expected a PDF up to 10 MiB");
        if (!PARSERS.tryAcquire()) throw new IllegalStateException("PDF parser busy");
        var task = new FutureTask<>(() -> extract(data));
        Thread.startVirtualThread(() -> {
            try { task.run(); } finally { PARSERS.release(); }
        });
        try { return task.get(15,TimeUnit.SECONDS); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Parsing interrupted");
        } catch (ExecutionException | TimeoutException e) {
            throw new BadRequestException("Unreadable, encrypted, empty or oversized PDF");
        } finally { task.cancel(true); }
    }

    private static List<Chunk> extract(byte[] bytes) throws IOException {
        try (var doc = Loader.loadPDF(bytes)) {
            if (doc.isEncrypted() || doc.getNumberOfPages() > 100) throw new IOException();
            var chunks = new ArrayList<Chunk>();
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            var buffer = new StringBuilder();
            var sink = new Writer() {
                int remaining = 500_000;
                public void write(char[] c, int off, int len) throws IOException {
                    if (Thread.currentThread().isInterrupted() || (remaining -= len) < 0) throw new IOException();
                    buffer.append(c, off, len);
                }
                public void flush() {}
                public void close() {}
            };
            for (int page=1; page<=doc.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                buffer.setLength(0);
                stripper.writeText(doc,sink);
                var pageChunks=split(page,buffer.toString().replace("\0",""));
                // A scanned exception page would otherwise silently disappear from a valid policy.
                if (pageChunks.isEmpty()) throw new IOException();
                chunks.addAll(pageChunks);
                if (chunks.size()>500) throw new IOException();
            }
            if (chunks.isEmpty()) throw new IOException();
            return chunks;
        }
    }

    static List<Chunk> split(int page, String text) {
        var result = new ArrayList<Chunk>();
        String heading = "";
        var body = new StringBuilder();
        for (String line : text.lines().toList()) {
            String clean = line.strip();
            if (clean.length() <= 90 && HEADING.matcher(clean).matches()) {
                windows(result,page,heading,body.toString());
                body.setLength(0);
                heading = clean;
            } else {
                body.append(line).append('\n');
            }
        }
        windows(result,page,heading,body.toString());
        return result;
    }

    private static void windows(List<Chunk> out, int page, String heading, String body) {
        String text = body.strip();
        if (text.isEmpty()) {
            if (!heading.isEmpty()) out.add(new Chunk(page,"",heading));
            return;
        }
        var boundaries = BreakIterator.getSentenceInstance(Locale.ROOT);
        boundaries.setText(text);
        int start = 0;
        while (start < text.length()) {
            if (Thread.currentThread().isInterrupted() || out.size()>=500) throw new IllegalArgumentException();
            int lo=start, hi=Math.min(text.length(),start+4000);
            while (lo<hi) {
                int mid=(lo+hi+1)/2;
                if (TurnBudget.tokens(heading+"\n"+text.substring(start,mid))<=500) lo=mid;
                else hi=mid-1;
            }
            int end=lo;
            if (end<text.length()) {
                int boundary=Math.max(text.lastIndexOf('\n',end-1)+1,boundaries.preceding(end+1));
                if (boundary>start+(end-start)/2) end=boundary;
                if (Character.isLowSurrogate(text.charAt(end))) end--;
            }
            if (end<=start) throw new IllegalArgumentException();
            var chunk = new Chunk(page,heading,text.substring(start,end));
            if (TurnBudget.tokens(chunk.input())>500) throw new IllegalArgumentException();
            out.add(chunk);
            if (end==text.length()) break;
            int overlap=Math.min(300,(end-start)/3);
            while (overlap>0 && TurnBudget.tokens(text.substring(end-overlap,end))>75) overlap/=2;
            start=end-overlap;
            if (Character.isLowSurrogate(text.charAt(start))) start++;
        }
    }
}
