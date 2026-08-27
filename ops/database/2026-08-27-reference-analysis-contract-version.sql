-- Prepared user-approved handoff only. Do not execute until separately authorized.
-- Intended repository-relative artifact: ops/database/2026-08-27-reference-analysis-contract-version.sql
-- v2 replaces the prior substring catalog check with exact catalog signature manifests.
BEGIN;
SET LOCAL lock_timeout = '5s';

DO $migration$
DECLARE
    column_count integer;
    constraint_count integer;
    trigger_count integer;
    index_count integer;
    function_count integer;
    created_now boolean := false;
    basic_signature text;
    common_signature text;
    basic_comment text;
    common_comment text;
BEGIN
    IF NOT (EXISTS (
        SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relname = 'reference_analyses' AND c.relkind IN ('r', 'p')
    ) AND EXISTS (
        SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relname = 'common_reference_analyses' AND c.relkind IN ('r', 'p')
    )) THEN
        RAISE EXCEPTION 'reference contract-version migration requires both public base tables';
    END IF;

    SELECT count(*) INTO column_count FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name IN ('reference_analyses', 'common_reference_analyses')
      AND column_name = 'contract_version';
    SELECT count(*) INTO constraint_count FROM pg_catalog.pg_constraint c
    JOIN pg_catalog.pg_class r ON r.oid = c.conrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
    WHERE n.nspname = 'public' AND c.conname IN ('ck_reference_analyses_contract_version', 'ck_common_reference_analyses_contract_version');
    SELECT count(*) INTO trigger_count FROM pg_catalog.pg_trigger t
    JOIN pg_catalog.pg_class r ON r.oid = t.tgrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
    WHERE n.nspname = 'public' AND NOT t.tgisinternal
      AND t.tgname IN ('trg_reference_analyses_contract_version_immutable', 'trg_common_reference_analyses_contract_version_immutable');
    SELECT count(*) INTO index_count FROM pg_catalog.pg_class i JOIN pg_catalog.pg_namespace n ON n.oid = i.relnamespace
    WHERE n.nspname = 'public' AND i.relname IN ('idx_reference_analyses_user_contract_created', 'idx_common_reference_analyses_user_contract_created');
    SELECT count(*) INTO function_count FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public' AND p.proname = 'reference_analysis_contract_version_immutable'
      AND pg_catalog.oidvectortypes(p.proargtypes) = '';

    IF column_count = 0 AND constraint_count = 0 AND trigger_count = 0 AND index_count = 0 AND function_count = 0 THEN
        EXECUTE 'ALTER TABLE public.reference_analyses ADD COLUMN contract_version varchar(64)';
        EXECUTE 'ALTER TABLE public.common_reference_analyses ADD COLUMN contract_version varchar(64)';
        EXECUTE $$ALTER TABLE public.reference_analyses ADD CONSTRAINT ck_reference_analyses_contract_version
            CHECK (contract_version IS NULL OR contract_version = 'reference_analysis.v3')$$;
        EXECUTE $$ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version
            CHECK (contract_version IS NULL OR contract_version = 'reference-common.v2')$$;
        EXECUTE $function$
            CREATE FUNCTION public.reference_analysis_contract_version_immutable()
            RETURNS trigger LANGUAGE plpgsql AS $body$
            BEGIN
                IF TG_OP = 'UPDATE' AND OLD.contract_version IS DISTINCT FROM NEW.contract_version THEN
                    RAISE EXCEPTION 'contract_version is immutable for %', TG_TABLE_NAME;
                END IF;
                RETURN NEW;
            END;
            $body$
        $function$;
        EXECUTE $$CREATE TRIGGER trg_reference_analyses_contract_version_immutable
            BEFORE UPDATE ON public.reference_analyses FOR EACH ROW
            EXECUTE FUNCTION public.reference_analysis_contract_version_immutable()$$;
        EXECUTE $$CREATE TRIGGER trg_common_reference_analyses_contract_version_immutable
            BEFORE UPDATE ON public.common_reference_analyses FOR EACH ROW
            EXECUTE FUNCTION public.reference_analysis_contract_version_immutable()$$;
        EXECUTE 'CREATE INDEX idx_reference_analyses_user_contract_created ON public.reference_analyses (user_id, contract_version, created_at DESC)';
        EXECUTE 'CREATE INDEX idx_common_reference_analyses_user_contract_created ON public.common_reference_analyses (user_id, contract_version, created_at DESC)';
        created_now := true;
    ELSIF column_count <> 2 OR constraint_count <> 2 OR trigger_count <> 2 OR index_count <> 2 OR function_count <> 1 THEN
        RAISE EXCEPTION 'reference contract-version migration found partial state: columns %, constraints %, triggers %, indexes %, functions %',
            column_count, constraint_count, trigger_count, index_count, function_count;
    END IF;

    IF (SELECT count(*) FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name IN ('reference_analyses', 'common_reference_analyses')
          AND column_name = 'contract_version' AND data_type = 'character varying'
          AND character_maximum_length = 64 AND is_nullable = 'YES' AND column_default IS NULL) <> 2 THEN
        RAISE EXCEPTION 'contract_version must be nullable varchar(64) with no default';
    END IF;

    SELECT md5(string_agg(item, E'\n' ORDER BY item)) INTO basic_signature FROM (
        SELECT 'column|' || format_type(a.atttypid, a.atttypmod)::text || '|' || a.attnotnull::text || '|' || a.atthasdef::text || '|' || coalesce(pg_get_expr(d.adbin, d.adrelid), '') AS item
        FROM pg_catalog.pg_attribute a JOIN pg_catalog.pg_class r ON r.oid = a.attrelid
        JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace LEFT JOIN pg_catalog.pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
        WHERE n.nspname = 'public' AND r.relname = 'reference_analyses' AND a.attname = 'contract_version' AND a.attnum > 0 AND NOT a.attisdropped
        UNION ALL
        SELECT 'constraint|' || c.conname::text || '|' || c.contype::text || '|' || c.convalidated::text || '|' || c.condeferrable::text || '|' || c.condeferred::text || '|' || pg_get_constraintdef(c.oid, true)::text
        FROM pg_catalog.pg_constraint c JOIN pg_catalog.pg_class r ON r.oid = c.conrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'reference_analyses' AND c.conname = 'ck_reference_analyses_contract_version'
        UNION ALL
        SELECT 'trigger|' || t.tgname::text || '|' || t.tgtype::text || '|' || t.tgenabled::text || '|' || t.tgfoid::regprocedure::text || '|' || pg_get_triggerdef(t.oid, true)::text
        FROM pg_catalog.pg_trigger t JOIN pg_catalog.pg_class r ON r.oid = t.tgrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'reference_analyses' AND NOT t.tgisinternal AND t.tgname = 'trg_reference_analyses_contract_version_immutable'
        UNION ALL
        SELECT 'index|' || i.relname::text || '|' || x.indisvalid::text || '|' || x.indisready::text || '|' || x.indisunique::text || '|' || x.indisprimary::text || '|' || pg_get_indexdef(i.oid, 0, true)::text
        FROM pg_catalog.pg_index x JOIN pg_catalog.pg_class i ON i.oid = x.indexrelid JOIN pg_catalog.pg_class r ON r.oid = x.indrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'reference_analyses' AND i.relname = 'idx_reference_analyses_user_contract_created'
        UNION ALL
        SELECT 'function|' || p.oid::regprocedure::text || '|' || p.provolatile::text || '|' || p.prosecdef::text || '|' || pg_get_functiondef(p.oid)::text
        FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public' AND p.proname = 'reference_analysis_contract_version_immutable' AND pg_catalog.oidvectortypes(p.proargtypes) = ''
    ) signature_items;

    SELECT md5(string_agg(item, E'\n' ORDER BY item)) INTO common_signature FROM (
        SELECT 'column|' || format_type(a.atttypid, a.atttypmod)::text || '|' || a.attnotnull::text || '|' || a.atthasdef::text || '|' || coalesce(pg_get_expr(d.adbin, d.adrelid), '') AS item
        FROM pg_catalog.pg_attribute a JOIN pg_catalog.pg_class r ON r.oid = a.attrelid
        JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace LEFT JOIN pg_catalog.pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
        WHERE n.nspname = 'public' AND r.relname = 'common_reference_analyses' AND a.attname = 'contract_version' AND a.attnum > 0 AND NOT a.attisdropped
        UNION ALL
        SELECT 'constraint|' || c.conname::text || '|' || c.contype::text || '|' || c.convalidated::text || '|' || c.condeferrable::text || '|' || c.condeferred::text || '|' || pg_get_constraintdef(c.oid, true)::text
        FROM pg_catalog.pg_constraint c JOIN pg_catalog.pg_class r ON r.oid = c.conrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'common_reference_analyses' AND c.conname = 'ck_common_reference_analyses_contract_version'
        UNION ALL
        SELECT 'trigger|' || t.tgname::text || '|' || t.tgtype::text || '|' || t.tgenabled::text || '|' || t.tgfoid::regprocedure::text || '|' || pg_get_triggerdef(t.oid, true)::text
        FROM pg_catalog.pg_trigger t JOIN pg_catalog.pg_class r ON r.oid = t.tgrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'common_reference_analyses' AND NOT t.tgisinternal AND t.tgname = 'trg_common_reference_analyses_contract_version_immutable'
        UNION ALL
        SELECT 'index|' || i.relname::text || '|' || x.indisvalid::text || '|' || x.indisready::text || '|' || x.indisunique::text || '|' || x.indisprimary::text || '|' || pg_get_indexdef(i.oid, 0, true)::text
        FROM pg_catalog.pg_index x JOIN pg_catalog.pg_class i ON i.oid = x.indexrelid JOIN pg_catalog.pg_class r ON r.oid = x.indrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
        WHERE n.nspname = 'public' AND r.relname = 'common_reference_analyses' AND i.relname = 'idx_common_reference_analyses_user_contract_created'
        UNION ALL
        SELECT 'function|' || p.oid::regprocedure::text || '|' || p.provolatile::text || '|' || p.prosecdef::text || '|' || pg_get_functiondef(p.oid)::text
        FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public' AND p.proname = 'reference_analysis_contract_version_immutable' AND pg_catalog.oidvectortypes(p.proargtypes) = ''
    ) signature_items;

    IF basic_signature IS NULL OR common_signature IS NULL THEN
        RAISE EXCEPTION 'contract-version catalog signatures are incomplete';
    END IF;
    SELECT col_description(a.attrelid, a.attnum) INTO basic_comment FROM pg_catalog.pg_attribute a
    JOIN pg_catalog.pg_class r ON r.oid = a.attrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
    WHERE n.nspname = 'public' AND r.relname = 'reference_analyses' AND a.attname = 'contract_version';
    SELECT col_description(a.attrelid, a.attnum) INTO common_comment FROM pg_catalog.pg_attribute a
    JOIN pg_catalog.pg_class r ON r.oid = a.attrelid JOIN pg_catalog.pg_namespace n ON n.oid = r.relnamespace
    WHERE n.nspname = 'public' AND r.relname = 'common_reference_analyses' AND a.attname = 'contract_version';

    IF created_now THEN
        EXECUTE format('COMMENT ON COLUMN public.reference_analyses.contract_version IS %L', 'bukae-contract-version/v2/' || basic_signature);
        EXECUTE format('COMMENT ON COLUMN public.common_reference_analyses.contract_version IS %L', 'bukae-contract-version/v2/' || common_signature);
    ELSIF basic_comment IS DISTINCT FROM 'bukae-contract-version/v2/' || basic_signature
       OR common_comment IS DISTINCT FROM 'bukae-contract-version/v2/' || common_signature THEN
        RAISE EXCEPTION 'contract-version catalog signature mismatch; manual repair is forbidden';
    END IF;
END;
$migration$;

-- Postflight is the exact signature comparison above. On any error this transaction rolls back.
-- After COMMIT there is no rollback: do not drop markers, remove signatures, or backfill NULL values.
COMMIT;
