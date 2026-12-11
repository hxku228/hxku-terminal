CREATE TABLE token_calls (
    id UUID PRIMARY KEY,
    author_id UUID NOT NULL,
    idempotency_key UUID NOT NULL,
    request_body TEXT NOT NULL,
    mint VARCHAR(44) NOT NULL,
    call_text VARCHAR(1000) NOT NULL,
    token_symbol VARCHAR(32) NOT NULL,
    price_usd DECIMAL(38,18),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at TIMESTAMP WITH TIME ZONE,
    UNIQUE (author_id, idempotency_key)
);

CREATE INDEX token_calls_feed_idx ON token_calls (deleted_at, created_at DESC, id);
