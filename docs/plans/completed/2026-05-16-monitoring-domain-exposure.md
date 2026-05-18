# Monitoring Domain Exposure Plan

Date: 2026-05-16

Status: completed

## Completion Update - 2026-05-18

Verified from local machine and API EC2:

- `monitoring.bukae.co.kr` resolves to `43.201.144.113`.
- HTTP `80` is reachable and redirects to HTTPS.
- HTTPS `443` is reachable.
- `https://monitoring.bukae.co.kr` returns Nginx Basic Auth `401` before credentials.
- Grafana runs behind Nginx and is not exposed directly on public port `3000`.
- Grafana container is bound to `127.0.0.1:3000`.
- Prometheus is bound to `127.0.0.1:9090`.
- Loki is bound to `127.0.0.1:3100`.
- API server is bound to loopback and stays behind Nginx/internal access.
- Nginx config includes Basic Auth, Certbot TLS, HSTS, and proxying to `127.0.0.1:3000`.
- Grafana `GF_SERVER_ROOT_URL` is `https://monitoring.bukae.co.kr`.
- API runtime env uses `APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr`.
- API runtime env keeps Prometheus and Loki query clients on local URLs.
- `/home/ubuntu/monitoring/smoke-check.sh` passed on API EC2.

This plan is complete. Follow-up observability work is tracked separately in:

- `2026-05-18-product-ai-observability-followup.md`

## Goal

Expose Grafana through:

```text
https://monitoring.bukae.co.kr
```

while keeping Prometheus, Loki, and Grafana container ports private on the API EC2 host.

The Spring admin page `/admin/monitoring` should keep using Bukae admin authentication, and its Grafana links should point to the public protected Grafana URL after rollout:

```text
APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr
```

## Current State

- API EC2 public IP: `43.201.144.113`
- API EC2 private IP: `172.31.45.40`
- Grafana runs on API EC2 as Docker container `bukae-grafana`.
- Grafana host port is bound to localhost only:

```text
127.0.0.1:3000 -> Grafana
```

- Prometheus and Loki are also intended to stay private:

```text
127.0.0.1:9090 -> Prometheus
127.0.0.1:3100 -> Loki
```

- `/admin/monitoring` is already protected by Spring controller-side admin refresh-session verification.
- Grafana itself has separate Grafana authentication.
- Current Grafana link base URL defaults to:

```text
http://127.0.0.1:3000
```

This works only with SSH tunneling.

## Target Architecture

```text
Team browser
  |
  | HTTPS 443
  v
monitoring.bukae.co.kr
  |
  v
API EC2 Nginx reverse proxy
  |
  | http://127.0.0.1:3000
  v
Grafana container
```

Services that must not be exposed directly:

```text
Grafana container port 3000
Prometheus port 9090
Loki port 3100
node_exporter ports
cAdvisor port
DCGM exporter port
```

Only `80` and `443` should be reachable externally for the monitoring domain.

## Security Model

There are two separate admin surfaces:

1. Bukae Spring admin page
   - Path: `/admin/monitoring`
   - Auth: Bukae refresh cookie + admin role check

2. Grafana
   - Domain: `https://monitoring.bukae.co.kr`
   - Auth: Grafana login
   - Optional extra guard: Nginx Basic Auth

Important:

- Bukae admin login does not automatically authenticate Grafana.
- Grafana should not be proxied through the Spring app.
- Grafana should not be made anonymous.
- Grafana admin password must remain strong.
- Prometheus and Loki must not be directly public.

Recommended first rollout:

```text
Nginx Basic Auth + Grafana Login
```

Reason:

- Simple.
- No additional identity provider required.
- Easy to remove later if Grafana SSO/OAuth is added.
- Good enough for a small team.

## Phase 0: Preflight

### 0.1 Confirm DNS Authority

Check where `bukae.co.kr` DNS is actually managed:

```bash
dig NS bukae.co.kr
```

Decision:

- If Gabia nameservers are returned, add DNS record in Gabia.
- If another provider is returned, add the record there instead.

### 0.2 Confirm EC2 Public IP Stability

Check whether `43.201.144.113` is an Elastic IP.

If it is not Elastic IP:

- allocate Elastic IP
- associate it with API EC2
- update existing API DNS records if needed

Reason:

EC2 auto-assigned public IP can change after stop/start. A DNS record pointing to a non-elastic public IP is fragile.

### 0.3 Confirm Current Monitoring Stack

On API EC2:

