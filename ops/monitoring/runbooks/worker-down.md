# AI Worker Down

## Signal

- Grafana: `Bukae Operations Overview` > `AI Worker Up`
- Prometheus: `up{job="bukae-ai-worker"} == 0` or worker heartbeat is stale.
- Product symptom: project steps stop progressing after benchmark, planning, or generation submission.

## First Check

```bash
ssh bukae-gpu "cd /home/bukae/bukae-ai && ps aux | grep -E 'temporal|worker|python' | grep -v grep && tail -n 200 logs/*.log 2>/dev/null || true"
```

## Likely Causes

- GPU server process is down after host restart.
- Worker virtual environment, `.env`, or Gemini key is invalid.
- Temporal target is unreachable from the GPU server.
- Worker is running but metrics exporter is disabled or blocked.

## Safe Remediation

```bash
ssh bukae-gpu "cd /home/bukae/bukae-ai && git pull && ./scripts/manage_temporal_worker.sh restart"
```

If the project uses a different worker start command on the host, use the existing systemd or tmux command instead of inventing a second process manager.

## Escalate When

- Worker starts but immediately exits.
- Temporal connection repeatedly fails.
- GPU disk or memory pressure prevents startup.

## Verification

```bash
ssh bukae-gpu "curl -fsS http://127.0.0.1:9101/metrics | grep bukae_worker_up"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "cd /home/ubuntu/monitoring && ./smoke-check.sh"
```
