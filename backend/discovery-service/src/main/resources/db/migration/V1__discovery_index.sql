CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE index_state (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    keyword_revision text,
    vector_revision text,
    model_tag text,
    model_digest text
);
INSERT INTO index_state(singleton) VALUES (true);

-- Only derived terms and vectors. Price/availability are never persisted here.
CREATE TABLE keyword_document (
    revision text NOT NULL,
    product_id text COLLATE "C" NOT NULL,
    terms text[] NOT NULL,
    PRIMARY KEY (revision, product_id)
);
CREATE INDEX keyword_document_terms ON keyword_document USING gin (terms);

-- Exact cosine distance is inexpensive at demo scale and deterministic on ties.
CREATE TABLE vector_document (
    revision text NOT NULL,
    model_tag text NOT NULL,
    model_digest text NOT NULL,
    product_id text COLLATE "C" NOT NULL,
    embedding vector NOT NULL,
    PRIMARY KEY (revision, model_tag, model_digest, product_id)
);
