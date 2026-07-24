# Open Operations Items

구현 완료나 로컬 검증 완료가 아니라, 운영 환경에서 아직 확인이 필요한 항목만 기록한다.

## 인증·권한

- Production Swagger에서 admin 세션이 `/admin/swagger`, `/swagger-ui/index.html`,
  `/v3/api-docs`를 읽을 수 있는지 확인한다.
- 인증된 non-admin 세션이 동일 surface에서 `403`을 받는지 확인한다.
- benchmark scene transcript endpoint가 실제 완료 project에서 인증·project-owner scope를
  지키며 payload를 반환하는지 확인한다.

## Production rollout

- API memory-safe deployment의 24~48시간 관찰값을 확인한다: host/container memory, JVM,
  p95 latency, swap, OOMKilled, deploy duration.
- 관찰 결과가 충분한 headroom을 증명하기 전에는 blue/green을 활성화하지 않는다.
- source-auth 변경을 GPU worker와 monitoring host에 반영한 뒤 Instagram/TikTok health metric,
  Grafana panel, 실제 source failure 분류를 확인한다.
- 새 benchmark scene transcript를 실제 production에서 생성하고 DB/API/frontend surface를
  연결해 확인한다.

## Runtime·projection

- 적어도 한 active user flow에서 planning stale callback, persistence contract failure,
  benchmark invalid URL 분류가 의도한 projection/log로 남는지 관찰한다.
- benchmark/planning/generation의 장기 실행 상태에 stage, progress, heartbeat, elapsed time을
  노출할 runtime contract를 정하고 frontend와 함께 검증한다.
- stale callback 및 DB/workflow projection mismatch 후보를 탐지할 dashboard 또는 scheduled
  check를 추가한다.
- API-level invalid URL rejection을 내부 failure event로 영속화할지, 현재 Loki 관찰을 유지할지
  결정한다.

## 검증 체계

- 제품 frontend와 backend contract의 E2E 자동화 범위를 보강한다.
- DTO·문서 drift를 자동 검출하는 검증을 확장하고, runtime 문서와 API 변경 이력을 지속적으로
  동기화한다.
