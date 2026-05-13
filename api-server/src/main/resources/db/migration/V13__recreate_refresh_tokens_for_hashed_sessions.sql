DROP TABLE IF EXISTS refresh_tokens CASCADE;

CREATE TABLE refresh_tokens (
    id BIGSERIAL PRIMARY KEY,
    user_id uuid NOT NULL,
    token_hash varchar(128) NOT NULL,
    family_id uuid NOT NULL,
    expires_at timestamp NOT NULL,
    revoked_at timestamp,
    rotated_at timestamp,
    replaced_by_token_id bigint,
    last_used_at timestamp,
    user_agent_hash varchar(128),
    ip_hash varchar(128),
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL
);

-- Store only a server-side hash of the refresh token.
-- If the database is leaked, the attacker still cannot replay the cookie value.
CREATE UNIQUE INDEX ux_refresh_tokens_token_hash
    ON refresh_tokens(token_hash);

-- family_id lets reuse detection revoke every token issued from the same browser login.
CREATE INDEX idx_refresh_tokens_family_id
    ON refresh_tokens(family_id);

CREATE INDEX idx_refresh_tokens_user_id
    ON refresh_tokens(user_id);

CREATE INDEX idx_refresh_tokens_expires_at
    ON refresh_tokens(expires_at);
