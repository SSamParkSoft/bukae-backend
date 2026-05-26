# API Memory-Safe Deployment Plan

Date: 2026-05-19

Status: Active - Phase 1~3 deployed and verified, observation window pending

Owner repo:

- `bukae-backend`

Operational target:

- API EC2: `43.201.144.113`
- API container: `bukae-api-server`
- Public API domain: `api.bukae.co.kr`

## 1. Goal

API 서버 배포를 더 안전하게 만든다.

Current state note, 2026-05-20:

- Phase 1~3 have been implemented and deployed through `.github/workflows/deploy-api.yml` and
  `api-server/Dockerfile`.
- Latest verified deployed API image:
  `bukae/bukae-api-server:4e9bb419f917d21a8643db0f9a483b7bab256644`.
- Post-deploy verification passed:
  - Docker health: `healthy`
  - Actuator health: `UP`
  - `OOMKilled=false`
  - Docker memory limit: about `1100MiB`
  - Docker memory swap limit: about `1536MiB`
  - monitoring smoke passed after `smoke-check.sh` temp-file handling was corrected.
- Latest host/container snapshot:
  - host memory available: about `633MiB`
  - swap used: about `182MiB`
  - API container memory: about `450.8MiB / 1.074GiB`
- The workflow still uses serial replacement and the existing `bukae-api-server` container name.
- Blue/green remains intentionally out of scope until host memory headroom is proven safe.
- Production observation over 24~48h remains pending before any blue/green decision.

다만 현재 API EC2의 메모리 여유가 작기 때문에 목표를 바로 "완전 무중단 배포"로
잡지 않는다. 우선순위는 다음 순서다.

1. 배포 중 OOM으로 API/모니터링/도커 데몬이 같이 흔들리는 상황 방지
2. 배포 실패 시 이전 이미지로 안정적으로 롤백
3. 배포 중단 시간을 줄이되, 메모리 여유가 확인되기 전에는 두 개의 Spring JVM을
   동시에 오래 띄우지 않음
4. 메모리 여유가 충분해지거나 인스턴스 증설이 끝난 뒤 blue/green 전환

## 2. Research Basis

### Docker memory limits

Docker 공식 문서는 컨테이너에 기본 resource constraint가 없으면 호스트 커널
스케줄러가 허용하는 만큼 자원을 사용할 수 있다고 설명한다.

Reference:

- https://docs.docker.com/engine/containers/resource_constraints/

Docker 공식 문서 기준으로 운영상 중요한 지점은 다음이다.

- 메모리 제한이 없으면 한 컨테이너가 호스트 메모리를 많이 써서 OOM 상황을 만들 수 있다.
- Linux OOM 상황에서는 Docker 컨테이너뿐 아니라 중요한 호스트 프로세스도 kill 대상이 될 수 있다.
- `--memory`는 hard limit이다.
- `--memory-reservation`은 low memory/contention 상황에서 동작하는 soft limit이다.
- `--oom-kill-disable`은 memory limit 없이 쓰면 위험하다. 우리 서비스에서는 사용하지 않는다.
- `--memory-swap`은 `--memory`와 같이 해석해야 하며, swap에 의존하면 성능이 급격히 나빠질 수 있다.

### JVM container memory

Oracle Java 21 문서 기준으로 `-XX:MaxRAMPercentage`는 JVM heap sizing에 쓰는 최대
메모리 비율이다.

Reference:

- https://docs.oracle.com/en/java/javase/21/docs/specs/man/java.html

중요한 점은 `MaxRAMPercentage`가 전체 Java 프로세스 메모리 limit이 아니라는 것이다.
JVM 프로세스 메모리는 크게 다음으로 나뉜다.

- heap
- metaspace
- code cache
- thread stack
- direct buffer
- native memory
- JVM/runtime overhead

따라서 컨테이너 limit을 1GiB로 걸고 `MaxRAMPercentage=75`를 쓰면 heap만 약 768MiB를
쓸 수 있고, heap 외 영역까지 합쳐 컨테이너 limit에 가까워질 수 있다. 현재처럼 작은
호스트에서는 heap 비율을 더 낮춰 headroom을 남겨야 한다.

