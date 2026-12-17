CREATE TABLE token_analysis (
    mint VARCHAR(44) PRIMARY KEY,
    snapshot TEXT
);

CREATE TABLE pool_observations (
    mint VARCHAR(44) NOT NULL REFERENCES token_analysis(mint),
    address VARCHAR(44) NOT NULL,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    liquidity DECIMAL(38,18) CHECK (liquidity >= 0),
    PRIMARY KEY (mint, address)
);

CREATE TABLE processed_market_events (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
