-- One-time links sent by email (DESIGN.md §5.4, §6.4): INVITE activates an invited user, RESET sets a new password.
-- Only a SHA-256 hash of the random token is stored. A token is used at most once; issuing a new one of the same
-- purpose for a user marks the older ones used (superseded). Nothing is deleted.
CREATE TABLE user_token (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES app_user(id),
    purpose     VARCHAR(10) NOT NULL CHECK (purpose IN ('INVITE','RESET')),
    token_hash  VARCHAR(64) NOT NULL UNIQUE,      -- hex SHA-256 of the token sent by email
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,                      -- set when used or superseded
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_user_token_user ON user_token (user_id, purpose);

-- Already covered by V6's ALTER DEFAULT PRIVILEGES; stated so the grant is visible next to the table.
GRANT SELECT, INSERT, UPDATE ON user_token TO ledger_app;
