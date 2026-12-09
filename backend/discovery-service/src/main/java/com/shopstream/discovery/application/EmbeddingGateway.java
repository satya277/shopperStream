package com.shopstream.discovery.application;

import java.util.List;

/** Vectors must be finite, nonzero and of consistent dimension for a model digest. */
public interface EmbeddingGateway {
    String model();
    String digest();
    /** Called by the elected background job, never on a shopper request. */
    default void prepare() {}
    List<float[]> documents(List<String> texts);
    float[] query(String text);

    final class Unavailable extends RuntimeException {}
    static float[] validate(float[] vector) {
        if (vector == null || vector.length == 0 || vector.length > 16000) throw new Unavailable();
        double norm = 0;
        for (float v : vector) {
            if (!Float.isFinite(v)) throw new Unavailable();
            norm += (double) v * v;
        }
        if (norm == 0) throw new Unavailable();
        return vector;
    }
}
