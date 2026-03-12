CREATE TABLE IF NOT EXISTS agent_runs (
    run_id UUID PRIMARY KEY,
    job_id UUID NOT NULL,
    state_version BIGINT NOT NULL DEFAULT 0,
    active_command_version BIGINT NOT NULL DEFAULT 0,
    workflow_version VARCHAR(50) NOT NULL DEFAULT 'v1',
    prompt_bundle_version VARCHAR(100),
    model_route_version VARCHAR(100),
    planning_mode VARCHAR(50),
    status VARCHAR(50) NOT NULL DEFAULT 'RUNNING',
    started_at TIMESTAMP,
    ended_at TIMESTAMP,
    terminal_status VARCHAR(50),
    last_heartbeat_at TIMESTAMP,
    lease_until TIMESTAMP,
    last_checkpoint_stage VARCHAR(100),
    recovery_attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_runs_job_id ON agent_runs (job_id);
CREATE INDEX IF NOT EXISTS idx_agent_runs_status_lease_until ON agent_runs (status, lease_until);

CREATE TABLE IF NOT EXISTS agent_node_executions (
    id BIGSERIAL PRIMARY KEY,
    run_id UUID NOT NULL,
    job_id UUID NOT NULL,
    command_version BIGINT NOT NULL,
    node_name VARCHAR(100) NOT NULL,
    attempt INTEGER NOT NULL DEFAULT 1,
    model_name VARCHAR(100),
    prompt_version VARCHAR(100),
    latency_ms INTEGER,
    status VARCHAR(50) NOT NULL,
    error_code VARCHAR(100),
    started_at TIMESTAMP,
    ended_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_node_executions_run_id ON agent_node_executions (run_id);
CREATE INDEX IF NOT EXISTS idx_agent_node_executions_job_id ON agent_node_executions (job_id);

CREATE TABLE IF NOT EXISTS agent_human_approvals (
    id BIGSERIAL PRIMARY KEY,
    run_id UUID NOT NULL,
    job_id UUID NOT NULL,
    approval_type VARCHAR(100) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    reason TEXT,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_human_approvals_job_id ON agent_human_approvals (job_id);
CREATE INDEX IF NOT EXISTS idx_agent_human_approvals_run_id ON agent_human_approvals (run_id);
