-- Schlüssel der verbundenen Family-Historian-Plugins. Ein Schlüssel darf nur Projektdaten senden.
CREATE TABLE plugin_keys (
    id           uuid         PRIMARY KEY,
    account_id   uuid         NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    name         varchar(80)  NOT NULL,
    token_hash   varchar(64)  NOT NULL UNIQUE,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    last_used_at timestamptz
);
CREATE INDEX plugin_keys_account ON plugin_keys (account_id);
