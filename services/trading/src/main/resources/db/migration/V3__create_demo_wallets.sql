CREATE TABLE demo_wallets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    address VARCHAR(44) NOT NULL UNIQUE,
    balance_sol DECIMAL(20,9) NOT NULL CHECK (balance_sol >= 0),
    can_trade BOOLEAN NOT NULL
);
