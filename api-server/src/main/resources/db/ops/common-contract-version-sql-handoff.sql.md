# User-only SQL handoff (frozen draft)

Run each labeled block separately in `psql`; the Lead does not execute any block. The APPLY and ROLLBACK blocks use the same server-generated expected constraint definitions and the same catalog signature query, so no PostgreSQL-format guess is accepted.

## Preflight (read-only)

```sql
SELECT c.conname, c.convalidated, pg_get_constraintdef(c.oid, true) AS definition,
       col_description(t.oid, a.attnum) AS signature_comment
FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid
JOIN pg_namespace n ON n.oid=t.relnamespace
JOIN pg_attribute a ON a.attrelid=t.oid AND a.attname='contract_version'
WHERE n.nspname='public' AND t.relname='common_reference_analyses'
  AND c.conname='ck_common_reference_analyses_contract_version';
SELECT contract_version, count(*) FROM public.common_reference_analyses
GROUP BY contract_version ORDER BY contract_version NULLS FIRST;
```

## Apply (idempotent and fail-closed)

```sql
BEGIN;
SET LOCAL lock_timeout='5s';
LOCK TABLE public.common_reference_analyses IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE expected_common_contract(contract_version varchar(64)) ON COMMIT DROP;
ALTER TABLE expected_common_contract ADD CONSTRAINT expected_common_v2
  CHECK (contract_version IS NULL OR contract_version = 'reference-common.v2');
ALTER TABLE expected_common_contract ADD CONSTRAINT expected_common_target
  CHECK (contract_version IS NULL OR contract_version IN ('reference-common.v2','reference-common.v3'));
CREATE OR REPLACE FUNCTION pg_temp.common_signature() RETURNS text LANGUAGE sql STABLE AS $$
 SELECT md5(string_agg(item,E'\n' ORDER BY item)) FROM (
 SELECT 'column|'||format_type(a.atttypid,a.atttypmod)::text||'|'||a.attnotnull::text||'|'||a.atthasdef::text||'|'||coalesce(pg_get_expr(d.adbin,d.adrelid),'') item
 FROM pg_attribute a JOIN pg_class r ON r.oid=a.attrelid JOIN pg_namespace n ON n.oid=r.relnamespace LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
 WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND a.attname='contract_version' AND a.attnum>0 AND NOT a.attisdropped
 UNION ALL SELECT 'constraint|'||c.conname::text||'|'||c.contype::text||'|'||c.convalidated::text||'|'||c.condeferrable::text||'|'||c.condeferred::text||'|'||pg_get_constraintdef(c.oid,true)::text
 FROM pg_constraint c JOIN pg_class r ON r.oid=c.conrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND c.conname='ck_common_reference_analyses_contract_version'
 UNION ALL SELECT 'trigger|'||t.tgname::text||'|'||t.tgtype::text||'|'||t.tgenabled::text||'|'||t.tgfoid::regprocedure::text||'|'||pg_get_triggerdef(t.oid,true)::text
 FROM pg_trigger t JOIN pg_class r ON r.oid=t.tgrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND NOT t.tgisinternal AND t.tgname='trg_common_reference_analyses_contract_version_immutable'
 UNION ALL SELECT 'index|'||i.relname::text||'|'||x.indisvalid::text||'|'||x.indisready::text||'|'||x.indisunique::text||'|'||x.indisprimary::text||'|'||pg_get_indexdef(i.oid,0,true)::text
 FROM pg_index x JOIN pg_class i ON i.oid=x.indexrelid JOIN pg_class r ON r.oid=x.indrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND i.relname='idx_common_reference_analyses_user_contract_created'
 UNION ALL SELECT 'function|'||p.oid::regprocedure::text||'|'||p.provolatile::text||'|'||p.prosecdef::text||'|'||pg_get_functiondef(p.oid)::text
 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='reference_analysis_contract_version_immutable' AND oidvectortypes(p.proargtypes)=''
 ) s $$;
DO $apply$
DECLARE live_def text; v2_def text; target_def text; sig text; comment text; bad bigint; cnt int;
BEGIN
 SELECT pg_get_constraintdef(c.oid,true) INTO live_def FROM pg_constraint c WHERE c.conrelid='public.common_reference_analyses'::regclass AND c.conname='ck_common_reference_analyses_contract_version';
 SELECT pg_get_constraintdef(c.oid,true) INTO v2_def FROM pg_constraint c WHERE c.conrelid='expected_common_contract'::regclass AND c.conname='expected_common_v2';
 SELECT pg_get_constraintdef(c.oid,true) INTO target_def FROM pg_constraint c WHERE c.conrelid='expected_common_contract'::regclass AND c.conname='expected_common_target';
 SELECT col_description('public.common_reference_analyses'::regclass,a.attnum) INTO comment FROM pg_attribute a WHERE a.attrelid='public.common_reference_analyses'::regclass AND a.attname='contract_version' AND a.attnum>0 AND NOT a.attisdropped;
 SELECT count(*) INTO cnt FROM pg_constraint c WHERE c.conrelid='public.common_reference_analyses'::regclass AND c.conname='ck_common_reference_analyses_contract_version' AND c.convalidated;
 IF live_def IS NULL OR cnt<>1 THEN RAISE EXCEPTION 'unexpected common constraint state'; END IF;
 SELECT count(*) INTO cnt FROM information_schema.columns WHERE table_schema='public' AND table_name='common_reference_analyses' AND column_name='contract_version' AND data_type='character varying' AND character_maximum_length=64 AND is_nullable='YES' AND column_default IS NULL; IF cnt<>1 THEN RAISE EXCEPTION 'unexpected common column state'; END IF;
 SELECT count(*) INTO cnt FROM pg_trigger t WHERE t.tgrelid='public.common_reference_analyses'::regclass AND NOT t.tgisinternal AND t.tgname='trg_common_reference_analyses_contract_version_immutable'; IF cnt<>1 THEN RAISE EXCEPTION 'unexpected common trigger state'; END IF;
 SELECT count(*) INTO cnt FROM pg_class i JOIN pg_index x ON x.indexrelid=i.oid WHERE x.indrelid='public.common_reference_analyses'::regclass AND i.relname='idx_common_reference_analyses_user_contract_created'; IF cnt<>1 THEN RAISE EXCEPTION 'unexpected common index state'; END IF;
 SELECT count(*) INTO cnt FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='reference_analysis_contract_version_immutable' AND oidvectortypes(p.proargtypes)=''; IF cnt<>1 THEN RAISE EXCEPTION 'unexpected common function state'; END IF;
 SELECT count(*) INTO bad FROM public.common_reference_analyses WHERE contract_version IS NOT NULL AND contract_version NOT IN ('reference-common.v2','reference-common.v3'); IF bad<>0 THEN RAISE EXCEPTION 'unsupported stored versions: %',bad; END IF;
 sig:=pg_temp.common_signature(); IF comment IS DISTINCT FROM 'bukae-contract-version/v2/'||sig THEN RAISE EXCEPTION 'catalog signature comment mismatch'; END IF;
 IF live_def=target_def THEN RETURN; END IF;
 IF live_def<>v2_def THEN RAISE EXCEPTION 'unexpected constraint definition'; END IF;
 ALTER TABLE public.common_reference_analyses DROP CONSTRAINT ck_common_reference_analyses_contract_version;
 ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version CHECK (contract_version IS NULL OR contract_version IN ('reference-common.v2','reference-common.v3'));
 sig:=pg_temp.common_signature();
 EXECUTE format('COMMENT ON COLUMN public.common_reference_analyses.contract_version IS %L','bukae-contract-version/v2/'||sig);
END $apply$;
COMMIT;
```

