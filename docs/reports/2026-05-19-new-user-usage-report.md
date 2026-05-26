# 2026-05-19 신규 가입자 서비스 이용 분석
작성 기준: 2026-05-20 KST. 원천은 운영 DB의 `users`, `projects`, `project_views`, `benchmark_submissions`, `benchmark_analyses`, `generation_requests`, `project_events`, `product_events`임. Loki/Grafana는 장애 원인 확인용 보조 근거로 사용함.

## 전체 요약
- 신규 가입자: **18명**
- 프로젝트 생성: **10명 / 20개 프로젝트**
- 프로젝트 미생성: **8명**
- 프로젝트 상태 분포: `FAILED` 10, `INTAKE_READY` 5, `BRIEF_APPROVED` 2, `PLANNING_IN_PROGRESS` 2, `COMPLETED` 1
- 실패 카테고리 분포: `benchmark_source_auth_required` 10, `benchmark_source_too_long` 6, `timeout` 2, `planning_pt1_failed` 1

## 운영상 주요 관찰
- 실패의 가장 큰 비중은 Instagram/TikTok 원본 수집 세션 문제임. `benchmark_source_auth_required`가 반복되어 사용자는 benchmark 단계에서 즉시 이탈함.
- YouTube Shorts라도 실제 길이가 90초를 넘으면 `benchmark_source_too_long`으로 차단됨. 이 실패는 사용자 입력 문제에 가깝지만 프론트 안내를 더 선명하게 할 필요가 있음.
- YouTube 채널 URL처럼 영상 단건이 아닌 URL은 yt-dlp duration 검증 단계에서 timeout으로 실패함. URL 타입 검증을 API 입력 단계에서 더 앞당기는 것이 좋음.
- 분석 성공 후 intake 또는 planning으로 진입한 사용자가 존재함. `planning_pt1_failed`는 LLM 응답 길이/스키마 검증 실패 계열로, 이미 수정했던 readiness 길이 제한과 직접 연결되는 장애임.

## Loki/Grafana 검증 메모
- Grafana는 Loki/Prometheus 시각화 레이어이고, 원천 로그는 API EC2의 Loki에 적재되어 있음.
- API 로그는 JSON으로 적재되어 `userEmail`, `userId`, `projectId`, `traceId`, `failureCategory` 필드 검색이 가능함.
- bukae-ai worker 로그는 현재 text-first 포맷이므로 `project_id`, `workflow_id`, `run_id` 문자열 검색이 안전함.
- 2026-05-19 KST 범위 Loki 확인 결과: worker 실패/오류 계열 로그 307건, `benchmark_source_auth_required` 관련 21건, `benchmark_source_too_long` 관련 12건, `planning_pt1_failed`/PT1 관련 12건, timeout 관련 5건이 확인됨.
- DB의 project/event 상태와 Loki 실패 키워드가 같은 장애 축을 가리킴. 사용자별 최종 상태는 DB projection을 기준으로 정리함.

## 사용자별 상세
### 1. bs802980298029@gmail.com / 선가이드-숏폼 가이드
- user_id: `6616f18f-a1b3-4f57-aa86-48af7cdf0d99`
- 가입: 2026-05-19 15:00:51
- 프로젝트 수: 1
- product event: `benchmark:analysis_complete` 1, `benchmark:source_submit` 1, `category:select` 1, `intake:form_submit` 1, `planning:fail` 1, `project:created` 1
- `04b9b4d8-fc75-438f-a533-7f1e6ca99b6e`
	- URL: https://www.youtube.com/shorts/LeLKFyuvp04
	- 상태: `FAILED` / `PLANNING` / category `PRODUCT_PROMOTION`
	- 진행: benchmark 제출, benchmark 완료, intake 제출
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 15:01:12
	- 분석 결과: hook `성냥을 활용한 스타벅스 머그컵 제작 과정을 1초 만에 보여주며 시각적 호기심을 극대화함`, pace `fast`
	- 추정 타깃: DIY 제작에 관심이 많은 2030 세대 및 숏폼 ASMR 콘텐츠 소비층
	- 실패: `planning_pt1_failed` (retryable) - PT1 질문 생성 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.
