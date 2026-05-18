# High API Disk Usage

## Signal

- Grafana: `Bukae Operations Overview` > `API Disk Usage`
- Prometheus: API root filesystem usage is above the alert threshold.

## First Check

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "df -h / && sudo du -h -d1 /var/lib/docker /home/ubuntu /var/log 2>/dev/null | sort -h"
```

## Likely Causes

- Docker image/container layers accumulated after repeated deploys.
- Loki or Prometheus retention volume grew faster than expected.
- Application or Nginx logs are not rotating.

## Safe Remediation

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo docker system df && sudo docker image prune -f && sudo docker builder prune -f"
```

If logs are the cause, verify rotation before deleting:

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo logrotate -d /etc/logrotate.conf | grep -E 'nginx|docker|bukae' || true"
```

## Escalate When

- Root filesystem remains above 90% after Docker cleanup.
- Loki or Prometheus volume growth is the dominant cause and retention is already at the configured minimum.
- Disk usage keeps increasing during low traffic.

## Cleanup Verification

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "df -h / && cd /home/ubuntu/monitoring && ./smoke-check.sh"
```
