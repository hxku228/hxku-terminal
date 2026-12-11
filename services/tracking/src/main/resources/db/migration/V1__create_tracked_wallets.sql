CREATE TABLE tracked_wallets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    wallet_address VARCHAR(44) NOT NULL,
    label VARCHAR(100) NOT NULL,
    notifications_enabled BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- NULL marks a removed subscription. A user can add the same address again.
    active BOOLEAN DEFAULT TRUE CHECK (active IS NULL OR active = TRUE),
    UNIQUE (user_id, wallet_address, active)
);

CREATE INDEX tracked_wallet_list_idx ON tracked_wallets (user_id, active, created_at DESC, id);

CREATE TABLE tracked_wallet_create_requests (
    user_id UUID NOT NULL,
    idempotency_key UUID NOT NULL,
    request_body TEXT NOT NULL,
    response_body TEXT,
    PRIMARY KEY (user_id, idempotency_key)
);