### 2. a01052271984@gmail.com / 미스터Ju
- user_id: `a5faa945-b641-4855-aa32-544f975a1a63`
- 가입: 2026-05-19 15:41:24
- 프로젝트 수: 6
- product event: `benchmark:analysis_complete` 1, `benchmark:analysis_fail` 5, `benchmark:source_submit` 6, `brief:approve` 1, `category:select` 1, `intake:form_submit` 1, `planning:options_ready` 2, `project:created` 6
- `7d3aa61c-df01-4a16-90d1-3bb82391ccd0`
	- URL: https://www.instagram.com/p/DYapKpfT_CU/?hl=ko
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `INSTAGRAM` `FAILED` / submitted_at 2026-05-19 15:46:28
	- 실패: `benchmark_source_auth_required` (non-retryable) - Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다.
- `68df4add-bed6-49f2-a501-7f6016163201`
	- URL: https://www.instagram.com/p/DYapKpfT_CU/?hl=ko
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `INSTAGRAM` `FAILED` / submitted_at 2026-05-19 15:46:34
	- 실패: `benchmark_source_auth_required` (non-retryable) - Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다.
- `005f4512-d382-403e-89bf-e46dca63de58`
	- URL: https://www.instagram.com/p/DYO516_TWlT/?hl=ko
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `INSTAGRAM` `FAILED` / submitted_at 2026-05-19 15:47:14
	- 실패: `benchmark_source_auth_required` (non-retryable) - Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다.
- `b3a09e42-6628-488a-989d-1b5f0de7fbe1`
	- URL: https://www.instagram.com/p/DXAsf2ek-kb/?hl=ko
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `INSTAGRAM` `FAILED` / submitted_at 2026-05-19 15:49:01
	- 실패: `benchmark_source_auth_required` (non-retryable) - Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다.
- `d7ab0a5d-bbda-4c1b-8eab-d8ba65ec4720`
	- URL: https://www.instagram.com/p/DYUET7vzDXs/?hl=ko
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `INSTAGRAM` `FAILED` / submitted_at 2026-05-19 15:50:05
	- 실패: `benchmark_source_auth_required` (non-retryable) - Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다.
- `6b0b56cd-c074-4ff1-81a0-01a5541e2d3c`
	- URL: https://www.instagram.com/p/DYUET7vzDXs/?hl=ko
	- 상태: `BRIEF_APPROVED` / `GENERATION` / category `PRODUCT_PROMOTION`
	- 진행: benchmark 제출, benchmark 완료, intake 제출
	- 벤치마크: `INSTAGRAM` `COMPLETED` / submitted_at 2026-05-19 15:51:28
	- 분석 결과: hook `제품의 핵심 기능인 '극강의 휴대성'을 시각적 반전으로 즉각 제시하여 시청자의 호기심을 유발합니다.`, pace `fast`
	- 추정 타깃: 육아 중인 부모, 여행을 자주 다니는 가족, 공간 효율성을 중시하는 소비자
### 3. yoakim1996@gmail.com / 박수환
- user_id: `ecb3f603-a0b1-46c8-ac93-fa8950d33948`
- 가입: 2026-05-19 16:09:04
- 프로젝트 수: 1
- product event: `benchmark:analysis_fail` 1, `benchmark:source_submit` 1, `project:created` 1
- `64b0472a-6c97-4c01-9b9d-fbbf75cf4391`
	- URL: https://www.youtube.com/watch?v=A5AmE_b68cg
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `YOUTUBE` `FAILED` / submitted_at 2026-05-19 16:35:40
	- 실패: `benchmark_source_too_long` (non-retryable) - 영상이 너무 깁니다. 1분 30초 이하 영상만 분석할 수 있습니다.
