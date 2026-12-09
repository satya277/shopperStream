package com.shopstream.discovery.adapter;

import com.shopstream.discovery.application.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class PgIndex implements SearchIndex, IndexWriter {
    private final JdbcTemplate db;
    private final TransactionTemplate tx, publish;
    public PgIndex(JdbcTemplate db, PlatformTransactionManager manager) {
        this.db = db;
        this.tx = new TransactionTemplate(manager);
        this.publish = new TransactionTemplate(manager);
        publish.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean tryExclusive(Runnable work) {
        // The lock belongs to this transaction, never to a pooled session. A crash releases it.
        return Boolean.TRUE.equals(tx.execute(status -> {
            if (!Boolean.TRUE.equals(db.queryForObject("SELECT pg_try_advisory_xact_lock(7230458311937)", Boolean.class))) return false;
            work.run();
            return true;
        }));
    }

    public void publishKeywords(Documents.Corpus corpus) {
        publish.executeWithoutResult(status -> {
            if (corpus.revision().equals(db.queryForObject("SELECT keyword_revision FROM index_state", String.class))) return;
            db.batchUpdate("INSERT INTO keyword_document(revision,product_id,terms) VALUES (?,?,string_to_array(?,' '))",
                    corpus.documents(), 128, (ps,d) -> {
                        ps.setString(1, corpus.revision()); ps.setString(2,d.id()); ps.setString(3, String.join(" ",d.terms()));
                    });
            db.update("UPDATE index_state SET keyword_revision=?",corpus.revision());
            db.update("DELETE FROM keyword_document WHERE revision <> ?", corpus.revision());
        });
    }

    public void publishVectors(Version version, List<VectorRow> rows) {
        publish.executeWithoutResult(status -> {
            db.batchUpdate("INSERT INTO vector_document(revision,model_tag,model_digest,product_id,embedding) VALUES (?,?,?,?,?::vector)",
                    rows, 128, (ps,row) -> {
                        ps.setString(1,version.corpus()); ps.setString(2,version.model()); ps.setString(3,version.digest());
                        ps.setString(4,row.productId()); ps.setString(5,Arrays.toString(row.vector()));
                    });
            int activated = db.update("""
                    UPDATE index_state SET vector_revision=?,model_tag=?,model_digest=?
                    WHERE keyword_revision=? AND
                    (SELECT count(*) FROM keyword_document WHERE revision=?) = ?
                    """, version.corpus(),version.model(),version.digest(),version.corpus(),version.corpus(),rows.size());
            if (activated != 1) throw new IllegalStateException("Incomplete index revision");
            db.update("DELETE FROM vector_document WHERE (revision,model_tag,model_digest) <> (?,?,?)",
                    version.corpus(),version.model(),version.digest());
        });
    }

    public Optional<Version> active() {
        return read(() -> db.query("""
                SELECT vector_revision,model_tag,model_digest FROM index_state WHERE keyword_revision=vector_revision
                """, (rs,i) -> new Version(rs.getString(1),rs.getString(2),rs.getString(3))).stream().findFirst());
    }

    public List<Hit> nearest(Version version, float[] vector, int limit) {
        return read(() -> db.query("""
                SELECT product_id, 1 - (embedding <=> ?::vector) AS score FROM vector_document
                WHERE revision=? AND model_tag=? AND model_digest=? ORDER BY score DESC, product_id LIMIT ?
                """, (rs,i) -> new Hit(rs.getString(1),rs.getDouble(2)), Arrays.toString(vector),
                version.corpus(),version.model(),version.digest(),limit));
    }
    public List<Hit> keyword(String corpus, Set<String> terms, int limit) {
        if (terms.isEmpty()) return List.of();
        return read(() -> db.query("""
                WITH q AS (SELECT string_to_array(?,' ') AS tokens)
                SELECT product_id, (SELECT count(*) FROM unnest(q.tokens) t WHERE t=ANY(d.terms))::float8
                                 / cardinality(q.tokens) AS score
                FROM keyword_document d CROSS JOIN q WHERE revision=? AND d.terms && q.tokens
                ORDER BY score DESC, product_id LIMIT ?
                """, (rs,i) -> new Hit(rs.getString(1),rs.getDouble(2)), String.join(" ",terms),corpus,limit));
    }
    private static <T> T read(Supplier<T> request) {
        try { return request.get(); }
        catch (DataAccessException e) { throw new SearchIndex.Unavailable(); }
    }
}
