# LLM Validation Failure Spike

## Signal

- Grafana: `Bukae AI Cost and Quality Overview` > `Failures by Stage and Category`
- Prometheus: `sum by (stage, failure_category) (bukae_ai_failures_window_total)`
- Loki: worker logs contain structured output parse or validation errors.

## First Check

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "curl -G -fsS http://127.0.0.1:3100/loki/api/v1/query --data-urlencode 'query={service=\"bukae-ai-worker\"} |~ \"validation|json_parse|Structured JSON|GenerationGuideLLMError\"'"
```

## Likely Causes

- Prompt contract changed without matching parser/schema update.
- Gemini model behavior changed or a preview model was replaced.
- Max output tokens or timeout is too low for the requested schema.
- Retry repair path accepts invalid shape or loses required fields.

## Safe Remediation

1. Identify the prompt name and failure category from the AI dashboard.
2. Inspect the last worker log lines for the same `project_id` and `prompt`.
3. Prefer prompt/schema correction over rule-based silent correction when the product contract requires model-authored output.
4. Add or update a focused unit test for the failing normalizer.

## Escalate When

- The same prompt fails across multiple projects.
- Validation failures persist after one prompt/schema fix.
- A model deprecation or API behavior change is suspected.

## Verification

Run the focused backend/AI tests for the changed prompt or parser, then confirm the failure metric stops increasing in Grafana.
