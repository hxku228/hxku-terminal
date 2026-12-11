CREATE TABLE portfolio_wallets (
    trading_wallet_id UUID PRIMARY KEY,
    user_id UUID NOT NULL
);

CREATE TABLE trade_results (
    order_id UUID PRIMARY KEY,
    intent_id UUID NOT NULL UNIQUE,
    trading_wallet_id UUID NOT NULL REFERENCES portfolio_wallets(trading_wallet_id),
    status VARCHAR(8) NOT NULL CHECK (status IN ('EXECUTED', 'FAILED')),
    result TEXT NOT NULL,
    fees_usd DECIMAL(38,18)
);

CREATE TABLE positions (
    id UUID PRIMARY KEY,
    trading_wallet_id UUID NOT NULL REFERENCES portfolio_wallets(trading_wallet_id),
    mint VARCHAR(44) NOT NULL,
    copy_settings_id UUID NOT NULL,
    opening_intent_id UUID NOT NULL UNIQUE,
    bought_quantity_raw VARCHAR(80) NOT NULL,
    token_decimals INTEGER NOT NULL,
    bought_usd DECIMAL(38,18),
    entry_price DECIMAL(38,18),
    buy_fees_usd DECIMAL(38,18),
    sold_usd DECIMAL(38,18),
    sell_fees_usd DECIMAL(38,18),
    opened_at TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE,
    version INTEGER NOT NULL
);

CREATE INDEX positions_wallet_idx ON positions (trading_wallet_id, opened_at DESC, id);

CREATE TABLE market_marks (
    mint VARCHAR(44) PRIMARY KEY,
    price_usd DECIMAL(38,18) NOT NULL,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
