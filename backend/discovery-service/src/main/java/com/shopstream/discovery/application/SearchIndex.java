package com.shopstream.discovery.application;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface SearchIndex {
    record Hit(String productId, double score) {}
    record Version(String corpus, String model, String digest) {}
    Optional<Version> active();
    List<Hit> nearest(Version version, float[] vector, int limit);
    List<Hit> keyword(String corpus, Set<String> terms, int limit);
    final class Unavailable extends RuntimeException {}
}
