CREATE TABLE IF NOT EXISTS tokens (
    mint VARCHAR(44) PRIMARY KEY,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    price DECIMAL(38,18) CHECK (price >= 0),
    liquidity DECIMAL(38,18) CHECK (liquidity >= 0),
    volume24h DECIMAL(38,18) CHECK (volume24h >= 0),
    market_cap DECIMAL(38,18) CHECK (market_cap >= 0)
);
CREATE TABLE IF NOT EXISTS token_tags (
    mint VARCHAR(44) REFERENCES tokens(mint),
    tag VARCHAR(100) NOT NULL,
    PRIMARY KEY (mint, tag)
);
CREATE TABLE IF NOT EXISTS pools (
    address VARCHAR(44) PRIMARY KEY,
    token_a VARCHAR(44) NOT NULL,
    token_b VARCHAR(44) NOT NULL,
    liquidity DECIMAL(38,18) CHECK (liquidity >= 0),
    dex VARCHAR(20) NOT NULL CHECK (dex IN ('RAYDIUM','ORCA','METEORA','PUMP_FUN'))
);