### 4. eeruda0101@gmail.com / 이루다
- user_id: `f4eb495e-54fd-490b-9dfa-b69807165f20`
- 가입: 2026-05-19 16:10:09
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 5. noeul9993@gmail.com / 어쏭
- user_id: `6af8fdc4-27f8-4260-9a89-a0552b1630c0`
- 가입: 2026-05-19 16:13:41
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 6. shockpower@gmail.com / 새콤달콤한이야기
- user_id: `cdcca898-038e-4788-86cf-756a851352e8`
- 가입: 2026-05-19 16:14:13
- 프로젝트 수: 3
- product event: `benchmark:analysis_complete` 2, `benchmark:analysis_fail` 1, `benchmark:source_submit` 3, `brief:approve` 1, `category:select` 1, `intake:form_submit` 1, `planning:options_ready` 2, `project:created` 3
- `fd7ac156-3853-46b0-9638-f6ae2fb0f45c`
	- URL: https://www.youtube.com/@gugugaga-0oo0
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `YOUTUBE` `FAILED` / submitted_at 2026-05-19 16:15:45
	- 실패: `timeout` (retryable) - 요청 처리 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.
- `5950b858-02e5-4265-bb24-45209d8b476b`
	- URL: https://www.youtube.com/shorts/i4z_Jk5qfhg
	- 상태: `INTAKE_READY` / `INTAKE_FORM`
	- 진행: benchmark 제출, benchmark 완료
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:17:21
	- 분석 결과: hook `귀여운 캐릭터가 자동차를 타고 등장하며 시선을 끄는 시각적 훅`, pace `fast`
	- 추정 타깃: 귀여운 캐릭터와 숏폼 밈을 즐기는 10-20대 여성 및 애니메이션 팬층
- `4ee9b228-e598-4c6d-b318-197df9ec4fad`
	- URL: https://www.youtube.com/shorts/EUU-pQU95WE
	- 상태: `BRIEF_APPROVED` / `GENERATION` / category `CHALLENGE_MEME`
	- 진행: benchmark 제출, benchmark 완료, intake 제출
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:21:40
	- 분석 결과: hook `침대에서 스마트폰을 보던 캐릭터가 깜짝 놀라며 이불을 덮고 자는 척하는 상황을 통해 시청자의 호기심을 유발합니다.`, pace `slow`
	- 추정 타깃: 귀여운 3D 애니메이션과 짧은 힐링/코믹 콘텐츠를 선호하는 10-20대
### 7. sjleedltjdwo@gmail.com / 이성재
- user_id: `bdeadc86-3a4b-4f5e-832f-8566e7f1b585`
- 가입: 2026-05-19 16:19:55
- 프로젝트 수: 1
- product event: `benchmark:analysis_complete` 1, `benchmark:source_submit` 1, `category:select` 1, `intake:form_submit` 1, `planning:options_ready` 1, `project:created` 1
- `8067164a-7d38-4c51-9209-6d9a456174da`
	- URL: https://www.youtube.com/shorts/D17VgwHLcbY
	- 상태: `PLANNING_IN_PROGRESS` / `PLANNING` / category `INFORMATION`
	- 진행: benchmark 제출, benchmark 완료, intake 제출
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:20:52
	- 분석 결과: hook `10위에서 1위까지의 추월 과정을 1초 단위의 빠른 컷 편집과 함께 결과 선공개형으로 제시하여 시청자의 호기심을 즉각적으로 자극합니다.`, pace `fast`
	- 추정 타깃: 자동차 레이싱 팬, F1 및 내구레이스 관심층, 빠른 템포의 스포츠 하이라이트를 선호하는 시청자
### 8. sjbroadcast11@gmail.com / 서울영상제작과
- user_id: `cd102bfa-9274-4c73-9e8d-44ee77b291e0`
- 가입: 2026-05-19 16:30:30
- 프로젝트 수: 1
- product event: `benchmark:analysis_complete` 1, `benchmark:source_submit` 1, `project:created` 1
- `bd4aab52-00f4-48de-84db-1e3121eb1bb4`
	- URL: https://www.youtube.com/shorts/2PSDmXXyW6w
	- 상태: `INTAKE_READY` / `INTAKE_FORM`
	- 진행: benchmark 제출, benchmark 완료
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:32:06
	- 분석 결과: hook `부부의 일상 갈등을 극단적이고 코믹하게 재현하여 시청자의 즉각적인 공감을 유도합니다.`, pace `fast`
	- 추정 타깃: 결혼 생활 중인 2040 부부 및 예비 부부
