-- ======================================================
-- BUKAE Project Projection Schema
-- 새 Project 기반 플로우의 UI 조회 최적화 projection 테이블
-- ======================================================

CREATE TABLE IF NOT EXISTS project_views (
    project_id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL,
    current_step VARCHAR(50) NOT NULL,
    title VARCHAR(200),
    category VARCHAR(50),
    benchmark_url TEXT,
    brief_status VARCHAR(50),
    generation_status VARCHAR(50),
    last_summary TEXT,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_project_views_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_project_views_user_id_updated_at
    ON project_views(user_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_project_views_status
    ON project_views(status);


CREATE TABLE IF NOT EXISTS benchmark_analysis_views (
    project_id UUID PRIMARY KEY,
    benchmark_analysis_id UUID NOT NULL,
    video_type_guess VARCHAR(50),
    hook_summary TEXT,
    edit_pace VARCHAR(50),
    subtitle_style_summary TEXT,
    narration_style_summary TEXT,
    persuasion_structure_summary TEXT,
    target_audience_guess TEXT,
    adaptable_elements JSONB,
    do_not_copy_elements JSONB,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_benchmark_analysis_views_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_benchmark_analysis_views_analysis
        FOREIGN KEY (benchmark_analysis_id)
        REFERENCES benchmark_analyses(benchmark_analysis_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_benchmark_analysis_views_video_type_guess
    ON benchmark_analysis_views(video_type_guess);


CREATE TABLE IF NOT EXISTS planning_views (
    project_id UUID PRIMARY KEY,
    planning_session_id UUID,
    planning_status VARCHAR(50),
    latest_summary TEXT,
    candidate_angles JSONB,
    decision_cards JSONB,
    clarifying_questions JSONB,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_planning_views_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_planning_views_session
        FOREIGN KEY (planning_session_id)
        REFERENCES planning_sessions(planning_session_id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_planning_views_planning_status
    ON planning_views(planning_status);


CREATE TABLE IF NOT EXISTS brief_views (
    project_id UUID PRIMARY KEY,
    brief_version_id UUID,
    brief_status VARCHAR(50),
    brief_title VARCHAR(200),
    brief_summary TEXT,
    hook_direction TEXT,
    target_summary TEXT,
    cta_summary TEXT,
    risk_summary TEXT,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brief_views_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_brief_views_brief_version
        FOREIGN KEY (brief_version_id)
        REFERENCES brief_versions(brief_version_id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_brief_views_brief_status
    ON brief_views(brief_status);


CREATE TABLE IF NOT EXISTS generation_views (
    project_id UUID PRIMARY KEY,
    generation_request_id UUID,
    generation_status VARCHAR(50),
    guide_url TEXT,
    script_url TEXT,
    artifact_manifest JSONB,
    last_error_message TEXT,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_generation_views_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_generation_views_generation_request
        FOREIGN KEY (generation_request_id)
        REFERENCES generation_requests(generation_request_id)
        ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_generation_views_generation_status
    ON generation_views(generation_status);
