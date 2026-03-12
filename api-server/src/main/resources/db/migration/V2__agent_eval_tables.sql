CREATE TABLE IF NOT EXISTS agent_eval_cases (
    id BIGSERIAL PRIMARY KEY,
    case_key VARCHAR(100) NOT NULL UNIQUE,
    title VARCHAR(200) NOT NULL,
    target_metric VARCHAR(100) NOT NULL,
    threshold_value DOUBLE PRECISION NOT NULL,
    comparison_operator VARCHAR(20) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    notes TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_eval_cases_case_key
    ON agent_eval_cases(case_key);

CREATE TABLE IF NOT EXISTS agent_eval_results (
    id BIGSERIAL PRIMARY KEY,
    case_id BIGINT,
    metric_name VARCHAR(100) NOT NULL,
    metric_value DOUBLE PRECISION NOT NULL,
    metric_unit VARCHAR(20) NOT NULL,
    passed BOOLEAN NOT NULL,
    sample_size BIGINT NOT NULL,
    summary_data JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_agent_eval_results_case
        FOREIGN KEY (case_id)
        REFERENCES agent_eval_cases(id)
);

CREATE INDEX IF NOT EXISTS idx_agent_eval_results_case_id
    ON agent_eval_results(case_id);

CREATE INDEX IF NOT EXISTS idx_agent_eval_results_metric_name
    ON agent_eval_results(metric_name);
