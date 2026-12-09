package com.shopstream.discovery.application;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Rebuild the derived indexes only when retrieval inputs or their encoding change. */
public final class Documents {
    private Documents() {}
    private static final Pattern DELIMITER = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Set<String> STOP = Set.of("a","an","the","for","of","on","to","in","and","who","with","someone");

    public record Document(String id, String text, Set<String> terms) {}
    public record Corpus(String revision, List<Document> documents) {}

    public static Set<String> terms(String text) {
        return Arrays.stream(DELIMITER.split(text.toLowerCase(Locale.ROOT))).filter(s -> !s.isEmpty() && !STOP.contains(s))
                .collect(Collectors.toUnmodifiableSet());
    }

    public static Corpus from(List<Catalog.Product> products) {
        var digest = sha256();
        add(digest, "document-format:1");
        var docs = products.stream().filter(Catalog.Product::published)
                .sorted(Comparator.comparing(Catalog.Product::id)).map(p -> {
                    String text = p.name() + ". " + p.description() + " Tags: " + String.join(", ", p.tags());
                    add(digest, p.id()); add(digest, text);
                    return new Document(p.id(), text, terms(text));
                }).toList();
        return new Corpus(HexFormat.of().formatHex(digest.digest()), docs);
    }
    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static void add(MessageDigest digest, String value) {
        var bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
        digest.update(bytes);
    }
}
