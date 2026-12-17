CREATE TABLE copy_budgets (
    tracked_wallet_id UUID PRIMARY KEY REFERENCES tracked_wallets(id),
    trading_wallet_id UUID NOT NULL UNIQUE,
    budget_sol DECIMAL(20,9) NOT NULL,
    reserved_sol DECIMAL(20,9) NOT NULL DEFAULT 0 CHECK (reserved_sol >= 0),
    spent_sol DECIMAL(20,9) NOT NULL DEFAULT 0 CHECK (spent_sol >= 0),
    CHECK (reserved_sol + spent_sol <= budget_sol)
);

CREATE TABLE source_swaps (
    id UUID PRIMARY KEY,
    tracked_wallet_id UUID NOT NULL REFERENCES tracked_wallets(id),
    signature VARCHAR(88) NOT NULL,
    instruction_index INTEGER NOT NULL,
    mint VARCHAR(44) NOT NULL,
    intent_id UUID,
    UNIQUE (tracked_wallet_id, signature, instruction_index)
);

CREATE TABLE copy_intents (
    id UUID PRIMARY KEY,
    tracked_wallet_id UUID NOT NULL REFERENCES copy_budgets(tracked_wallet_id),
    user_id UUID NOT NULL,
    mint VARCHAR(44) NOT NULL,
    side VARCHAR(4) NOT NULL CHECK (side IN ('BUY', 'SELL')),
    amount_sol DECIMAL(20,9) NOT NULL,
    position_id UUID,
    stop_loss_percent INTEGER NOT NULL,
    take_profit_percent INTEGER NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'EXECUTED', 'FAILED', 'REJECTED'))
);

CREATE INDEX copy_intents_wallet_mint_idx ON copy_intents (tracked_wallet_id, mint);

CREATE TABLE copied_positions (
    id UUID PRIMARY KEY,
    opening_intent_id UUID NOT NULL UNIQUE REFERENCES copy_intents(id),
    tracked_wallet_id UUID NOT NULL REFERENCES copy_budgets(tracked_wallet_id),
    user_id UUID NOT NULL,
    mint VARCHAR(44) NOT NULL,
    quantity_raw VARCHAR(80) NOT NULL,
    entry_price DECIMAL(38,18),
    stop_loss_percent INTEGER NOT NULL,
    take_profit_percent INTEGER NOT NULL,
    opened_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_tick_at TIMESTAMP WITH TIME ZONE,
    exit_retry_after TIMESTAMP WITH TIME ZONE,
    version INTEGER NOT NULL,
    state VARCHAR(12) NOT NULL CHECK (state IN ('OPEN', 'EXIT_PENDING', 'CLOSED'))
);

CREATE INDEX copied_positions_mint_state_idx ON copied_positions (mint, state);
