ALTER TABLE token_analysis ADD COLUMN rug_alert_active BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE event_outbox (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic VARCHAR(100) NOT NULL,
    message_key VARCHAR(44) NOT NULL,
    message TEXT NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX event_outbox_pending_idx ON event_outbox (published_at, id);
