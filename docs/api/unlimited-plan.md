# 무제한 요금제 API

정책 버전은 `unlimited-v1`이다. `GET /api/v1/user/plan`은 공통 응답 envelope 안에 다음 정보를 반환한다.

- `planName`: `beta` 또는 `pro`
- `membershipState`: `BETA`, `PRO`, 결제 처리 확인 중인 `RECOVERY_PENDING`
- `purchaseEnabled`: 결제창 진입 가능 여부. 일반 사용자는 기존 구매 설정·구독 상태를 따르며, ADMIN은 아래 예외를 따른다.
- `currentSubscription`: 구독 ID·상품·상태·기간·해지 예약 정보, 없으면 null
- `catalog`: `policyVersion`, `beta.analysisLimit=2`, 월간 15,900원/1개월과 6개월 59,400원/6개월 상품
- `betaTrial`: `limit`, `successful`, `inFlight`, `available`
- `entitlements`: 신규 작업에 대한 `referenceAnalysis`, `proFeatures`, 관리자 특례 여부 `adminAccess`

Beta는 계정당 개인 레퍼런스 분석 성공 2회다. 접수 시 진행 슬롯을 예약하고 성공 시 누적한다. 실패는 슬롯을 반환한다. 결과 삭제는 이용 기록을 삭제하지 않는다. 공통 기획·프로젝트 생성·프롬프트·PDF 등 다른 기능은 Pro 권한이 필요하다.

유효 Pro 구독은 횟수 제한이 없다. 서비스 접수 시 `plan_operations`에 구독과 접수 시각을 기록하고 `plan_resource_grants`에 결과/프로젝트의 지속 권한을 남긴다. 구독 중 이용한 리소스는 만료 후에도 전체 기능을 사용할 수 있다. 이미 접수한 비동기 작업은 만료 후 완료할 수 있으며 실패 상태는 늦은 성공 callback으로 되살리지 않는다.

## 관리자 기능 접근

DB 사용자 상태가 `ACTIVE`이고 `user_roles`에 `ADMIN`이 있으면 `adminAccess=true`다. 구독 유무·Beta 잔여 횟수·구독 복구 상태와 무관하게 `referenceAnalysis`와 `proFeatures`가 true다. 실제 `membershipState`, `currentSubscription`, `betaTrial`은 바꾸지 않는다. 서버의 계정·리소스 소유권·입력·결과 호환성 검증은 그대로 유지한다.

관리자 작업은 `plan_operations.access_basis=ADMIN`, `subscription_id=NULL`로 기록하고 Beta 횟수나 유료 구독 이용을 소비하지 않는다. 관리자 권한만으로 지속 resource grant를 만들지 않는다. ADMIN 제거 뒤 새 작업과 artifact 사용은 일반 권한을 다시 검사하며, 이미 접수한 비동기 작업은 기록된 operation으로 완료할 수 있다.

Toss 어댑터가 구성되어 있으면 ADMIN은 공개 구매 설정이 꺼져 있거나 현재 Pro/복구 상태여도 결제창을 열 수 있다. 실제 결제 승인·정산·중복 구독 방지와 공개 구매 설정 검사는 그대로다. 결제창을 여는 것은 무료 결제나 결제 성공을 의미하지 않는다.

클라이언트는 누락된 `adminAccess`를 false로 해석한다. 배포는 추가 필드를 허용하는 프론트, [ADMIN basis 확장 SQL](../../ops/database/2026-09-22-admin-plan-access.sql), 백엔드 순서다. ADMIN 작업을 허용하기 전에 구버전 API/worker를 교체·drain해야 한다. ADMIN 행 생성 후에는 해당 enum을 모르는 구버전 바이너리로 롤백하지 않는다.

## 프롬프트 복사와 PDF

`POST /api/v1/reference-analyses/{id}/artifacts/use` 및 `POST /api/v1/reference-ideations/{commonAnalysisId}/artifacts/use`는 `Idempotency-Key`와 `{ "artifactType": "PROMPT" | "REPORT" }`를 받는다. 소유권·완료 상태·권한을 검사하고 이용 기록을 저장한 뒤 `allowed: true`를 반환한다. 클라이언트는 이 성공 이후 복사/PDF 생성을 실행한다. 새 클릭은 새 key, 같은 요청 재시도는 같은 key를 사용한다. 새 유효 구독이 있을 때 이전 결제기간의 key 재사용은 거부한다. 만료만 된 경우에는 지속 권한으로 동일 요청의 재시도를 허용한다.

응답의 `promptAvailable`/`reportAvailable`은 현재 기능 이용 가능 여부다. 기존 `promptUnlocked`/`reportUnlocked`, `/artifacts/unlock`은 제거했다. 정확한 기획 산출물 스키마는 [기획 artifact API](reference-ideation-artifact-use.md)를 참조한다.

## 환불과 결제

구독 결제·자동 갱신·해지·결제수단·결제내역 API는 유지한다. `/user/credit/*`, 일회성 결제 confirm 및 일회성 구매 환불 API는 제거했다. 결제 응답의 `grantedCredits`도 제거했다.

환불은 해당 결제 시각 이후 서비스 접수가 전혀 없고 다음 결제 시각 전인 경우에만 전액 가능하다. 프롬프트/PDF 이용도 포함한다. Pro 서비스는 정상 접수 자체를 이용으로 기록하므로 이후 실행 실패도 환불 판정의 이용에 포함된다. 단순 조회와 입력·소유권 검증 실패는 이용이 아니다. 부분 환불은 제공하지 않는다.

접수와 환불 준비는 동일 계정 advisory lock을 먼저 얻어 직렬화한다. provider 호출은 DB 트랜잭션 밖에서 수행하고, 불명확한 응답·이미 성공한 환불의 DB 반영 재시도 등 결제 안전장치는 유지한다. `RECOVERY_PENDING`은 결제 처리 상태이며 크레딧 복구가 아니다.

## 오류

| Code | HTTP | 의미 |
|---|---|---|
| PLAN001 | 402 | Beta 잔여 체험 없음 또는 모든 슬롯 진행 중 |
| PLAN002 | 403 | Pro 권한 필요 |
| PLAN003 | 409 | 결제 상태 확인/환불 처리 중 |
| PLAN004 | 409 | 작업·멱등 key 충돌 또는 실패한 작업 재사용 |

계정 탈퇴는 진행 중인 작업이 있으면 `PLAN_OPERATION_IN_PROGRESS`로 거부한다. DB 전환은 [수동 초기화 절차](../../ops/database/README.md)를 따르며 프로젝트 보관기간은 변경하지 않는다.