### 9. akdls3443@gmail.com / SEONGSIK NAM
- user_id: `77050b5d-02c5-4972-b223-6588bfb346ab`
- 가입: 2026-05-19 16:34:51
- 프로젝트 수: 1
- product event: `benchmark:analysis_complete` 1, `benchmark:source_submit` 1, `project:created` 1
- `eb5466c1-6fab-4893-928b-d53fd909dba2`
	- URL: https://www.youtube.com/shorts/yo3-vyn_Hxg
	- 상태: `INTAKE_READY` / `INTAKE_FORM`
	- 진행: benchmark 제출, benchmark 완료
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:38:28
	- 분석 결과: hook `소리가 자극적인 중국 간식 영상을 보여주며 시청자의 청각적 호기심을 자극하고, 이를 직접 구매해 검증하는 과정을 보여주며 시청 지속을 유도합니다.`, pace `fast`
	- 추정 타깃: 새로운 음식이나 자극적인 먹방에 관심이 많은 1030 세대
### 10. straynurbs@gmail.com / GEUN HYUK YOO
- user_id: `d63c00ff-2299-463a-9ecf-1fa34a3ac322`
- 가입: 2026-05-19 16:42:53
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 11. unz1020@gmail.com / 박운상
- user_id: `600e3532-2dea-43ea-9d72-2f56b1e9e410`
- 가입: 2026-05-19 16:51:41
- 프로젝트 수: 2
- product event: `benchmark:analysis_complete` 2, `benchmark:source_submit` 2, `brief:approve` 1, `category:select` 2, `generation:complete` 1, `generation:start` 1, `intake:form_submit` 2, `planning:options_ready` 3, `project:created` 2
- `40820715-6ef1-43e0-a804-e4b014d4bffd`
	- URL: https://www.youtube.com/shorts/5goNeCPwuKg
	- 상태: `COMPLETED` / `RESULT` / category `INFORMATION`
	- 진행: benchmark 제출, benchmark 완료, intake 제출, generation COMPLETED
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 16:52:18
	- 분석 결과: hook `연예인 이슈를 '개빡친 진짜 이유'라는 자극적인 문구로 시작하여 시청자의 호기심을 즉각적으로 유발합니다.`, pace `fast`
	- 추정 타깃: 연예계 이슈에 관심이 많고, 긴 뉴스보다 짧고 자극적인 요약을 선호하는 2030 세대
	- 생성 요청: `ce2ef0e8-cae1-4450-8a14-c235244d50cc` `COMPLETED` / mode `single` / variants `1`
- `b03e382f-8d69-453c-9981-867cbc24ef08`
	- URL: https://www.youtube.com/shorts/MIqcWm39CAc
	- 상태: `PLANNING_IN_PROGRESS` / `PLANNING` / category `PRODUCT_PROMOTION`
	- 진행: benchmark 제출, benchmark 완료, intake 제출
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 17:57:22
	- 분석 결과: hook `브랜드 인지도를 '먹잘알'이라는 커뮤니티 용어와 결합하여 시청자의 소속감과 지적 호기심을 자극하는 방식입니다.`, pace `fast`
	- 추정 타깃: 간편식과 가성비 제품을 선호하며, 새로운 브랜드 정보를 빠르게 습득하고 싶은 2030 세대
### 12. hiji.jung@gmail.com / 정크레히지
- user_id: `4c3a7074-04a0-42d0-abb6-7c8d869781f7`
- 가입: 2026-05-19 16:53:19
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 13. 9394jy@gmail.com / latte
- user_id: `bd637a94-ca03-45dc-a2fb-51bd60fb4922`
- 가입: 2026-05-19 17:12:29
- 프로젝트 수: 2
- product event: `benchmark:analysis_complete` 1, `benchmark:analysis_fail` 1, `benchmark:source_submit` 2, `project:created` 2
- `c38560b6-41c3-4009-8075-aa00f6b10196`
	- URL: https://www.youtube.com/shorts/z6cR5GevKU4
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `YOUTUBE` `FAILED` / submitted_at 2026-05-19 17:13:17
	- 실패: `benchmark_source_too_long` (non-retryable) - 영상이 너무 깁니다. 1분 30초 이하 영상만 분석할 수 있습니다.