### Spring Boot container memory

Spring 공식 Docker 가이드는 buildpack이 runtime memory calculator로 JVM을 컨테이너
메모리에 맞게 sizing한다고 설명한다.

Reference:

- https://spring.io/guides/gs/spring-boot-docker/

우리 Dockerfile은 buildpack을 쓰지 않고 직접 `java -jar`를 실행한다. 따라서 buildpack
memory calculator가 자동으로 JVM 옵션을 계산해주지 않는다. 직접 Docker memory limit과
JVM option을 맞춰야 한다.

### Nginx graceful reload

Nginx 문서는 configuration reload 중 client request를 drop하지 않는 graceful reload를
전제로 무중단 전환을 설명한다.

Reference:

- https://docs.nginx.com/nginx-gateway-fabric/how-to/upgrade-apps-without-downtime/

우리 환경에서도 Nginx upstream을 새 API 포트로 바꾸고 `nginx -t && systemctl reload nginx`
를 수행하면 네트워크 레벨 전환은 짧게 처리할 수 있다. 단, 이 방식은 새 Spring JVM을
기존 Spring JVM과 동시에 띄울 수 있을 만큼 메모리가 충분해야 한다.

## 3. Current Production Snapshot

Verified at 2026-05-19 KST.

### Host memory

```text
Mem total:      1.9Gi
Mem used:       1.2Gi
Mem free:       210Mi
Mem available: 532Mi
Swap total:     2.0Gi
Swap used:      192Mi
```

Interpretation:

- OS 관점에서 사용률은 약 70%대다.
- `available` 기준으로도 여유가 약 532MiB뿐이다.
- Spring Boot 신규 컨테이너를 하나 더 띄우기에는 부족하다.
- swap이 이미 일부 사용 중이므로, 배포 overlap이 발생하면 latency spike 또는 OOM 가능성이 있다.

### API container memory

```text
bukae-api-server MEM USAGE: 666.4MiB / 1.866GiB
Docker HostConfig.Memory: 0
Docker HostConfig.MemorySwap: 0
Docker health: healthy
```

Interpretation:

- 현재 API 컨테이너에는 Docker memory hard limit이 없다.
- `1.866GiB`는 컨테이너 limit이 아니라 호스트 전체에 가까운 값이다.
- 현재 Dockerfile의 `-XX:MaxRAMPercentage=75.0`는 호스트 기준으로 큰 heap upper bound를 만들 수 있다.

### Current deploy workflow

Current file:

- `.github/workflows/deploy-api.yml`

Current behavior:

1. test
2. bootJar
3. Docker image build/push
4. SSM command 실행
5. 기존 `bukae-api-server` env snapshot 저장
6. 새 env file 작성
7. `docker stop bukae-api-server`
8. `docker rm bukae-api-server`
9. 새 `bukae-api-server` 실행
10. Docker health가 `healthy`가 될 때까지 최대 40회, 3초 간격 대기
11. 실패 시 이전 이미지로 rollback
12. monitoring smoke check
13. image prune

Current classification:

- zero downtime 아님
- health-gated serial replacement
- rollback은 있음
- 새 컨테이너가 healthy 되기 전 기존 API가 이미 내려가므로 Spring startup 시간만큼 API gap 발생

### Current Nginx

Current API upstream:

```nginx
upstream spring_api {
    server 127.0.0.1:8080;
}

server_name api.bukae.co.kr;

location / {
    proxy_pass http://spring_api;
}
```

Interpretation:

- upstream이 단일 포트 `8080`에 고정되어 있다.
- blue/green을 하려면 `8080`과 `8081` 같은 dual port 전략이 필요하다.
- 현재 Dockerfile healthcheck도 `127.0.0.1:8080` 고정이라 `8081` candidate에는 그대로 쓸 수 없다.

### Monitoring coupling

Current monitoring queries and smoke checks reference:

- container name: `bukae-api-server`
- cAdvisor query examples in `ops/monitoring/smoke-check.sh`
- Grafana overview dashboard query examples in `ops/monitoring/grafana/dashboards/bukae-overview.json`

Interpretation:

- blue/green container name을 `bukae-api-blue` / `bukae-api-green`으로 바꾸면
  monitoring query, Loki label, smoke check도 같이 바꿔야 한다.
- container name을 그대로 유지하는 serial deploy는 monitoring 변경이 작다.

## 4. Core Risk Assessment

### Risk 1: Blue/green deploy can trigger OOM on the current host

현재 API 컨테이너가 약 666MiB를 사용하고, 호스트 available memory가 약 532MiB다.
새 Spring Boot 컨테이너는 startup 중 JPA, Hibernate, Security, Temporal, Actuator를
초기화한다. 시작 피크가 평시보다 높게 나올 수 있다.

Therefore:

- 현재 상태에서 기존 API + 신규 API 동시 실행은 안전하지 않다.
- blue/green은 메모리 제한과 JVM tuning을 먼저 적용하거나, 인스턴스 메모리를 늘린 뒤 해야 한다.

### Risk 2: No Docker memory limit means JVM/container can overgrow

현재 Docker memory limit이 `0`이다. 이는 제한 없음이다.

현재 Dockerfile은:

```dockerfile
"-XX:MaxRAMPercentage=75.0"
```

을 사용한다.

컨테이너 limit이 없으면 JVM은 호스트 메모리 기준으로 heap upper bound를 계산할 수 있다.
2GiB급 호스트에서 monitoring stack까지 같이 돌리는 상황에서는 너무 공격적인 설정이다.

### Risk 3: Healthcheck port is fixed

Dockerfile:

```dockerfile
HEALTHCHECK ... http://127.0.0.1:8080/actuator/health
```

Blue/green에서 green이 `SERVER_PORT=8081`로 뜨면 Dockerfile healthcheck는 실패한다.
배포 workflow에서 container별 `--health-cmd`를 override하거나 Dockerfile healthcheck를
환경변수 기반으로 바꾸는 설계가 필요하다.

### Risk 4: Monitoring can silently break if container names change

현재 Grafana/cAdvisor/Loki 쿼리가 `bukae-api-server`에 결합되어 있다. Blue/green을
위해 이름을 바꾸면 운영 화면에서 API process memory/CPU가 `No data`가 될 수 있다.

## 5. Decision

Current host 기준으로 즉시 blue/green을 적용하지 않는다.

Recommended rollout:

1. Phase 1: current serial deployment를 유지하되 memory safety guard를 추가한다.
2. Phase 2: API container memory limit과 JVM heap percentage를 보수적으로 낮춘다.
3. Phase 3: deploy workflow에 preflight check, concurrency guard, OOM diagnostics를 추가한다.
4. Phase 4: 실측으로 `available memory >= new API startup peak + safety buffer`가 확인되면
   short-overlap blue/green을 적용한다.
5. Phase 5: 장기적으로는 API EC2 메모리 증설 또는 monitoring stack 분리를 검토한다.

## 6. Target Operating Policy

### Current host policy

현재 2GiB급 host에서는 다음 정책을 따른다.

- 기본 배포 방식: serial deploy
- 목표: OOM 없는 배포 + 실패 시 rollback
- 예상 downtime: Spring startup + healthcheck 기간
- blue/green: 기본 비활성
- blue/green 허용 조건:
  - 배포 직전 `MemAvailable >= 900MiB`
  - swap used가 급증하지 않음
  - 기존 API container memory가 안정적으로 600~750MiB 이하
  - monitoring smoke가 새 container name/port를 인식함

### If true zero downtime is required

진짜 무중단을 우선순위로 올리려면 다음 중 하나가 필요하다.

Option A: API EC2 메모리 증설

- 최소 권장: 4GiB class
- 이유: 기존 API 600~800MiB + 신규 API 600~800MiB + monitoring stack + OS page cache를 동시에 버텨야 함

Option B: monitoring stack 분리

- API host에는 API/Nginx/forwarder만 남김
- Prometheus/Loki/Grafana/cAdvisor 일부를 별도 host로 이동
- 장점: API deploy overlap 여유 증가

Option C: managed runtime / load balancer 구조로 전환

- ALB + two instances
- ECS service rolling deployment
- systemd/nginx local blue-green보다 운영 안정성이 높음
- 현재 서비스 규모에서는 비용/복잡도 증가

