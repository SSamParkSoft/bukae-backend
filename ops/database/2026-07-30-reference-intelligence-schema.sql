-- Forward-only reference intelligence schema.
-- Production execution requires a separate user-approved SQL handoff.
BEGIN;

SET LOCAL lock_timeout = '5s';

CREATE TABLE IF NOT EXISTS public.reference_categories (
    category_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id),
    name varchar(40) NOT NULL,
    normalized_name varchar(40) NOT NULL,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_categories_user_name UNIQUE (user_id, normalized_name),
    CONSTRAINT ck_reference_categories_name_length CHECK (char_length(name) BETWEEN 1 AND 40)
);

CREATE TABLE IF NOT EXISTS public.reference_analyses (
    reference_analysis_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id),
    source_id uuid NOT NULL UNIQUE,
    source_url text NOT NULL,
    platform varchar(20) NOT NULL,
    platform_video_id varchar(200) NOT NULL,
    title varchar(200) NOT NULL,
    memo text,
    status varchar(30) NOT NULL,
    failure varchar(40),
    duration_sec numeric(8,3),
    result_payload jsonb,
    timecodes jsonb,
    idempotency_key varchar(128) NOT NULL,
    credit_authorized boolean NOT NULL DEFAULT false,
    cleanup_status varchar(30) NOT NULL DEFAULT 'NOT_APPLICABLE',
    work_file_id varchar(200),
    work_file_path text,
    persistence_ack_id uuid,
    cleanup_deadline_at timestamp,
    cleanup_idempotency_key varchar(300),
    cleanup_recorded_at timestamp,
    cleanup_attempt integer NOT NULL DEFAULT 0,
    cleanup_deleted_at timestamp,
    cleanup_error text,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_analyses_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_reference_analyses_status CHECK (status IN ('QUEUED','METADATA_PENDING','ANALYZING','PERSISTING','COMPLETED','FAILED','EXPIRED')),
    CONSTRAINT ck_reference_analyses_cleanup_status CHECK (cleanup_status IN ('NOT_APPLICABLE','PENDING_ACK','DELETE_PENDING','DELETED','EXPIRED','FAILED_RETRYABLE')),
    CONSTRAINT ck_reference_analyses_duration CHECK (duration_sec IS NULL OR (duration_sec > 0 AND duration_sec <= 180))
);

CREATE TABLE IF NOT EXISTS public.reference_analysis_categories (
    reference_analysis_id uuid NOT NULL REFERENCES public.reference_analyses(reference_analysis_id) ON DELETE CASCADE,
    category_id uuid NOT NULL REFERENCES public.reference_categories(category_id) ON DELETE CASCADE,
    PRIMARY KEY (reference_analysis_id, category_id)
);

CREATE TABLE IF NOT EXISTS public.common_reference_analyses (
    common_analysis_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id),
    source_ids jsonb NOT NULL,
    title varchar(200),
    status varchar(30) NOT NULL,
    failure varchar(40),
    result_payload jsonb,
    idempotency_key varchar(128) NOT NULL,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_common_reference_analyses_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_common_reference_analyses_source_ids CHECK (
        jsonb_typeof(source_ids) = 'array'
        AND jsonb_array_length(source_ids) BETWEEN 2 AND 5
    ),
    CONSTRAINT ck_common_reference_analyses_status CHECK (status IN ('QUEUED','ANALYZING','PERSISTING','COMPLETED','FAILED','EXPIRED'))
);

CREATE TABLE IF NOT EXISTS public.reference_prompts (
    prompt_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id),
    source_type varchar(20) NOT NULL,
    source_id uuid NOT NULL,
    phase varchar(20) NOT NULL,
    question_number integer NOT NULL,
    status varchar(20) NOT NULL,
    failure varchar(40),
    prompt_text text,
    idempotency_key varchar(128) NOT NULL,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_prompts_user_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_reference_prompts_source_type CHECK (source_type IN ('INDIVIDUAL','COMMON')),
    CONSTRAINT ck_reference_prompts_phase CHECK (phase IN ('PHASE_1','PHASE_2','PHASE_3','PHASE_4','PHASE_5')),
    CONSTRAINT ck_reference_prompts_status CHECK (status IN ('QUEUED','ANALYZING','COMPLETED','FAILED','EXPIRED')),
    CONSTRAINT ck_reference_prompts_question CHECK (question_number >= 1)
);

CREATE TABLE IF NOT EXISTS public.reference_cleanup_receipts (
    receipt_id uuid PRIMARY KEY,
    receipt_version varchar(40) NOT NULL,
    source_id uuid NOT NULL REFERENCES public.reference_analyses(source_id),
    work_file_id varchar(200) NOT NULL,
    cleanup_status varchar(30) NOT NULL,
    idempotency_key varchar(300) NOT NULL,
    deadline_at timestamp NOT NULL,
    recorded_at timestamp NOT NULL,
    attempt integer NOT NULL,
    deleted_at timestamp,
    error text,
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    CONSTRAINT uk_reference_cleanup_receipts_key UNIQUE (source_id, work_file_id, receipt_version),
    CONSTRAINT ck_reference_cleanup_receipts_version CHECK (receipt_version = 'reference_cleanup_receipt.v1'),
    CONSTRAINT ck_reference_cleanup_receipts_status CHECK (cleanup_status IN ('DELETED','FAILED_RETRYABLE','EXPIRED')),
    CONSTRAINT ck_reference_cleanup_receipts_attempt CHECK (attempt >= 0)
);

CREATE INDEX IF NOT EXISTS idx_reference_categories_user_id
    ON public.reference_categories (user_id, name);
CREATE INDEX IF NOT EXISTS idx_reference_analyses_user_created
    ON public.reference_analyses (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reference_analyses_status
    ON public.reference_analyses (status);
CREATE INDEX IF NOT EXISTS idx_common_reference_analyses_user_created
    ON public.common_reference_analyses (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reference_prompts_user_created
    ON public.reference_prompts (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reference_cleanup_receipts_deadline
    ON public.reference_cleanup_receipts (cleanup_status, deadline_at);

COMMIT;