- `31ed38f2-8a59-4742-b07a-7b4bdc2fe7e7`
	- URL: https://www.youtube.com/shorts/BOw6A0EGKY8
	- 상태: `INTAKE_READY` / `INTAKE_FORM`
	- 진행: benchmark 제출, benchmark 완료
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 17:13:47
	- 분석 결과: hook `회사 내 연봉과 승진이라는 민감한 주제를 '가장 투명한 것'이라는 역설적인 문구로 시작하여 시청자의 즉각적인 호기심을 유발합니다.`, pace `slow`
	- 추정 타깃: 직장인, 커리어 성장을 고민하는 사회초년생, 조직 문화에 관심이 많은 관리자급
### 14. qkrtkdqls13@sasohan.kr / 박상빈
- user_id: `61344aad-1864-4fd9-9f4a-5bdcde120070`
- 가입: 2026-05-19 17:13:17
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 15. bujinch00@gmail.com / 인디라주니어!!
- user_id: `a485f07c-756f-47ed-bcb7-cde828e5f807`
- 가입: 2026-05-19 17:35:41
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 16. seok@faddit.co.kr / 김종석
- user_id: `46a19617-2afc-48d4-86d9-ee92a29f13b3`
- 가입: 2026-05-19 17:47:59
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음
### 17. wjdals1654@gmail.com / 정민
- user_id: `ea0aa565-b02a-4570-8c4b-60c668055dc0`
- 가입: 2026-05-19 19:18:44
- 프로젝트 수: 2
- product event: `benchmark:analysis_complete` 1, `benchmark:analysis_fail` 1, `benchmark:source_submit` 2, `project:created` 2
- `ad706085-ef95-41ea-a5c4-d95a12e450c2`
	- URL: https://www.youtube.com/shorts/WtZG_CFNK1A
	- 상태: `FAILED` / `BENCHMARK_ANALYSIS`
	- 진행: benchmark 제출
	- 벤치마크: `YOUTUBE` `FAILED` / submitted_at 2026-05-19 19:19:33
	- 실패: `benchmark_source_too_long` (non-retryable) - 영상이 너무 깁니다. 1분 30초 이하 영상만 분석할 수 있습니다.
- `a5f41a8d-140c-4a40-8076-706e12e8b549`
	- URL: https://www.youtube.com/shorts/NXTk5VV_hp8
	- 상태: `INTAKE_READY` / `INTAKE_FORM`
	- 진행: benchmark 제출, benchmark 완료
	- 벤치마크: `YOUTUBE` `COMPLETED` / submitted_at 2026-05-19 19:22:35
	- 분석 결과: hook `게임 내 특정 챔피언(카서스)의 플레이를 보여주며, 최근 유행하는 '노래 부르는 숏폼' 트렌드를 언급하여 시청자의 호기심을 자극합니다.`, pace `fast`
	- 추정 타깃: 리그 오브 레전드 유저, 게임 하이라이트 시청자, 숏폼 트렌드에 민감한 1020 세대
### 18. josiah.yeom@gmail.com / 염재현
- user_id: `80727b52-97f9-40a2-81f1-e2924b5bf875`
- 가입: 2026-05-19 20:07:03
- 프로젝트 수: 0
- product event: 없음
- 이용 내역: 가입 후 프로젝트 생성 기록 없음

## 후속 조치 제안
1. Instagram/TikTok 수집 세션 갱신/검증 상태를 운영 대시보드에 별도 카드로 분리함.
2. benchmark URL 제출 전 단계에서 채널 URL, 프로필 URL, 너무 긴 영상 가능성을 빠르게 차단함.
3. 실패 검색 화면에서 email, user_id, project_id, failure_category, workflow_id를 한 번에 검색할 수 있게 유지함.
4. `planning_pt1_failed`는 LLM schema validation 실패 원문과 prompt 이름을 운영 로그에서 바로 추적하도록 Loki 링크를 연결함.

