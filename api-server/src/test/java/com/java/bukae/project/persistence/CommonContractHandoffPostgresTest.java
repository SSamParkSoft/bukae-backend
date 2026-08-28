package com.java.bukae.project.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class CommonContractHandoffPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void frozenArtifactIsBytePinnedAndFailClosesAgainstUnapprovedCatalog() throws Exception {
        String handoff = Files.readString(Path.of("src/main/resources/db/ops/common-contract-version-sql-handoff.sql.md"));
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(handoff.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo("6b511ea47d65588fb00da9ba01d9eda426c7c3ddf0e53b0884a1b82f1f600838");
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE public.common_reference_analyses (common_analysis_id uuid primary key, user_id uuid not null, created_at timestamp not null default current_timestamp)");
            statement.execute("CREATE TABLE public.reference_analyses (reference_analysis_id uuid primary key, user_id uuid not null, created_at timestamp not null default current_timestamp)");
            statement.execute(Files.readString(Path.of("../ops/database/2026-08-27-reference-analysis-contract-version.sql")));
            statement.execute(block(handoff, "Apply (idempotent and fail-closed)"));
            String first = constraint(statement);
            assertThat(first).contains("reference-common.v3");
            String firstComment = comment(statement);
            assertThat(firstComment).startsWith("bukae-contract-version/v2/");
            statement.execute(block(handoff, "Apply (idempotent and fail-closed)"));
            assertThat(constraint(statement)).isEqualTo(first);
            assertThat(comment(statement)).isEqualTo(firstComment);
            statement.execute(block(handoff, "Conditional rollback (only while Common readiness is closed and no v3 rows exist)"));
            assertThat(constraint(statement)).doesNotContain("reference-common.v3");
            statement.execute(block(handoff, "Apply (idempotent and fail-closed)"));
            assertThat(constraint(statement)).contains("reference-common.v3");
            statement.execute("COMMENT ON COLUMN public.common_reference_analyses.contract_version IS 'tampered'");
            assertThatThrownBy(() -> statement.execute(block(handoff, "Apply (idempotent and fail-closed)"))).isInstanceOf(SQLException.class);
        }
    }
    private static String block(String markdown, String heading) {
        String tail = markdown.substring(markdown.indexOf("## " + heading));
        return Pattern.compile("```sql\\n(.*?)\\n```", Pattern.DOTALL).matcher(tail).results().findFirst().orElseThrow().group(1);
    }
    private static String constraint(java.sql.Statement statement) throws SQLException { try (var result = statement.executeQuery("SELECT pg_get_constraintdef(oid,true) FROM pg_constraint WHERE conname='ck_common_reference_analyses_contract_version'")) { result.next(); return result.getString(1); } }
    private static String comment(java.sql.Statement statement) throws SQLException { try (var result = statement.executeQuery("SELECT col_description('public.common_reference_analyses'::regclass, attnum) FROM pg_attribute WHERE attrelid='public.common_reference_analyses'::regclass AND attname='contract_version'")) { result.next(); return result.getString(1); } }
}