## Verification (read-only)

```sql
SELECT c.convalidated, pg_get_constraintdef(c.oid,true) AS definition,
       col_description(t.oid,a.attnum) AS signature_comment
FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid JOIN pg_attribute a ON a.attrelid=t.oid AND a.attname='contract_version'
WHERE c.conrelid='public.common_reference_analyses'::regclass AND c.conname='ck_common_reference_analyses_contract_version';
SELECT contract_version,count(*) FROM public.common_reference_analyses GROUP BY contract_version ORDER BY contract_version NULLS FIRST;
```

## Conditional rollback (only while Common readiness is closed and no v3 rows exist)

```sql
BEGIN;
SET LOCAL lock_timeout='5s';
LOCK TABLE public.common_reference_analyses IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE expected_common_contract(contract_version varchar(64)) ON COMMIT DROP;
ALTER TABLE expected_common_contract ADD CONSTRAINT expected_common_v2 CHECK (contract_version IS NULL OR contract_version = 'reference-common.v2');
ALTER TABLE expected_common_contract ADD CONSTRAINT expected_common_target CHECK (contract_version IS NULL OR contract_version IN ('reference-common.v2','reference-common.v3'));
CREATE OR REPLACE FUNCTION pg_temp.common_signature() RETURNS text LANGUAGE sql STABLE AS $$
 SELECT md5(string_agg(item,E'\n' ORDER BY item)) FROM (
 SELECT 'column|'||format_type(a.atttypid,a.atttypmod)::text||'|'||a.attnotnull::text||'|'||a.atthasdef::text||'|'||coalesce(pg_get_expr(d.adbin,d.adrelid),'') item FROM pg_attribute a JOIN pg_class r ON r.oid=a.attrelid JOIN pg_namespace n ON n.oid=r.relnamespace LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND a.attname='contract_version' AND a.attnum>0 AND NOT a.attisdropped
 UNION ALL SELECT 'constraint|'||c.conname::text||'|'||c.contype::text||'|'||c.convalidated::text||'|'||c.condeferrable::text||'|'||c.condeferred::text||'|'||pg_get_constraintdef(c.oid,true)::text FROM pg_constraint c JOIN pg_class r ON r.oid=c.conrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND c.conname='ck_common_reference_analyses_contract_version'
 UNION ALL SELECT 'trigger|'||t.tgname::text||'|'||t.tgtype::text||'|'||t.tgenabled::text||'|'||t.tgfoid::regprocedure::text||'|'||pg_get_triggerdef(t.oid,true)::text FROM pg_trigger t JOIN pg_class r ON r.oid=t.tgrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND NOT t.tgisinternal AND t.tgname='trg_common_reference_analyses_contract_version_immutable'
 UNION ALL SELECT 'index|'||i.relname::text||'|'||x.indisvalid::text||'|'||x.indisready::text||'|'||x.indisunique::text||'|'||x.indisprimary::text||'|'||pg_get_indexdef(i.oid,0,true)::text FROM pg_index x JOIN pg_class i ON i.oid=x.indexrelid JOIN pg_class r ON r.oid=x.indrelid JOIN pg_namespace n ON n.oid=r.relnamespace WHERE n.nspname='public' AND r.relname='common_reference_analyses' AND i.relname='idx_common_reference_analyses_user_contract_created'
 UNION ALL SELECT 'function|'||p.oid::regprocedure::text||'|'||p.provolatile::text||'|'||p.prosecdef::text||'|'||pg_get_functiondef(p.oid)::text FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='reference_analysis_contract_version_immutable' AND oidvectortypes(p.proargtypes)=''
 ) s $$;
DO $rollback$
DECLARE live_def text; target_def text; v2_def text; sig text; comment text; cnt int;
BEGIN
 IF EXISTS (SELECT 1 FROM public.common_reference_analyses WHERE contract_version='reference-common.v3') THEN RAISE EXCEPTION 'rollback forbidden: v3 rows exist'; END IF;
 SELECT pg_get_constraintdef(c.oid,true) INTO live_def FROM pg_constraint c WHERE c.conrelid='public.common_reference_analyses'::regclass AND c.conname='ck_common_reference_analyses_contract_version';
 SELECT pg_get_constraintdef(c.oid,true) INTO v2_def FROM pg_constraint c WHERE c.conrelid='expected_common_contract'::regclass AND c.conname='expected_common_v2';
 SELECT pg_get_constraintdef(c.oid,true) INTO target_def FROM pg_constraint c WHERE c.conrelid='expected_common_contract'::regclass AND c.conname='expected_common_target';
 SELECT col_description('public.common_reference_analyses'::regclass,a.attnum) INTO comment FROM pg_attribute a WHERE a.attrelid='public.common_reference_analyses'::regclass AND a.attname='contract_version' AND a.attnum>0 AND NOT a.attisdropped;
 SELECT count(*) INTO cnt FROM pg_constraint c WHERE c.conrelid='public.common_reference_analyses'::regclass AND c.conname='ck_common_reference_analyses_contract_version' AND c.convalidated; IF cnt<>1 THEN RAISE EXCEPTION 'rollback requires validated constraint'; END IF;
 SELECT count(*) INTO cnt FROM information_schema.columns WHERE table_schema='public' AND table_name='common_reference_analyses' AND column_name='contract_version' AND data_type='character varying' AND character_maximum_length=64 AND is_nullable='YES' AND column_default IS NULL; IF cnt<>1 THEN RAISE EXCEPTION 'rollback requires exact column state'; END IF;
 SELECT count(*) INTO cnt FROM pg_trigger t WHERE t.tgrelid='public.common_reference_analyses'::regclass AND NOT t.tgisinternal AND t.tgname='trg_common_reference_analyses_contract_version_immutable' AND t.tgenabled='O'; IF cnt<>1 THEN RAISE EXCEPTION 'rollback requires immutable trigger'; END IF;
 SELECT count(*) INTO cnt FROM pg_class i JOIN pg_index x ON x.indexrelid=i.oid WHERE x.indrelid='public.common_reference_analyses'::regclass AND i.relname='idx_common_reference_analyses_user_contract_created' AND x.indisvalid AND x.indisready; IF cnt<>1 THEN RAISE EXCEPTION 'rollback requires ready index'; END IF;
 SELECT count(*) INTO cnt FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='reference_analysis_contract_version_immutable' AND oidvectortypes(p.proargtypes)='' AND pg_get_functiondef(p.oid) LIKE '%contract_version is immutable%'; IF cnt<>1 THEN RAISE EXCEPTION 'rollback requires immutable function'; END IF;
 sig:=pg_temp.common_signature(); IF live_def<>target_def OR comment IS DISTINCT FROM 'bukae-contract-version/v2/'||sig THEN RAISE EXCEPTION 'rollback requires exact target catalog'; END IF;
 ALTER TABLE public.common_reference_analyses DROP CONSTRAINT ck_common_reference_analyses_contract_version;
 ALTER TABLE public.common_reference_analyses ADD CONSTRAINT ck_common_reference_analyses_contract_version CHECK (contract_version IS NULL OR contract_version='reference-common.v2');
 sig:=pg_temp.common_signature(); EXECUTE format('COMMENT ON COLUMN public.common_reference_analyses.contract_version IS %L','bukae-contract-version/v2/'||sig);
END $rollback$;
COMMIT;
```
