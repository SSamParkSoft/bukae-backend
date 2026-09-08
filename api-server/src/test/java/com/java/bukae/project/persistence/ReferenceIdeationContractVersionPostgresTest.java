package com.java.bukae.project.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class ReferenceIdeationContractVersionPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void migrationAddsIdeationMarkerWithoutChangingExistingRows() throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS public.common_reference_analyses CASCADE");
            statement.execute("CREATE TABLE public.common_reference_analyses (common_analysis_id uuid primary key, contract_version varchar(64), result_payload jsonb)");
            statement.execute("ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version CHECK (contract_version IS NULL OR contract_version IN ('reference-common.v2','reference-common.v3'))");
            UUID oldId = UUID.randomUUID();
            statement.execute("INSERT INTO public.common_reference_analyses VALUES ('" + oldId + "','reference-common.v3','{\"schemaVersion\":\"reference-common.v3\"}')");
            statement.execute(Files.readString(Path.of("../ops/database/2026-09-07-reference-ideation-contract-version.sql")));
            statement.execute("INSERT INTO public.common_reference_analyses VALUES ('" + UUID.randomUUID() + "','reference-ideation.v1','{\"schemaVersion\":\"reference-ideation.v1\"}')");
            try (var rows = statement.executeQuery("SELECT contract_version, result_payload->>'schemaVersion' FROM public.common_reference_analyses WHERE common_analysis_id='" + oldId + "'")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getString(1)).isEqualTo("reference-common.v3"); assertThat(rows.getString(2)).isEqualTo("reference-common.v3");
            }
        }
    }

    @Test
    void markerIsImmutableWhenExistingTriggerIsPresent() throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS public.common_reference_analyses CASCADE");
            statement.execute("CREATE TABLE public.common_reference_analyses (common_analysis_id uuid primary key, contract_version varchar(64))");
            statement.execute("CREATE FUNCTION public.reference_analysis_contract_version_immutable() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF OLD.contract_version IS DISTINCT FROM NEW.contract_version THEN RAISE EXCEPTION 'contract_version is immutable'; END IF; RETURN NEW; END; $$");
            statement.execute("CREATE TRIGGER trg_common_reference_analyses_contract_version_immutable BEFORE UPDATE ON public.common_reference_analyses FOR EACH ROW EXECUTE FUNCTION public.reference_analysis_contract_version_immutable()");
            statement.execute("ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version CHECK (contract_version IN ('reference-common.v3'))");
            UUID id = UUID.randomUUID(); statement.execute("INSERT INTO public.common_reference_analyses VALUES ('" + id + "','reference-common.v3')");
            statement.execute(Files.readString(Path.of("../ops/database/2026-09-07-reference-ideation-contract-version.sql")));
            assertThatThrownBy(() -> statement.execute("UPDATE public.common_reference_analyses SET contract_version='reference-ideation.v1' WHERE common_analysis_id='" + id + "'"))
                    .isInstanceOf(SQLException.class);
        }
    }
}
