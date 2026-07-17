package com.java.bukae.user.service.account;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountWithdrawalRacePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void staleClaimToken_cannotCompleteReclaimedCleanup() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute("CREATE TABLE public.account_withdrawal_cleanups(cleanup_id uuid PRIMARY KEY,status varchar NOT NULL,claim_token uuid,processing_started_at timestamptz,updated_at timestamptz NOT NULL)");
        UUID cleanupId = UUID.randomUUID();
        UUID oldToken = UUID.randomUUID();
        UUID newToken = UUID.randomUUID();
        jdbc.update("INSERT INTO public.account_withdrawal_cleanups(cleanup_id,status,claim_token,processing_started_at,updated_at) VALUES (?,'PROCESSING',?,now(),now())", cleanupId, oldToken);
        jdbc.update("UPDATE public.account_withdrawal_cleanups SET claim_token=?,updated_at=now() WHERE cleanup_id=?", newToken, cleanupId);

        int staleCompletion = jdbc.update("UPDATE public.account_withdrawal_cleanups SET status='COMPLETED',claim_token=NULL WHERE cleanup_id=? AND status='PROCESSING' AND claim_token=?", cleanupId, oldToken);
        assertThat(staleCompletion).isZero();
        assertThat(jdbc.queryForObject("SELECT claim_token FROM public.account_withdrawal_cleanups WHERE cleanup_id=?", UUID.class, cleanupId))
                .isEqualTo(newToken);
    }
}
