-- ======================================================
-- BUKAE Project Audit Schema
-- 새 Project 기반 플로우의 감사 / 이력 / 버전 추적 테이블
-- ======================================================

CREATE TABLE IF NOT EXISTS project_events (
    project_event_id BIGSERIAL PRIMARY KEY,
    project_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_summary TEXT,
    payload JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_project_events_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_project_events_project_id_created_at
    ON project_events(project_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_project_events_event_type
    ON project_events(event_type);


CREATE TABLE IF NOT EXISTS human_approvals (
    human_approval_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    target_type VARCHAR(50) NOT NULL,
    target_id UUID NOT NULL,
    approval_type VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    reason TEXT,
    approved_by UUID,
    approved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_human_approvals_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT human_approvals_target_type_check CHECK (
        target_type IN (
            'BRIEF',
            'GENERATION',
            'POLICY_REVIEW',
            'OTHER'
        )
    ),
    CONSTRAINT human_approvals_approval_type_check CHECK (
        approval_type IN (
            'BRIEF_APPROVAL',
            'POLICY_EXCEPTION',
            'MANUAL_REVIEW',
            'OTHER'
        )
    ),
    CONSTRAINT human_approvals_status_check CHECK (
        status IN (
            'PENDING',
            'APPROVED',
            'REJECTED',
            'CANCELLED'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_human_approvals_project_id
    ON human_approvals(project_id);

CREATE INDEX IF NOT EXISTS idx_human_approvals_target_type_target_id
    ON human_approvals(target_type, target_id);

CREATE INDEX IF NOT EXISTS idx_human_approvals_status
    ON human_approvals(status);


CREATE TABLE IF NOT EXISTS prompt_audit_records (
    prompt_audit_record_id BIGSERIAL PRIMARY KEY,
    project_id UUID NOT NULL,
    target_type VARCHAR(50) NOT NULL,
    target_id UUID NOT NULL,
    prompt_bundle_version VARCHAR(100) NOT NULL,
    model_route_version VARCHAR(100) NOT NULL,
    model_name VARCHAR(200),
    prompt_name VARCHAR(100),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_prompt_audit_records_project
        FOREIGN KEY (project_id)
        REFERENCES projects(project_id)
        ON DELETE CASCADE,
    CONSTRAINT prompt_audit_records_target_type_check CHECK (
        target_type IN (
            'PLANNING',
            'GENERATION'
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_prompt_audit_records_project_id
    ON prompt_audit_records(project_id);

CREATE INDEX IF NOT EXISTS idx_prompt_audit_records_target_type_target_id
    ON prompt_audit_records(target_type, target_id);
