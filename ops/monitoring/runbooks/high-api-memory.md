# High API Memory

## Signal

- Grafana: `Bukae Operations Overview` > `API Host Memory`, `API JVM Heap`, `API JVM Used`
- Prometheus: JVM heap or host memory stays high for more than one scrape window.

## First Check

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "free -h && sudo docker stats --no-stream bukae-api-server"
```

## Likely Causes

- Normal JVM committed memory growth after startup.
- Large request payload, JSON serialization, or project runtime callback burst.
- Prometheus/Loki/Grafana containers competing with API memory on the same host.
- Slow DB/network calls causing more concurrent request state to remain resident.

## Safe Remediation

1. Check whether heap usage is high or only host page cache is high.
2. If only page cache is high and API latency is normal, do not restart.
3. If API memory and latency are both degraded, roll the API container through the deployment workflow or restart it during a low-risk window.

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo docker restart bukae-api-server && sleep 20 && curl -fsS http://127.0.0.1:8080/actuator/health"
```

## Escalate When

- JVM heap remains above 85% after GC cycles.
- API p95 latency rises with memory usage.
- Container restarts repeatedly or OOM events appear in Docker/kernel logs.

## Rollback

If the issue started immediately after a deploy, use the API deployment rollback path from GitHub Actions or redeploy the previous known-good image tag.
