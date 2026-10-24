-- MCP OAuth additive schema. Apply manually before deploying the new JPA entity, even with auth OFF.
-- SAS 1.5.8 JDBC column contract; text holds authenticated ciphertext on PostgreSQL.
-- Commit schema and client-role isolation together; never expose intermediate default grants.
BEGIN;

CREATE TABLE oauth2_registered_client (
    id varchar(100) NOT NULL,
    client_id varchar(100) NOT NULL,
    client_id_issued_at timestamptz DEFAULT CURRENT_TIMESTAMP NOT NULL,
    client_secret varchar(200) DEFAULT NULL,
    client_secret_expires_at timestamptz DEFAULT NULL,
    client_name varchar(200) NOT NULL,
    client_authentication_methods varchar(1000) NOT NULL,
    authorization_grant_types varchar(1000) NOT NULL,
    redirect_uris varchar(1000) DEFAULT NULL,
    post_logout_redirect_uris varchar(1000) DEFAULT NULL,
    scopes varchar(1000) NOT NULL,
    client_settings varchar(2000) NOT NULL,
    token_settings varchar(2000) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE oauth2_authorization (
    id varchar(100) NOT NULL,
    registered_client_id varchar(100) NOT NULL,
    principal_name varchar(200) NOT NULL,
    authorization_grant_type varchar(100) NOT NULL,
    authorized_scopes varchar(1000) DEFAULT NULL,
    attributes text DEFAULT NULL,
    state text DEFAULT NULL,
    authorization_code_value text DEFAULT NULL,
    authorization_code_issued_at timestamptz DEFAULT NULL,
    authorization_code_expires_at timestamptz DEFAULT NULL,
    authorization_code_metadata text DEFAULT NULL,
    access_token_value text DEFAULT NULL,
    access_token_issued_at timestamptz DEFAULT NULL,
    access_token_expires_at timestamptz DEFAULT NULL,
    access_token_metadata text DEFAULT NULL,
    access_token_type varchar(100) DEFAULT NULL,
    access_token_scopes varchar(1000) DEFAULT NULL,
    oidc_id_token_value text DEFAULT NULL,
    oidc_id_token_issued_at timestamptz DEFAULT NULL,
    oidc_id_token_expires_at timestamptz DEFAULT NULL,
    oidc_id_token_metadata text DEFAULT NULL,
    refresh_token_value text DEFAULT NULL,
    refresh_token_issued_at timestamptz DEFAULT NULL,
    refresh_token_expires_at timestamptz DEFAULT NULL,
    refresh_token_metadata text DEFAULT NULL,
    user_code_value text DEFAULT NULL,
    user_code_issued_at timestamptz DEFAULT NULL,
    user_code_expires_at timestamptz DEFAULT NULL,
    user_code_metadata text DEFAULT NULL,
    device_code_value text DEFAULT NULL,
    device_code_issued_at timestamptz DEFAULT NULL,
    device_code_expires_at timestamptz DEFAULT NULL,
    device_code_metadata text DEFAULT NULL,
    mcp_cleanup_after timestamptz DEFAULT CURRENT_TIMESTAMP NOT NULL,
    PRIMARY KEY (id)
);
CREATE INDEX mcp_authorization_cleanup_idx ON oauth2_authorization(mcp_cleanup_after,id);
CREATE INDEX mcp_authorization_principal_client_idx ON oauth2_authorization(principal_name,registered_client_id);

CREATE TABLE oauth2_authorization_consent (
    registered_client_id varchar(100) NOT NULL,
    principal_name varchar(200) NOT NULL,
    authorities varchar(1000) NOT NULL,
    mcp_cleanup_after timestamptz DEFAULT CURRENT_TIMESTAMP NOT NULL,
    PRIMARY KEY (registered_client_id, principal_name)
);

CREATE INDEX mcp_consent_cleanup_idx ON oauth2_authorization_consent(mcp_cleanup_after,principal_name,registered_client_id);

CREATE TABLE mcp_authorization_token_lookup (
    token_hash varchar(64) NOT NULL,
    token_type varchar(40) NOT NULL,
    expires_at timestamptz NOT NULL,
    authorization_id varchar(100) NOT NULL REFERENCES oauth2_authorization(id) ON DELETE CASCADE,
    PRIMARY KEY (token_hash, token_type)
);
CREATE INDEX mcp_expired_access_lookup_idx ON mcp_authorization_token_lookup(expires_at,token_hash) WHERE token_type='access_token';
CREATE INDEX mcp_authorization_token_lookup_authorization_idx ON mcp_authorization_token_lookup(authorization_id);

-- Account deletion removes product connections; orphan SAS grants remain unusable without a current connection.
CREATE TABLE mcp_connection (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    registered_client_id varchar(100) NOT NULL REFERENCES oauth2_registered_client(id),
    authorization_id varchar(100) NOT NULL,
    authorized_scopes varchar(1000) NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE','REVOKED')),
    connected_at timestamptz NOT NULL,
    approved_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CONSTRAINT uk_mcp_connection_user_client UNIQUE(user_id,registered_client_id),
    CONSTRAINT uk_mcp_connection_family UNIQUE(authorization_id)
);
CREATE TABLE mcp_spent_refresh (
    token_hash varchar(64) PRIMARY KEY,
    connection_id uuid NOT NULL REFERENCES mcp_connection(id) ON DELETE CASCADE,
    authorization_id varchar(100) NOT NULL REFERENCES oauth2_authorization(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);
-- Spent hashes stay for the lifetime of the rolling family, irrespective of old token expiry.
CREATE INDEX mcp_spent_refresh_family_idx ON mcp_spent_refresh(authorization_id);
-- Dedicated daily MCP cleanup removes due grants and cascades credential digests/spent hashes.
-- One product connection row per user/client remains for stable IDs and idempotent revoke.

-- JDBC backend-only credentials must not inherit Supabase public-schema client access.
-- No client policies are intentional. Keep owner bypass for backend persistence/cleanup.
ALTER TABLE public.oauth2_registered_client ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.oauth2_authorization ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.oauth2_authorization_consent ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.mcp_authorization_token_lookup ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.mcp_connection ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.mcp_spent_refresh ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.oauth2_registered_client, public.oauth2_authorization,
    public.oauth2_authorization_consent, public.mcp_authorization_token_lookup,
    public.mcp_connection, public.mcp_spent_refresh FROM PUBLIC;

-- Plain PostgreSQL installations need not have the Supabase client roles.
DO $$
DECLARE
    client_role text;
BEGIN
    FOR client_role IN SELECT rolname FROM pg_roles WHERE rolname IN ('anon', 'authenticated') LOOP
        EXECUTE format(
            'REVOKE ALL ON TABLE public.oauth2_registered_client, public.oauth2_authorization, public.oauth2_authorization_consent, public.mcp_authorization_token_lookup, public.mcp_connection, public.mcp_spent_refresh FROM %I',
            client_role
        );
    END LOOP;
END $$;

COMMIT;
