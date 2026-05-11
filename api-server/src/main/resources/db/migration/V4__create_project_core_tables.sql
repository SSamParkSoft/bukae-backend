-- ======================================================
-- BUKAE Project Core Schema
-- 새 Project 기반 플로우의 제품 시스템 오브 레코드 테이블
-- ======================================================

CREATE TABLE IF NOT EXISTS projects (
    project_id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL,
    current_step VARCHAR(50) NOT NULL,
    category VARCHAR(50),
    title VARCHAR(200),
    benchmark_url TEXT,
    active_brief_version_id UUID,
    active_workflow_id VARCHAR(100),
    active_run_id VARCHAR(100),
    last_error_code VARCHAR(100),
    last_error_message TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT projects_status_check CHECK (
        status IN (
            'CREATED',
            'BENCHMARK_SUBMITTED',
            'BENCHMARK_ANALYZING',
            'BENCHMARK_READY',
            'REFERENCE_SELECTION_READY',
            'INTAKE_READY',
            'PLANNING_READY',
            'PLANNING_IN_PROGRESS',
            'BRIEF_REVIEW_READY',
            'BRIEF_APPROVED',
            'GENERATION_IN_PROGRESS',
            'COMPLETED',
            'FAILED',
            'CANCELLED'
        )
    ),
    CONSTRAINT projects_category_check CHECK (
        category IS NULL OR category IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_projects_user_id
    ON projects(user_id);

CREATE INDEX IF NOT EXISTS idx_projects_status
    ON projects(status);

CREATE INDEX IF NOT EXISTS idx_projects_user_id_updated_at
    ON projects(user_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_projects_active_workflow_id
    ON projects(active_workflow_id);


CREATE TABLE IF NOT EXISTS benchmark_submissions (
    benchmark_submission_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    source_url TEXT NOT NULL,
    normalized_source_url TEXT,
    platform_type VARCHAR(50),
    status VARCHAR(50) NOT NULL,
    requested_reference_points JSONB,
    submitted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_benchmark_submissions_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT benchmark_submissions_platform_type_check CHECK (
        platform_type IS NULL OR platform_type IN (
            'YOUTUBE',
            'INSTAGRAM',
            'TIKTOK',
            'OTHER'
        )
    ),
    CONSTRAINT benchmark_submissions_status_check CHECK (
        status IN (
            'SUBMITTED',
            'NORMALIZED',
            'ANALYZING',
            'COMPLETED',
            'FAILED'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_benchmark_submissions_project_id
    ON benchmark_submissions(project_id);

CREATE INDEX IF NOT EXISTS idx_benchmark_submissions_status
    ON benchmark_submissions(status);

CREATE INDEX IF NOT EXISTS idx_benchmark_submissions_platform_type
    ON benchmark_submissions(platform_type);


CREATE TABLE IF NOT EXISTS benchmark_assets (
    benchmark_asset_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    benchmark_submission_id UUID,
    source_video_storage_key TEXT,
    source_video_url TEXT,
    skeleton_storage_key TEXT,
    breakdown_storage_key TEXT,
    thumbnail_storage_key TEXT,
    artifact_manifest JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_benchmark_assets_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_benchmark_assets_submission
        FOREIGN KEY (benchmark_submission_id)
        REFERENCES benchmark_submissions(benchmark_submission_id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_benchmark_assets_project_id
    ON benchmark_assets(project_id);

CREATE INDEX IF NOT EXISTS idx_benchmark_assets_submission_id
    ON benchmark_assets(benchmark_submission_id);


CREATE TABLE IF NOT EXISTS benchmark_analyses (
    benchmark_analysis_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    benchmark_submission_id UUID,
    benchmark_asset_id UUID,
    analysis_version VARCHAR(100) NOT NULL,
    status VARCHAR(50) NOT NULL,
    video_type_guess VARCHAR(50),
    hook_summary TEXT,
    edit_pace VARCHAR(50),
    subtitle_style_summary TEXT,
    narration_style_summary TEXT,
    persuasion_structure_summary TEXT,
    target_audience_guess TEXT,
    adaptable_elements JSONB,
    do_not_copy_elements JSONB,
    benchmark_profile JSONB NOT NULL,
    benchmark_dna JSONB NOT NULL,
    risk_report JSONB NOT NULL,
    analysis_raw_payload JSONB,
    completed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_benchmark_analyses_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_benchmark_analyses_submission
        FOREIGN KEY (benchmark_submission_id)
        REFERENCES benchmark_submissions(benchmark_submission_id)
        ON DELETE SET NULL,
    CONSTRAINT fk_benchmark_analyses_asset
        FOREIGN KEY (benchmark_asset_id)
        REFERENCES benchmark_assets(benchmark_asset_id)
        ON DELETE SET NULL,
    CONSTRAINT benchmark_analyses_status_check CHECK (
        status IN (
            'PENDING',
            'PROCESSING',
            'COMPLETED',
            'FAILED'
        )
    ),
    CONSTRAINT benchmark_analyses_video_type_guess_check CHECK (
        video_type_guess IS NULL OR video_type_guess IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_benchmark_analyses_project_id
    ON benchmark_analyses(project_id);

CREATE INDEX IF NOT EXISTS idx_benchmark_analyses_status
    ON benchmark_analyses(status);

CREATE INDEX IF NOT EXISTS idx_benchmark_analyses_video_type_guess
    ON benchmark_analyses(video_type_guess);

CREATE INDEX IF NOT EXISTS idx_benchmark_analyses_analysis_version
    ON benchmark_analyses(analysis_version);


CREATE TABLE IF NOT EXISTS reference_selections (
    reference_selection_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    benchmark_analysis_id UUID,
    selected_dimensions JSONB NOT NULL,
    selection_notes TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_reference_selections_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_reference_selections_analysis
        FOREIGN KEY (benchmark_analysis_id)
        REFERENCES benchmark_analyses(benchmark_analysis_id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_reference_selections_project_id
    ON reference_selections(project_id);

CREATE INDEX IF NOT EXISTS idx_reference_selections_analysis_id
    ON reference_selections(benchmark_analysis_id);


CREATE TABLE IF NOT EXISTS intake_submissions (
    intake_submission_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    category VARCHAR(50) NOT NULL,
    version_no INTEGER NOT NULL,
    status VARCHAR(50) NOT NULL,
    raw_form_payload JSONB NOT NULL,
    normalized_form_payload JSONB,
    submitted_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_intake_submissions_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_intake_submissions_project_version
        UNIQUE (project_id, version_no),
    CONSTRAINT intake_submissions_category_check CHECK (
        category IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    ),
    CONSTRAINT intake_submissions_version_no_check CHECK (version_no > 0),
    CONSTRAINT intake_submissions_status_check CHECK (
        status IN (
            'DRAFT',
            'SUBMITTED',
            'INVALIDATED'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_intake_submissions_project_id
    ON intake_submissions(project_id);

CREATE INDEX IF NOT EXISTS idx_intake_submissions_category
    ON intake_submissions(category);

CREATE INDEX IF NOT EXISTS idx_intake_submissions_status
    ON intake_submissions(status);


CREATE TABLE IF NOT EXISTS product_fact_sheets (
    product_fact_sheet_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    intake_submission_id UUID NOT NULL,
    category VARCHAR(50) NOT NULL,
    fact_sheet_payload JSONB NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_product_fact_sheets_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_product_fact_sheets_intake_submission
        FOREIGN KEY (intake_submission_id)
        REFERENCES intake_submissions(intake_submission_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_product_fact_sheets_intake_submission
        UNIQUE (intake_submission_id)
);

CREATE INDEX IF NOT EXISTS idx_product_fact_sheets_project_id
    ON product_fact_sheets(project_id);

CREATE INDEX IF NOT EXISTS idx_product_fact_sheets_intake_submission_id
    ON product_fact_sheets(intake_submission_id);


CREATE TABLE IF NOT EXISTS planning_sessions (
    planning_session_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL,
    planning_mode VARCHAR(50),
    agent_state_ref VARCHAR(200),
    latest_summary TEXT,
    turn_count INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_planning_sessions_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT planning_sessions_status_check CHECK (
        status IN (
            'NOT_STARTED',
            'DRAFTING',
            'WAITING_FOR_USER',
            'REVISING',
            'READY_FOR_APPROVAL',
            'APPROVED',
            'CANCELLED',
            'FAILED'
        )
    ),
    CONSTRAINT planning_sessions_turn_count_check CHECK (turn_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_planning_sessions_project_id
    ON planning_sessions(project_id);

CREATE INDEX IF NOT EXISTS idx_planning_sessions_status
    ON planning_sessions(status);


CREATE TABLE IF NOT EXISTS planning_messages (
    planning_message_id UUID PRIMARY KEY,
    planning_session_id UUID NOT NULL,
    project_id UUID NOT NULL,
    role VARCHAR(20) NOT NULL,
    message_type VARCHAR(50) NOT NULL,
    content TEXT,
    payload JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_planning_messages_session
        FOREIGN KEY (planning_session_id)
        REFERENCES planning_sessions(planning_session_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_planning_messages_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT planning_messages_role_check CHECK (
        role IN ('user', 'assistant', 'system')
    )
);

CREATE INDEX IF NOT EXISTS idx_planning_messages_session_id
    ON planning_messages(planning_session_id);

CREATE INDEX IF NOT EXISTS idx_planning_messages_project_id
    ON planning_messages(project_id);

CREATE INDEX IF NOT EXISTS idx_planning_messages_created_at
    ON planning_messages(created_at);


CREATE TABLE IF NOT EXISTS brief_versions (
    brief_version_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    planning_session_id UUID,
    version_no INTEGER NOT NULL,
    status VARCHAR(50) NOT NULL,
    source_type VARCHAR(50) NOT NULL,
    title VARCHAR(200),
    project_brief JSONB NOT NULL,
    adaptation_rules JSONB,
    risk_report JSONB,
    planning_summary TEXT,
    approved_by UUID,
    approved_at TIMESTAMP,
    superseded_by_brief_version_id UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brief_versions_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_brief_versions_planning_session
        FOREIGN KEY (planning_session_id)
        REFERENCES planning_sessions(planning_session_id)
        ON DELETE SET NULL,
    CONSTRAINT fk_brief_versions_superseded_by
        FOREIGN KEY (superseded_by_brief_version_id)
        REFERENCES brief_versions(brief_version_id)
        ON DELETE SET NULL,
    CONSTRAINT uq_brief_versions_project_version
        UNIQUE (project_id, version_no),
    CONSTRAINT brief_versions_version_no_check CHECK (version_no > 0),
    CONSTRAINT brief_versions_status_check CHECK (
        status IN (
            'DRAFT',
            'REVIEW_READY',
            'APPROVED',
            'SUPERSEDED'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_brief_versions_project_id
    ON brief_versions(project_id);

CREATE INDEX IF NOT EXISTS idx_brief_versions_status
    ON brief_versions(status);

CREATE INDEX IF NOT EXISTS idx_brief_versions_planning_session_id
    ON brief_versions(planning_session_id);

CREATE INDEX IF NOT EXISTS idx_brief_versions_approved_at
    ON brief_versions(approved_at);


CREATE TABLE IF NOT EXISTS generation_requests (
    generation_request_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    brief_version_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL,
    generation_mode VARCHAR(50) NOT NULL,
    variant_count INTEGER NOT NULL DEFAULT 1,
    prompt_bundle_version VARCHAR(100),
    model_route_version VARCHAR(100),
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    failed_at TIMESTAMP,
    last_error_code VARCHAR(100),
    last_error_message TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_generation_requests_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_generation_requests_brief_version
        FOREIGN KEY (brief_version_id)
        REFERENCES brief_versions(brief_version_id)
        ON DELETE RESTRICT,
    CONSTRAINT generation_requests_variant_count_check CHECK (variant_count > 0),
    CONSTRAINT generation_requests_status_check CHECK (
        status IN (
            'QUEUED',
            'PREPARING',
            'GENERATING_GUIDE',
            'GENERATING_SCRIPT',
            'REVIEWING',
            'COMPLETED',
            'FAILED',
            'CANCELLED'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_generation_requests_project_id
    ON generation_requests(project_id);

CREATE INDEX IF NOT EXISTS idx_generation_requests_brief_version_id
    ON generation_requests(brief_version_id);

CREATE INDEX IF NOT EXISTS idx_generation_requests_status
    ON generation_requests(status);

CREATE INDEX IF NOT EXISTS idx_generation_requests_created_at
    ON generation_requests(created_at);


CREATE TABLE IF NOT EXISTS generated_artifacts (
    generated_artifact_id UUID PRIMARY KEY,
    generation_request_id UUID NOT NULL,
    project_id UUID NOT NULL,
    artifact_type VARCHAR(50) NOT NULL,
    artifact_version INTEGER NOT NULL,
    storage_key TEXT NOT NULL,
    public_url TEXT,
    content_checksum VARCHAR(128),
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_generated_artifacts_generation_request
        FOREIGN KEY (generation_request_id)
        REFERENCES generation_requests(generation_request_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_generated_artifacts_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_generated_artifacts_request_type_version
        UNIQUE (generation_request_id, artifact_type, artifact_version),
    CONSTRAINT generated_artifacts_artifact_version_check CHECK (artifact_version > 0),
    CONSTRAINT generated_artifacts_artifact_type_check CHECK (
        artifact_type IN (
            'GUIDE_JSON',
            'SCRIPT_MD',
            'SUBTITLE_PLAN_JSON',
            'SHOTLIST_JSON',
            'VARIANT_BUNDLE_JSON'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_generated_artifacts_generation_request_id
    ON generated_artifacts(generation_request_id);

CREATE INDEX IF NOT EXISTS idx_generated_artifacts_project_id
    ON generated_artifacts(project_id);

CREATE INDEX IF NOT EXISTS idx_generated_artifacts_artifact_type
    ON generated_artifacts(artifact_type);


-- 순환 참조를 피하기 위해 brief_versions 생성 후 프로젝트 활성 브리프 FK를 추가한다.
ALTER TABLE projects
    ADD CONSTRAINT fk_projects_active_brief_version
    FOREIGN KEY (active_brief_version_id)
    REFERENCES brief_versions(brief_version_id)
    ON DELETE SET NULL;