## 7. Implementation Plan

### Phase 1: Observability and deploy preflight

Goal:

- 배포 전에 현재 서버가 새 API를 받을 수 있는지 판단한다.
- 위험하면 배포를 중단한다.

Changes:

1. `.github/workflows/deploy-api.yml`에 deploy concurrency 추가

```yaml
concurrency:
  group: deploy-api-main
  cancel-in-progress: false
```

2. SSM deploy command 초기에 memory snapshot 출력

```bash
free -h
sudo docker stats --no-stream bukae-api-server || true
sudo docker inspect --format 'Memory={{.HostConfig.Memory}} MemorySwap={{.HostConfig.MemorySwap}} OOMKilled={{.State.OOMKilled}}' bukae-api-server || true
```

3. 배포 전 minimum available memory guard 추가

Serial deploy 기준:

```bash
MIN_AVAILABLE_MB="${API_DEPLOY_MIN_AVAILABLE_MB:-350}"
AVAILABLE_MB=$(awk '/MemAvailable:/ {print int($2/1024)}' /proc/meminfo)
if [ "$AVAILABLE_MB" -lt "$MIN_AVAILABLE_MB" ]; then
  echo "Not enough available memory: available=${AVAILABLE_MB}MiB required=${MIN_AVAILABLE_MB}MiB"
  exit 1
fi
```

Blue/green 기준은 더 높게 둔다.

```bash
MIN_BLUE_GREEN_AVAILABLE_MB="${API_BLUE_GREEN_MIN_AVAILABLE_MB:-900}"
```

4. 실패 시 OOM evidence 출력

```bash
sudo docker inspect --format 'OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}} Error={{.State.Error}}' bukae-api-server || true
dmesg -T | tail -100 | grep -Ei 'oom|out of memory|killed process' || true
```

Acceptance:

- 배포 로그에서 memory snapshot이 남는다.
- available memory가 너무 낮으면 기존 API를 내리기 전에 배포가 중단된다.
- 실패 시 OOMKilled 여부가 GitHub Actions 로그에 남는다.

### Phase 2: Container memory limit and JVM tuning

Goal:

- API 컨테이너가 호스트 전체 메모리를 잠식하지 않도록 한다.
- JVM heap 외 메모리 headroom을 남긴다.

Recommended first setting:

```bash
--memory=1100m
--memory-reservation=850m
--memory-swap=1536m
```

JVM target:

```text
MaxRAMPercentage: 55~60
```

Reasoning:

- 현재 API container working set은 약 666MiB다.
- `--memory=1100m`이면 현재 사용량 대비 약 430MiB headroom이 있다.
- `MaxRAMPercentage=60`이면 heap upper bound는 약 660MiB다.
- 나머지 약 440MiB는 metaspace, thread stack, direct buffer, native memory에 남긴다.

Implementation options:

Option A: Dockerfile hard-coded value를 낮춘다.

```dockerfile
-XX:MaxRAMPercentage=60.0
```

Pros:

- 단순함
- secret/env 추가가 적음

Cons:

- 운영 중 빠른 조정이 어렵다.

Option B: entrypoint를 env-driven으로 바꾼다.

Example:

```dockerfile
ENV JAVA_MAX_RAM_PERCENTAGE=60.0
ENTRYPOINT ["/usr/bin/dumb-init", "--", "sh", "-c", "exec java -XX:MaxRAMPercentage=${JAVA_MAX_RAM_PERCENTAGE} -XX:+UseContainerSupport -Djava.security.egd=file:/dev/./urandom -jar app.jar"]
```

Pros:

- GitHub secret/env로 조정 가능
- 메모리 관찰 후 55/60/65로 조정하기 쉽다.

Cons:

- shell entrypoint로 바뀌므로 quoting과 signal handling을 확인해야 한다.
- 현재 dumb-init이 있으므로 signal handling은 유지 가능하다.

Recommended:

- Option B를 선택한다.
- 단, 첫 적용값은 `60.0`으로 둔다.

Acceptance:

- `docker inspect bukae-api-server`에서 `Memory`가 `1153433600` 근처로 나온다.
- `docker stats`에서 limit이 host total이 아니라 약 `1.074GiB` 근처로 나온다.
- `/actuator/health` 정상.
- Grafana API JVM heap percent, API JVM used, API process CPU 정상.
- 24시간 동안 OOMKilled 없음.

### Phase 3: Safer serial deployment

Goal:

- 아직 blue/green을 하지 않아도 현재보다 안전한 배포를 만든다.

Changes:

1. 기존 API를 내리기 전 새 image pull과 env file generation은 그대로 수행
2. memory preflight 통과 후에만 기존 API stop
3. 새 API run에 memory flags 추가
4. health 실패 시 이전 이미지 rollback에도 같은 memory flags 적용
5. rollback 후 health 확인 추가

Run command shape:

```bash
sudo docker run -d \
  --name bukae-api-server \
  --network host \
  --restart always \
  --memory="${API_DOCKER_MEMORY_LIMIT:-1100m}" \
  --memory-reservation="${API_DOCKER_MEMORY_RESERVATION:-850m}" \
  --memory-swap="${API_DOCKER_MEMORY_SWAP:-1536m}" \
  --log-driver json-file \
  --log-opt max-size="${API_DOCKER_LOG_MAX_SIZE:-50m}" \
  --log-opt max-file="${API_DOCKER_LOG_MAX_FILE:-5}" \
  --env-file /tmp/bukae-api.env \
  "$IMAGE"
```

Acceptance:

- 현재와 같은 container name 유지.
- monitoring query 수정 불필요.
- 배포 실패 시 rollback container도 동일한 memory 정책으로 실행.
- OOM guard가 기존 API를 내리기 전에 동작.

### Phase 4: Blue/green readiness work

Goal:

- 메모리 여유가 충분해진 뒤 short-overlap 배포를 적용할 수 있게 만든다.

Required design:

- active port: `8080` 또는 `8081`
- inactive port: active의 반대
- active upstream source: Nginx config에서 현재 port를 읽음
- inactive container name:
  - `bukae-api-blue`
  - `bukae-api-green`
- transition:
  1. inactive container cleanup
  2. inactive port로 새 image 실행
  3. port-specific healthcheck 통과
  4. Nginx upstream port 교체
  5. `nginx -t`
  6. `systemctl reload nginx`
  7. monitoring smoke
  8. old container short drain 후 stop

Healthcheck must be port-specific:

```bash
--health-cmd "wget -qO- http://127.0.0.1:${NEW_PORT}/actuator/health | grep -q '\"status\":\"UP\"' || exit 1"
```

Spring port override:

```env
SERVER_PORT=8081
SERVER_ADDRESS=127.0.0.1
```

Nginx switch:

```bash
sudo sed -i "s/server 127.0.0.1:${OLD_PORT};/server 127.0.0.1:${NEW_PORT};/" /etc/nginx/sites-available/bukae
sudo nginx -t
sudo systemctl reload nginx
```

Rollback:

- If new container health fails:
  - do not touch Nginx
  - remove new container
  - keep old active container
- If Nginx reload fails:
  - revert upstream to old port
  - reload Nginx
  - remove new container
- If smoke check fails after switch:
  - switch upstream back to old port
  - reload Nginx
  - keep old container alive until smoke passes

Monitoring updates required:

- cAdvisor queries should match:

```promql
name=~".*bukae-api-(server|blue|green).*"
```

- Loki service labeling should not depend only on exact container name.
- smoke check should accept active blue/green container names.

Blue/green enable gate:

```bash
if [ "$API_DEPLOY_STRATEGY" = "blue_green" ]; then
  AVAILABLE_MB=$(awk '/MemAvailable:/ {print int($2/1024)}' /proc/meminfo)
  if [ "$AVAILABLE_MB" -lt "${API_BLUE_GREEN_MIN_AVAILABLE_MB:-900}" ]; then
    echo "Blue/green disabled: not enough memory"
    exit 1
  fi
fi
```

Acceptance:

- `api.bukae.co.kr/actuator/health` stays reachable during switch.
- Nginx reload succeeds.
- Old container remains alive until new container is confirmed.
- Monitoring dashboards continue to show API CPU/memory/logs.
- No OOMKilled event during deploy.

