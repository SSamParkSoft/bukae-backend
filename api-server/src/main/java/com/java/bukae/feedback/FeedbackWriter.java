package com.java.bukae.feedback;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

@Service
public class FeedbackWriter {

    private final JdbcTemplate jdbc;

    public FeedbackWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Persists a queued submission once, or discards it if the owner has lost access. */
    @Transactional(timeout = 10)
    public void persist(FeedbackEntry entry) {
        // Withdrawal locks this same user row before changing status. Keep the lock until the insert
        // commits so cleanup can delete earlier inserts and no pending entry can resurrect them.
        jdbc.execute("SET LOCAL lock_timeout = '2s'");
        boolean active = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM public.users
                    WHERE id = ? AND status = 'ACTIVE' AND withdrawn_at IS NULL
                    FOR UPDATE
                )
                """, Boolean.class, entry.userId()));
        if (!active) {
            return;
        }

        int inserted = jdbc.update("""
                INSERT INTO public.feedback_submissions
                    (id, user_id, category, areas, message, source_page, request_key, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, request_key) DO NOTHING
                """, UUID.randomUUID(), entry.userId(), entry.category(), sqlAreas(entry), entry.message(),
                entry.sourcePage(), entry.requestKey(), OffsetDateTime.ofInstant(entry.acceptedAt(), ZoneOffset.UTC));
        if (inserted != 0) {
            return;
        }

        // A worker can redeliver after the database committed but before Redis acknowledged.
        // Compare normalized content without altering the first row or its acceptance time.
        boolean matches = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM public.feedback_submissions
                    WHERE user_id = ? AND request_key = ? AND category = ? AND areas = ?
                      AND message IS NOT DISTINCT FROM CAST(? AS varchar) AND source_page = ?
                )
                """, Boolean.class, entry.userId(), entry.requestKey(), entry.category(), sqlAreas(entry),
                entry.message(), entry.sourcePage()));
        if (!matches) {
            throw new PayloadConflictException();
        }
    }

    /** Participates in the existing final withdrawal cleanup transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteForWithdrawnUser(UUID userId) {
        jdbc.update("DELETE FROM public.feedback_submissions WHERE user_id = ?", userId);
    }

    /** Returns only deleted or withdrawn owners so the worker can erase their quarantined submissions. */
    @Transactional(readOnly = true, timeout = 3)
    public Set<UUID> withdrawnOrMissing(Set<UUID> owners) {
        if (owners.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(jdbc.queryForList("""
                SELECT candidate.id FROM unnest(CAST(? AS uuid[])) AS candidate(id)
                LEFT JOIN public.users u ON u.id = candidate.id
                WHERE u.id IS NULL OR u.status = 'WITHDRAWN' OR u.withdrawn_at IS NOT NULL
                """, UUID.class, new SqlArrayValue("uuid", owners.toArray())));
    }

    private static SqlArrayValue sqlAreas(FeedbackEntry entry) {
        return new SqlArrayValue("text", entry.areas().toArray());
    }

    static final class PayloadConflictException extends RuntimeException {
    }
}