```bash
sudo docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
curl -fsS http://127.0.0.1:3000/api/health
curl -fsS http://127.0.0.1:9090/-/ready
curl -fsS http://127.0.0.1:3100/ready
```

Acceptance:

- `bukae-grafana` is healthy/reachable locally.
- Prometheus and Loki stay localhost-only.

## Phase 1: Gabia DNS

Add an A record:

```text
Type: A
Host/Name: monitoring
Value: 43.201.144.113
TTL: 300 or provider default
```

Result:

```text
monitoring.bukae.co.kr -> 43.201.144.113
```

Validation:

```bash
dig monitoring.bukae.co.kr
dig +short monitoring.bukae.co.kr
```

Acceptance:

```text
43.201.144.113
```

appears in the answer section.

## Phase 2: AWS Security Group

Open only:

```text
TCP 80  0.0.0.0/0
TCP 443 0.0.0.0/0
```

Keep closed externally:

```text
TCP 3000 Grafana
TCP 9090 Prometheus
TCP 3100 Loki
TCP 9100 node_exporter
TCP 8080 cAdvisor
TCP 9400 DCGM exporter
```

If API service is already public through `8080`, evaluate separately. This plan does not require exposing Grafana/Prometheus/Loki ports.

Acceptance:

From local machine:

```bash
nc -vz monitoring.bukae.co.kr 80
nc -vz monitoring.bukae.co.kr 443
nc -vz monitoring.bukae.co.kr 3000
```

Expected:

- 80 open before certbot.
- 443 open after certbot.
- 3000 closed.

## Phase 3: Nginx Reverse Proxy

Install Nginx and Certbot on API EC2 if missing:

```bash
sudo apt update
sudo apt install -y nginx certbot python3-certbot-nginx apache2-utils
```

Create:

```text
/etc/nginx/sites-available/monitoring.bukae.co.kr
```

Initial HTTP config:

```nginx
server {
    listen 80;
    server_name monitoring.bukae.co.kr;

    location / {
        proxy_pass http://127.0.0.1:3000;
        proxy_http_version 1.1;

        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
    }
}
```

Enable site:

```bash
sudo ln -s /etc/nginx/sites-available/monitoring.bukae.co.kr /etc/nginx/sites-enabled/monitoring.bukae.co.kr
sudo nginx -t
sudo systemctl reload nginx
```

Acceptance:

```bash
curl -I http://monitoring.bukae.co.kr
```

should return an HTTP response from Nginx/Grafana, not a connection failure.

## Phase 4: Basic Auth Guard

Create Basic Auth file:

```bash
sudo htpasswd -c /etc/nginx/.htpasswd bukae-admin
```

Add inside `location /`:

```nginx
auth_basic "Bukae Monitoring";
auth_basic_user_file /etc/nginx/.htpasswd;
```

Reload:

```bash
sudo nginx -t
sudo systemctl reload nginx
```

Acceptance:

```bash
curl -I http://monitoring.bukae.co.kr
```

should return:

```text
401 Unauthorized
WWW-Authenticate: Basic
```

Browser access should show Basic Auth prompt first, then Grafana login.

## Phase 5: HTTPS

Issue Let’s Encrypt certificate:

```bash
sudo certbot --nginx -d monitoring.bukae.co.kr
```

Choose redirect HTTP to HTTPS.

Validation:

```bash
curl -I https://monitoring.bukae.co.kr
sudo certbot renew --dry-run
```

Acceptance:

- HTTPS certificate is valid.
- HTTP redirects to HTTPS.
- Basic Auth still applies.
- Grafana login page loads after Basic Auth.

## Phase 6: Grafana Root URL

Update monitoring stack environment:

```bash
cd /home/ubuntu/monitoring
GRAFANA_ADMIN_PASSWORD='<existing-password>' \
GRAFANA_ROOT_URL='https://monitoring.bukae.co.kr' \
docker compose up -d
```

Reason:

Grafana uses `root_url` for links, redirects, callbacks, and asset path assumptions.

Validation:

```bash
sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-grafana | grep GF_SERVER_ROOT_URL
curl -fsS http://127.0.0.1:3000/api/health
```

Acceptance:

```text
GF_SERVER_ROOT_URL=https://monitoring.bukae.co.kr
```

## Phase 7: Spring Admin Link Base URL

Update API deployment environment:

```text
APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr
```

Current deploy workflow already supports:

```text
APP_MONITORING_GRAFANA_BASE_URL=${{ secrets.APP_MONITORING_GRAFANA_BASE_URL || 'http://127.0.0.1:3000' }}
```

So add/update GitHub Repository Secret:

```text
APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr
```

Then redeploy API.

Validation:

```bash
sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep APP_MONITORING_GRAFANA_BASE_URL
```

Acceptance:

```text
APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr
```

## Phase 8: End-to-End Validation

From browser:

1. Open Bukae app.
2. Login as admin.
3. Open `/admin/monitoring`.
4. Confirm monitoring summary loads.
5. Click `Grafana Logs`.
6. Confirm browser goes to:

```text
https://monitoring.bukae.co.kr/...
```

7. Pass Nginx Basic Auth.
8. Login to Grafana.
9. Confirm dashboard/explore loads.

CLI checks:

```bash
curl -I https://monitoring.bukae.co.kr
curl -I http://monitoring.bukae.co.kr
curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/admin/monitoring
```

Expected:

- HTTPS is reachable.
- HTTP redirects to HTTPS.
- unauthenticated `/admin/monitoring` returns `401`.

## Phase 9: Monitoring and Alert Checks

Confirm existing monitoring still works:

```bash
curl -fsS http://127.0.0.1:9090/-/ready
curl -fsS http://127.0.0.1:3100/ready
curl -G 'http://127.0.0.1:3100/loki/api/v1/query' \
  --data-urlencode 'query={service="api-server"}'
```

Confirm API scheduled log alerts still target local Loki:

```bash
sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep APP_MONITORING_LOKI_BASE_URL
```

Expected:

```text
APP_MONITORING_LOKI_BASE_URL=http://127.0.0.1:3100
```

Do not point Spring’s Loki query client at the public monitoring domain. Keep it local.

## Rollback Plan

### DNS rollback

Remove or disable Gabia A record:

```text
monitoring -> 43.201.144.113
```

### Nginx rollback

Disable site:

```bash
sudo rm /etc/nginx/sites-enabled/monitoring.bukae.co.kr
sudo nginx -t
sudo systemctl reload nginx
```

### Spring link rollback

Reset GitHub secret or remove it:

```text
APP_MONITORING_GRAFANA_BASE_URL=http://127.0.0.1:3000
```

Redeploy API.

### Grafana rollback

Restart monitoring stack with old root URL:

```bash
cd /home/ubuntu/monitoring
GRAFANA_ADMIN_PASSWORD='<existing-password>' \
GRAFANA_ROOT_URL='http://localhost:3000' \
docker compose up -d
```

## Risks

### Risk: Public Grafana Exposure

Impact:

- Grafana login page becomes internet reachable.

Mitigation:

- Keep Grafana port `3000` closed.
- Use HTTPS.
- Use strong Grafana admin password.
- Add Nginx Basic Auth.
- Later consider IP allowlist or Grafana OAuth.

### Risk: DNS Points to Non-Elastic IP

Impact:

- EC2 stop/start can break monitoring domain.

Mitigation:

- Use Elastic IP for API EC2 before relying on DNS.

### Risk: Basic Auth Credential Sharing

Impact:

- Shared password can leak.

Mitigation:

- Use a strong password.
- Rotate if shared externally.
- Later replace with Grafana OAuth/SSO.

### Risk: Certbot HTTP Challenge Fails

Impact:

- HTTPS certificate cannot be issued.

Mitigation:

- Confirm DNS first.
- Open port 80 temporarily/permanently for redirect.
- Confirm Nginx `server_name` matches exactly.

## Completion Criteria

- [x] `dig monitoring.bukae.co.kr` returns `43.201.144.113`.
- [x] EC2 security group allows `80` and `443`.
- [x] EC2 security group does not expose `3000`, `9090`, `3100`.
- [x] Nginx proxies `monitoring.bukae.co.kr` to `127.0.0.1:3000`.
- [x] Basic Auth is enabled.
- [x] Let’s Encrypt HTTPS certificate is issued.
- [x] HTTP redirects to HTTPS.
- [x] Grafana root URL is `https://monitoring.bukae.co.kr`.
- [x] GitHub secret `APP_MONITORING_GRAFANA_BASE_URL` is set to `https://monitoring.bukae.co.kr`.
- [x] API redeploy includes updated Grafana base URL.
- [x] `/admin/monitoring` Grafana links open `https://monitoring.bukae.co.kr`.
- [x] Prometheus and Loki remain local-only.
- [x] Existing monitoring summary remains healthy.