### Phase 5: Infrastructure decision

If API host remains near 70% memory after Phase 2, do not force blue/green on this host.

Choose one:

1. Increase API EC2 memory to 4GiB class.
2. Move monitoring stack off API EC2.
3. Keep serial deploy and accept short downtime.

Recommended for Bukae now:

- Short term: Phase 1~3.
- Medium term: if the team wants true zero downtime, resize API EC2 before Phase 4.

## 8. Concrete Change List

### Code/config files

- `.github/workflows/deploy-api.yml`
  - add deploy concurrency
  - add memory preflight
  - add Docker memory flags
  - add OOM diagnostics
  - keep current serial replacement first

- `api-server/Dockerfile`
  - make `MaxRAMPercentage` configurable or lower it from `75.0` to `60.0`
  - keep `SPRING_OUTPUT_ANSI_ENABLED=NEVER`
  - keep `dumb-init`

### Monitoring files

- `ops/monitoring/runbooks/high-api-memory.md`
  - add Docker memory limit verification
  - add OOMKilled check
  - add deploy overlap warning

- `ops/monitoring/smoke-check.sh`
  - Phase 1~3: no required change if container name stays `bukae-api-server`
  - Phase 4: update container-name regex for blue/green

- `ops/monitoring/grafana/dashboards/bukae-overview.json`
  - Phase 4 only: update cAdvisor query regex for blue/green names

### Operational secrets/envs

Optional new GitHub secrets:

- `API_DOCKER_MEMORY_LIMIT`
  - default: `1100m`
- `API_DOCKER_MEMORY_RESERVATION`
  - default: `850m`
- `API_DOCKER_MEMORY_SWAP`
  - default: `1536m`
- `API_JAVA_MAX_RAM_PERCENTAGE`
  - default: `60.0`
- `API_DEPLOY_MIN_AVAILABLE_MB`
  - default: `350`
- `API_DEPLOY_STRATEGY`
  - default: `serial`
- `API_BLUE_GREEN_MIN_AVAILABLE_MB`
  - default: `900`

## 9. Validation Plan

### Local validation

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew test
```

### Production post-deploy validation

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "free -h"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo docker stats --no-stream bukae-api-server"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo docker inspect --format 'Memory={{.HostConfig.Memory}} MemorySwap={{.HostConfig.MemorySwap}} OOMKilled={{.State.OOMKilled}} Health={{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' bukae-api-server"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "curl -fsS http://127.0.0.1:8080/actuator/health"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "cd /home/ubuntu/monitoring && ./smoke-check.sh"
```

### OOM validation

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "sudo docker inspect --format 'OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}} Error={{.State.Error}}' bukae-api-server"
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "dmesg -T | tail -100 | grep -Ei 'oom|out of memory|killed process' || true"
```

## 10. Rollout Order

### Step 1

Implement Phase 1~3 only.

Expected outcome:

- Still serial deploy.
- Slight downtime remains.
- OOM risk is lower.
- Rollback is more predictable.

### Step 2

Observe 24~48 hours.

Metrics to watch:

- API Host Memory
- API Container Memory
- API JVM Heap
- API JVM Used
- API p95 latency
- OOMKilled
- swap used
- deploy duration

### Step 3

Decide blue/green.

If host memory remains tight:

- do not enable blue/green
- resize EC2 or split monitoring first

If memory is safe:

- implement Phase 4
- update monitoring queries
- perform one manual low-traffic deploy

## 11. Final Recommendation

For Bukae's current API host, the best immediate move is not full blue/green.

Recommended immediate implementation:

1. Add deploy concurrency.
2. Add memory preflight.
3. Add Docker memory limits.
4. Lower/configure JVM `MaxRAMPercentage`.
5. Add OOM diagnostics.
6. Keep current `bukae-api-server` container name.
7. Keep Nginx `127.0.0.1:8080` for now.

Recommended later implementation:

1. Resize API EC2 or split monitoring.
2. Add `8080`/`8081` blue/green.
3. Update Grafana/Loki/cAdvisor queries for blue/green container names.
4. Switch Nginx via graceful reload.

This order matches the current bottleneck: memory capacity, not routing mechanics.
