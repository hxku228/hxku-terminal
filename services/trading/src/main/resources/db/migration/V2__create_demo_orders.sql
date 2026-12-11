CREATE TABLE copy_orders (
    id UUID PRIMARY KEY,
    intent_id UUID NOT NULL UNIQUE,
    user_id UUID NOT NULL,
    correlation_id UUID NOT NULL,
    request TEXT NOT NULL,
    status VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'EXECUTED', 'FAILED', 'REJECTED')),
    signature VARCHAR(88),
    confirm_after TIMESTAMP WITH TIME ZONE NOT NULL,
    status_checks INTEGER NOT NULL DEFAULT 0,
    result TEXT
);

CREATE INDEX copy_orders_pending_idx ON copy_orders (status, confirm_after);
