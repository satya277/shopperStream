package com.shopstream.discovery.application;

import java.util.ArrayList;

public record RebuildIndex(Catalog catalog, EmbeddingGateway gateway, SearchIndex reader, IndexWriter writer) {
    public void run() {
        writer.tryExclusive(() -> {
            var corpus = Documents.from(catalog.list(""));
            writer.publishKeywords(corpus); // Independent commit, even if the first provider call fails.
            if (corpus.documents().isEmpty()) return;
            gateway.prepare(); // A restarted encoder may be cold even when its persisted index is current.
            var version = new SearchIndex.Version(corpus.revision(), gateway.model(), gateway.digest());
            if (reader.active().filter(version::equals).isPresent()) return;
            var rows = new ArrayList<IndexWriter.VectorRow>();
            int dimension = -1;
            for (int i = 0; i < corpus.documents().size(); i += 16) {
                var batch = corpus.documents().subList(i, Math.min(i + 16, corpus.documents().size()));
                var vectors = gateway.documents(batch.stream().map(Documents.Document::text).toList());
                if (vectors.size() != batch.size()) throw new EmbeddingGateway.Unavailable();
                for (int j = 0; j < batch.size(); j++) {
                    var v = EmbeddingGateway.validate(vectors.get(j));
                    if (dimension != -1 && dimension != v.length) throw new EmbeddingGateway.Unavailable();
                    dimension = v.length;
                    rows.add(new IndexWriter.VectorRow(batch.get(j).id(), v));
                }
            }
            if (!version.digest().equals(gateway.digest())) throw new EmbeddingGateway.Unavailable();
            writer.publishVectors(version, rows);
        });
    }
}
