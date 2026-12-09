package io.shopstream.commerce.ordering.application;

import io.shopstream.commerce.shared.Failure;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;

/** Canonical representation used for both stock acquisition order and retry identity. */
public final class Cart {
    public record Item(String productId, int quantity) {}
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private final String email;
    private final SortedMap<String,Integer> quantities;

    public Cart(String email, List<Item> items) {
        this.email = canonicalEmail(email);
        if (items == null || items.isEmpty() || items.size() > 100) throw Failure.invalid();
        var sorted = new TreeMap<String,Integer>();
        for (Item item : items) {
            if (item == null || item.productId() == null || !ID.matcher(item.productId()).matches()
                    || item.quantity() <= 0) throw Failure.invalid();
            try {
                sorted.merge(item.productId(), item.quantity(), Math::addExact);
            } catch (ArithmeticException overflow) {
                throw Failure.invalid();
            }
        }
        quantities = Collections.unmodifiableSortedMap(sorted);
    }

    public static String canonicalEmail(String input) {
        if (input == null || input.isBlank() || input.length() > 254 || input.chars().anyMatch(Character::isISOControl))
            throw Failure.invalid();
        String normalized = input.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !normalized.contains("@")) throw Failure.invalid();
        return normalized;
    }

    public String email() { return email; }
    public SortedMap<String,Integer> quantities() { return quantities; }

    public String fingerprint() {
        // IDs cannot contain newline or colon; email cannot contain control characters.
        var form = new StringBuilder(email).append('\n');
        quantities.forEach((id, qty) -> form.append(id).append(':').append(qty).append('\n'));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(form.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
