-- Explicit operator opt-in only; never loaded at application startup.
-- psql -v ON_ERROR_STOP=1 -v client_ids='["approved-public-client-id","approved-confidential-client-id"]' -f this-file.sql
-- IDs are public OAuth client_id values. This adds client capability only;
-- existing consent, authorization, connections and token scopes remain unchanged.
BEGIN;
SET LOCAL lock_timeout = '3s';
SET LOCAL statement_timeout = '10s';
WITH selected AS (
    SELECT jsonb_array_elements_text(:'client_ids'::jsonb) AS client_id
)
UPDATE oauth2_registered_client AS client
SET scopes = 'reference:read,reference:create'
WHERE client.client_id IN (SELECT client_id FROM selected)
  AND client.scopes = 'reference:read'
  AND (client.client_settings::jsonb ->> 'settings.client.require-proof-key')::boolean IS TRUE
  AND (client.client_settings::jsonb ->> 'settings.client.require-authorization-consent')::boolean IS TRUE;
COMMIT;
