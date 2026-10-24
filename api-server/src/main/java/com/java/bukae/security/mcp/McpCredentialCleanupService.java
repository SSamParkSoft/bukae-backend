package com.java.bukae.security.mcp;

import com.java.bukae.user.service.auth.McpConnectionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Deletes credentials only; one product row per user/client preserves connection IDs/revoke idempotence. */
public final class McpCredentialCleanupService {
    private final JdbcTemplate jdbc;
    private final McpConnectionService connections;
    private final TransactionTemplate transaction;

    // cleanup_after is an indexed candidate hint. Actual token/account/family state is checked
    // again under account -> connection -> authorization locks, also used by issuance/reconnect.
    private static final String LIVE_GRANT = """
            exists (select 1 from users u where u.id=a.principal_name::uuid and u.status='ACTIVE'
                and (
                    exists (select 1 from mcp_connection c where c.authorization_id=a.id
                        and c.status='ACTIVE'
                        and (u.access_revoked_at is null or c.approved_at>u.access_revoked_at)
                        and (a.authorization_code_expires_at>current_timestamp
                            or a.refresh_token_expires_at>current_timestamp
                            or a.access_token_expires_at>current_timestamp
                            or exists (select 1 from mcp_authorization_token_lookup t
                                where t.authorization_id=a.id and t.token_type in ('access_token','state')
                                    and t.expires_at>current_timestamp)))
                    or (a.authorization_code_value is null and a.refresh_token_value is null
                        and a.access_token_value is null
                        and exists (select 1 from mcp_authorization_token_lookup t
                            where t.authorization_id=a.id and t.token_type='state'
                                and t.expires_at>current_timestamp))))
            """;

    public McpCredentialCleanupService(JdbcTemplate jdbc, McpConnectionService connections,
            PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.connections = connections;
        this.transaction = new TransactionTemplate(manager);
    }

    /** Each phase is capped; keyset paging advances past retained/racing candidates. */
    public int cleanup(int batchSize, int maxBatches) {
        if (batchSize < 1 || batchSize > 250 || maxBatches < 1 || maxBatches > 20)
            throw new IllegalArgumentException("MCP cleanup bounds exceed policy");
        int deleted = 0;
        Timestamp cursorTime = Timestamp.from(Instant.EPOCH);
        String cursorId = "";
        for (int batch = 0; batch < maxBatches; batch++) {
            var afterTime = cursorTime;
            var afterId = cursorId;
            var rows = transaction.execute(status -> {
                boundedTransaction();
                return jdbc.query("""
                    select id,principal_name,registered_client_id,mcp_cleanup_after
                    from oauth2_authorization
                    where mcp_cleanup_after<=current_timestamp and (mcp_cleanup_after,id)>(?,?)
                    order by mcp_cleanup_after,id limit ?
                    """, (rs, n) -> new Candidate(rs.getString(1), rs.getString(2),
                            rs.getString(3), rs.getTimestamp(4)), afterTime, afterId, batchSize);
            });
            for (var row : rows) {
                deleted += transaction.execute(status -> {
                    boundedTransaction();
                    connections.lockPair(UUID.fromString(row.principal()), row.client());
                    var locked = jdbc.queryForList("select id from oauth2_authorization where id=? for update", String.class, row.id());
                    if (locked.isEmpty()) return 0;
                    // Includes historical unexpired access digests. Consumed code/spent hashes
                    // remain until the FAMILY ends, regardless of their own expired timestamps.
                    return jdbc.update("delete from oauth2_authorization a where a.id=? and not ("
                            + LIVE_GRANT + ")", row.id());
                });
            }
            if (rows.size() < batchSize) break;
            var last = rows.getLast();
            cursorTime = last.deadline();
            cursorId = last.id();
        }
        // Expired access hashes have no replay purpose. Code/state/refresh rows are removed
        // only with their grant, so a spent code still reaches native SAS replay revocation.
        for (int batch = 0; batch < maxBatches; batch++) {
            int count = transaction.execute(status -> {
                boundedTransaction();
                return jdbc.update("""
                        delete from mcp_authorization_token_lookup where (token_hash,token_type) in
                        (select token_hash,token_type from mcp_authorization_token_lookup
                         where token_type='access_token' and expires_at<=current_timestamp
                         order by expires_at,token_hash limit ?)
                        """, batchSize);
            });
            deleted += count;
            if (count < batchSize) break;
        }
        // A pending native grant protects consent while approval is in flight. The account
        // fence also covers consent saves, closing the empty-pair reconnect/cleanup race.
        Timestamp consentTime = Timestamp.from(Instant.EPOCH);
        String principalCursor = "", clientCursor = "";
        for (int batch = 0; batch < maxBatches; batch++) {
            var afterTime = consentTime;
            var afterPrincipal = principalCursor;
            var afterClient = clientCursor;
            var rows = transaction.execute(status -> {
                boundedTransaction();
                return jdbc.query("""
                    select principal_name,registered_client_id,mcp_cleanup_after from oauth2_authorization_consent
                    where mcp_cleanup_after<=current_timestamp
                        and (mcp_cleanup_after,principal_name,registered_client_id)>(?,?,?)
                    order by mcp_cleanup_after,principal_name,registered_client_id limit ?
                    """, (rs, n) -> new Consent(rs.getString(1),rs.getString(2),rs.getTimestamp(3)),
                    afterTime,afterPrincipal,afterClient,batchSize);
            });
            for (var row : rows) deleted += transaction.execute(status -> {
                boundedTransaction();
                connections.lockPair(UUID.fromString(row.principal()), row.client());
                int count = jdbc.update("""
                        delete from oauth2_authorization_consent c where principal_name=? and registered_client_id=?
                        and not exists (select 1 from oauth2_authorization a
                            where a.principal_name=c.principal_name and a.registered_client_id=c.registered_client_id)
                        """, row.principal(), row.client());
                if (count == 0) {
                    // Retained active consent leaves the due index for a day, so a full first
                    // batch of live installations cannot starve obsolete rows behind it.
                    jdbc.update("""
                            update oauth2_authorization_consent set mcp_cleanup_after=current_timestamp+interval '1 day'
                            where principal_name=? and registered_client_id=?
                            """, row.principal(), row.client());
                }
                return count;
            });
            if (rows.size() < batchSize) break;
            consentTime = rows.getLast().deadline();
            principalCursor = rows.getLast().principal();
            clientCursor = rows.getLast().client();
        }
        return deleted;
    }

    private void boundedTransaction() {
        jdbc.execute("set local lock_timeout='2s'");
        jdbc.execute("set local statement_timeout='5s'");
    }

    private record Candidate(String id, String principal, String client, Timestamp deadline) {}
    private record Consent(String principal, String client, Timestamp deadline) {}
}
