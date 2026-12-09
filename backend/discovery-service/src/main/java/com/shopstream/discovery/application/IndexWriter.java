package com.shopstream.discovery.application;

import java.util.List;

public interface IndexWriter {
    boolean tryExclusive(Runnable work);
    void publishKeywords(Documents.Corpus corpus);
    void publishVectors(SearchIndex.Version version, List<VectorRow> rows);
    record VectorRow(String productId, float[] vector) {}
}
