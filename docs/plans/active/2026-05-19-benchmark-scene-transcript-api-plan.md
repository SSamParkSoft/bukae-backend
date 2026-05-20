# Benchmark Scene Transcript API Plan

Date: 2026-05-19

Status: Implemented and deployed; authenticated production payload verification pending

Current state note, 2026-05-20:

- Backend and AI implementation are deployed.
- Direct `bukae-ai` benchmark smoke for `https://www.youtube.com/shorts/ayRk_P7BMnM` produced
  `analysisRawPayload.benchmark_scene_transcripts.scenes`.
- Production route protection was verified with unauthenticated `401`.
- Keep this plan active until the authenticated production API endpoint is verified with a real
  completed project:
  `GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts`.
- Frontend consumption remains a separate follow-up and is not part of this implementation pass.

Owner repos:

- `bukae-backend`
- `bukae-ai`

Frontend repo impact:

- `bukae_client` will need a later schema/mapper/UI update, but this plan does
  not modify frontend code directly.

## 1. Goal

벤치마크 영상 분석 결과에서 장면별 분석 정보만 주는 것이 아니라, 각 장면에서
실제 벤치마크 영상이 어떤 말을 하거나 어떤 자막/텍스트를 보여줬는지 별도 API로
전달한다.

팀 피드백의 핵심은 다음이다.

- 프론트는 분석 카드뿐 아니라 "이 장면의 레퍼런스 대본"을 별도 영역에서 보여줘야 한다.
- 대본은 생성 결과 대본이 아니라, 벤치마크 영상 자체에서 관찰된 말/자막/화면 문구다.
- 기존 `/benchmark-analysis` 응답은 이미 분석 화면의 핵심 surface라서 더 무겁게 만들지 않는다.
- 새 API는 벤치마크 분석이 완료된 뒤 필요한 화면에서 별도로 호출할 수 있어야 한다.

## 2. Current State

### 2.1 Backend read path

Current public benchmark read endpoint:

```http
GET /api/v1/projects/{projectId}/benchmark-analysis
```

Current controller:

- `api-server/src/main/java/com/java/bukae/project/controller/ProjectBenchmarkController.java`

Current service:

- `api-server/src/main/java/com/java/bukae/project/service/ProjectBenchmarkService.java`

Current response DTO:

- `api-server/src/main/java/com/java/bukae/project/dto/response/BenchmarkAnalysisResponse.java`

Current persistence entity:

- `api-server/src/main/java/com/java/bukae/project/entity/BenchmarkAnalysis.java`

Important current storage fields:

- `benchmark_analyses.benchmark_profile`
- `benchmark_analyses.benchmark_dna`
- `benchmark_analyses.risk_report`
- `benchmark_analyses.analysis_raw_payload`

Current frontend-facing response exposes:

- top-level summaries
- `normalized_analysis_tabs`
- reduced public `analysisRawPayload`
- progress/status fields

Current `BenchmarkAnalysisResponse.publicAnalysisRawPayload()` intentionally
keeps public raw payload small:

- `source_url`
- `normalized_source_url`
- `platform_type`
- `scene_pacing_metrics`

Therefore, scene transcript should not be added to public `analysisRawPayload`
as a loose raw object.

### 2.2 Backend write path

AI worker completion callback reaches:

- `ProjectRuntimeInternalService.completeBenchmarkAnalysis(...)`

The internal request DTO is:

- `BenchmarkAnalysisCompleteRequest`

It already accepts:

```java
Map<String, Object> analysisRawPayload
```

`completeBenchmarkAnalysis` stores this map into:

```java
BenchmarkAnalysis.analysisRawPayload
```

This means the first version can store scene transcripts inside
`analysisRawPayload` without a schema migration.

### 2.3 AI benchmark path

Current AI benchmark runtime:

- `bukae-ai/src/platform/benchmark/benchmark_runtime.py`
- `bukae-ai/src/platform/benchmark/engines/gemini_direct_engine.py`
- `bukae-ai/src/platform/benchmark/prompts/gemini_direct_analysis_prompt.py`
- `bukae-ai/src/platform/benchmark/normalizers/gemini_frontend_analysis.py`

Current Gemini schema already has:

```json
normalized_analysis_tabs.structure.scenes[].narration_excerpt
```

Current normalizer maps scene narration excerpts into:

```json
analysisRawPayload.skeleton_data.audio_metrics.transcript_preview
analysisRawPayload.skeleton_data.audio_metrics.transcript_segments[]
analysisRawPayload.benchmark_breakdown.scenes[]
```

Problem:

- `narration_excerpt` is only a short excerpt.
- It is not enough to represent the full scene-level benchmark script.
- It does not separate spoken narration/dialogue from on-screen subtitles/text.
- It is not a stable public API contract.

## 3. Decision

Implement a new backend read API backed by a stable transcript field on the
existing canonical scene surface:

```text
normalized_analysis_tabs.structure.scenes[].scene_transcript
```

The backend may also keep a derived aggregate copy inside `analysisRawPayload` for
internal compatibility, but the canonical contract should be the normalized scene
surface because the frontend already treats
`normalized_analysis_tabs.structure.scenes[]` as the primary scene-detail source.

Chosen endpoint:

```http
GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts
```

Why this endpoint:

- It follows the existing singular `/benchmark-analysis` route.
- It returns the latest benchmark analysis for the project, matching current UI polling behavior.
- It keeps the large transcript payload out of the main analysis response.
- It lets frontend load this data lazily only when the transcript panel is opened.

Chosen canonical storage for v1:

```json
analysisRawPayload.normalized_analysis_tabs.structure.scenes[].scene_transcript
```

Why JSONB inside existing analysis row for v1:

- The data is produced atomically with the benchmark analysis.
- It is read as part of the same completed analysis result.
- It does not need independent lifecycle, search, edits, or partial updates yet.
- Existing cache clone path already copies `analysisRawPayload`, so cached analyses will carry transcripts automatically after the new analysis version.
- The frontend already parses `normalized_analysis_tabs.structure.scenes[]`; adding a typed
  nested scene transcript keeps the scene contract coherent.

Optional derived internal surface:

```json
analysisRawPayload.benchmark_scene_transcripts
```

This is useful for backend mapping convenience, tests, and future non-frontend
consumers, but it must not be the only place the transcript exists.

Do not create a new table in v1.

A dedicated table can be introduced later if we need:

- transcript search
- per-scene edits
- moderation/review status
- partial reprocessing
- separate retention policy
- analytics over transcript terms

## 4. API Contract

### 4.1 Endpoint

```http
GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts
Authorization: Bearer <access-token>
Cookie: refresh_token=<refresh-token>
```

Authentication and authorization:

- Same as existing project APIs.
- User must own the project.
- Admin override is not part of this feature.

### 4.2 Success response when transcript is available

```json
{
  "projectId": "uuid",
  "benchmarkSubmissionId": "uuid",
  "benchmarkAnalysisId": "uuid",
  "analysisStatus": "COMPLETED",
  "analysisVersion": "temporal.benchmark.v3",
  "sourceUrl": "https://...",
  "normalizedSourceUrl": "https://...",
  "platformType": "YOUTUBE",
  "language": "ko",
  "available": true,
  "unavailableReason": null,
  "sceneCount": 4,
  "totalDurationSec": 29.8,
  "scenes": [
    {
      "sceneNumber": 1,
      "sceneRole": "hook",
      "timeRange": "0.0-4.2s",
      "startTimeSec": 0.0,
      "endTimeSec": 4.2,
      "durationSec": 4.2,
      "visualSummary": "첫 컷에서 제품 사용 전 불편한 상황을 클로즈업으로 보여준다.",
      "spokenTranscript": "이거 매번 꺼내기 귀찮았죠?",
      "onScreenText": ["매번 꺼내기 귀찮은 청소기"],
      "displayScript": "이거 매번 꺼내기 귀찮았죠? / 매번 꺼내기 귀찮은 청소기",
      "transcriptAvailability": "PRESENT",
      "confidence": "OBSERVED",
      "notes": "음성 문장과 화면 자막이 같은 문제 제기 역할을 한다."
    }
  ]
}
```

### 4.3 Success response when benchmark is pending

Return `200` instead of failing the screen, matching the existing polling style.

```json
{
  "projectId": "uuid",
  "benchmarkSubmissionId": "uuid",
  "benchmarkAnalysisId": null,
  "analysisStatus": "PROCESSING",
  "analysisVersion": null,
  "sourceUrl": "https://...",
  "normalizedSourceUrl": "https://...",
  "platformType": "YOUTUBE",
  "language": null,
  "available": false,
  "unavailableReason": "BENCHMARK_ANALYSIS_NOT_COMPLETED",
  "sceneCount": 0,
  "totalDurationSec": null,
  "scenes": []
}
```

### 4.4 Success response for old analyses without transcript payload

Do not fail old completed analyses. Return a typed empty state.

```json
{
  "analysisStatus": "COMPLETED",
  "available": false,
  "unavailableReason": "SCENE_TRANSCRIPTS_NOT_COLLECTED_FOR_ANALYSIS_VERSION",
  "scenes": []
}
```

Rationale:

- Existing projects remain readable.
- Frontend can hide the transcript panel or show "이 분석 버전에는 장면별 대본이 없습니다."
- No production data backfill is required before release.

### 4.5 Error response

Use existing error handling.

- `404`: project has no benchmark submission.
- `403`: user does not own the project.
- `401`: unauthenticated.
- `500`: malformed stored payload that cannot be safely mapped due to a backend bug.

## 5. DTO Design

Add:

```text
api-server/src/main/java/com/java/bukae/project/dto/response/BenchmarkSceneTranscriptsResponse.java
api-server/src/main/java/com/java/bukae/project/dto/response/BenchmarkSceneTranscriptItemResponse.java
```

Recommended Java record fields:

```java
public record BenchmarkSceneTranscriptsResponse(
    UUID projectId,
    UUID benchmarkSubmissionId,
    UUID benchmarkAnalysisId,
    String submissionStatus,
    String analysisStatus,
    String analysisVersion,
    String sourceUrl,
    String normalizedSourceUrl,
    String platformType,
    String language,
    boolean available,
    String unavailableReason,
    Integer sceneCount,
    Double totalDurationSec,
    List<BenchmarkSceneTranscriptItemResponse> scenes
) {}
```

```java
public record BenchmarkSceneTranscriptItemResponse(
    int sceneNumber,
    String sceneRole,
    String timeRange,
    Double startTimeSec,
    Double endTimeSec,
    Double durationSec,
    String visualSummary,
    String spokenTranscript,
    List<String> onScreenText,
    String displayScript,
    String transcriptAvailability,
    String confidence,
    String notes
) {}
```

Field semantics:

- `spokenTranscript`: observed narration/dialogue/voiceover in that scene.
- `onScreenText`: observed subtitles, captions, or meaningful text overlays.
- `displayScript`: frontend-ready combined display string.
- `transcriptAvailability`:
  - `PRESENT`: observed spoken or on-screen text exists.
  - `NO_SPEECH_OR_TEXT`: the scene appears intentionally silent/textless.
  - `UNCLEAR`: Gemini could not confidently read/understand it.
- `confidence`:
  - `OBSERVED`: directly observed in the video.
  - `PARTIAL`: partial phrase or unclear segment.
  - `UNAVAILABLE`: no reliable transcript.
- `notes`: short Korean note explaining how the transcript supports the scene role.

Important:

- Do not expose arbitrary `analysisRawPayload` through this API.
- Parse only whitelisted fields.
- Convert invalid or missing fields to empty typed values where safe.
- Do not invent transcript text in backend.

## 6. AI Contract

### 6.1 Add canonical scene transcript surface

AI normalized scene payload should include `scene_transcript` on every
`normalized_analysis_tabs.structure.scenes[]` item:

```json
{
  "normalized_analysis_tabs": {
    "structure": {
      "scenes": [
        {
          "scene_number": 1,
          "scene_role": "hook",
          "time_range": "0.0-4.2s",
          "start_time_sec": 0.0,
          "end_time_sec": 4.2,
          "duration_sec": 4.2,
          "visual_summary": "...",
          "scene_transcript": {
            "spoken_transcript": "...",
            "on_screen_text": ["..."],
            "display_script": "...",
            "transcript_availability": "PRESENT",
            "confidence": "OBSERVED",
            "notes": "..."
          }
        }
      ]
    }
  }
}
```

The normalizer may additionally derive an aggregate raw payload surface:

```json
{
  "benchmark_scene_transcripts": {
    "version": "benchmark_scene_transcripts.v1",
    "language": "ko",
    "source": "gemini_direct_video_analysis",
    "scenes": [
      {
        "scene_number": 1,
        "scene_role": "hook",
        "time_range": "0.0-4.2s",
        "start_time_sec": 0.0,
        "end_time_sec": 4.2,
        "duration_sec": 4.2,
        "visual_summary": "...",
        "spoken_transcript": "...",
        "on_screen_text": ["..."],
        "display_script": "...",
        "transcript_availability": "PRESENT",
        "confidence": "OBSERVED",
        "notes": "..."
      }
    ]
  }
}
```

The aggregate copy must be derived from `scene_transcript`, not independently
generated.

### 6.2 Prompt/schema change

In `gemini_direct_analysis_prompt.py`, extend
`normalized_analysis_tabs.structure.scenes[].properties` with:

```json
"scene_transcript": {
  "type": "object",
  "properties": {
    "spoken_transcript": {"type": "string"},
    "on_screen_text": {"type": "array", "items": {"type": "string"}},
    "display_script": {"type": "string"},
    "transcript_availability": {"type": "string"},
    "confidence": {"type": "string"},
    "notes": {"type": "string"}
  },
  "required": [
    "spoken_transcript",
    "on_screen_text",
    "display_script",
    "transcript_availability",
    "confidence",
    "notes"
  ]
}
```

And add `scene_transcript` to scene required keys.

Prompt rules to add:

- 각 scene에는 실제 벤치마크 영상에서 관찰한 대본 정보를 반드시 분리해서 작성한다.
- `spoken_transcript`는 음성, 내레이션, 대화만 적는다.
- `on_screen_text`는 화면 자막, 큰 문구, 버튼/CTA 문구처럼 의미 있는 텍스트만 배열로 적는다.
- `display_script`는 프론트에서 그대로 보여줄 수 있는 합본이다.
- 음성이나 텍스트가 없으면 빈 문자열/빈 배열을 사용하고 `transcript_availability`를 `NO_SPEECH_OR_TEXT`로 둔다.
- 불명확하면 추측하지 말고 `transcript_availability`를 `UNCLEAR`, `confidence`를 `PARTIAL` 또는 `UNAVAILABLE`로 둔다.
- 들리지 않거나 보이지 않는 문장을 만들어내지 않는다.
- 전체 문장을 정확히 알 수 없으면 확인된 구절만 적고 `notes`에 부분 관찰이라고 명시한다.

### 6.3 Normalizer change

In `gemini_frontend_analysis.py`:

- `_normalize_scene` should normalize and validate `scene_transcript`.
- It should not synthesize transcript content.
- It can derive `display_script` only from provided `spoken_transcript` and `on_screen_text` if Gemini left `display_script` blank.
  - This is formatting, not semantic fallback.
- `build_gemini_direct_analysis_raw_payload` should build
  `benchmark_scene_transcripts` from normalized scenes.

Allowed formatter-only derivation:

```python
display_script = " / ".join([spoken_transcript, *on_screen_text]).strip()
```

Not allowed:

- Creating transcript text from `scene_point`.
- Creating transcript text from `why_it_works`.
- Creating transcript text from generic scene role labels.

### 6.4 Fixture path

Fixture benchmark responses must include deterministic transcript samples.

File to inspect/update:

- `bukae-ai/src/platform/evaluation/benchmark_fixture_library.py`

Reason:

- Local and CI tests often use fixture benchmark mode.
- New backend API should be testable without a real Gemini call.

## 7. Backend Implementation Plan

### Step 1. Add DTOs

Add:

- `BenchmarkSceneTranscriptsResponse`
- `BenchmarkSceneTranscriptItemResponse`

Keep DTO field names camelCase for Java record output.

Do not expose snake_case externally except inside raw `analysisRawPayload`, which this
new API should not return.

### Step 2. Add service method

Add to `ProjectBenchmarkService`:

```java
public BenchmarkSceneTranscriptsResponse getBenchmarkSceneTranscripts(UUID projectId, UUID userId)
```

Flow:

1. `findOwnedProjectOrThrow(projectId, userId)`
2. Load latest submission:
   - `benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)`
3. Load latest analysis:
   - `benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)`
4. If no analysis:
   - return pending response with `available=false`
5. If analysis exists:
   - read `analysis.getAnalysisRawPayload()`
   - parse `benchmark_scene_transcripts`
   - if missing, return completed empty response with unavailable reason
   - map scenes to typed DTO

### Step 3. Add controller endpoint

Add to `ProjectBenchmarkController`:

```java
@GetMapping("/benchmark-analysis/scene-transcripts")
public ResponseEntity<BenchmarkSceneTranscriptsResponse> getBenchmarkSceneTranscripts(...)
```

### Step 4. Add parsing helper

Preferred location:

- Private methods inside `ProjectBenchmarkService` for first pass.

Refactor later if it grows:

- `BenchmarkSceneTranscriptMapper`

Helper responsibilities:

- `copyMap(Object value)`
- `stringValue(Object value)`
- `doubleValue(Object value)`
- `intValue(Object value)`
- `stringList(Object value)`
- `nestedMap(Object value)`

Mapping source priority:

1. `analysisRawPayload.normalized_analysis_tabs.structure.scenes[].scene_transcript`
2. Compatibility fallback for derived aggregate payload:
   - `analysisRawPayload.benchmark_scene_transcripts.scenes[]`
3. Do not use `scene_point` or `narration_excerpt` as transcript in the new public API.

Reason for not using `narration_excerpt` fallback:

- The team asked for the benchmark video's scene-level script, not a short analysis excerpt.
- Mapping excerpts as full script would create a misleading product surface.

### Step 5. Keep main `/benchmark-analysis` unchanged

Do not add the large transcript array to `BenchmarkAnalysisResponse` in v1.

The existing frontend analysis page should continue working without schema changes.

### Step 6. Update docs

Backend docs:

- `docs/generated/api-shapes.md`
- `docs/architecture/ai-backend-contracts.md`

AI docs:

- `bukae-ai/docs/architecture/benchmark-analysis-runtime.md`
- `bukae-ai/docs/generated/api-shapes.md`
- `bukae-ai/docs/generated/workflow-signals.md` only if the callback contract description lists payload details.

## 8. AI Implementation Plan

### Step 1. Prompt/schema

Modify:

- `src/platform/benchmark/prompts/gemini_direct_analysis_prompt.py`

Add `scene_transcript` under each scene.

Add clear no-hallucination instructions.

### Step 2. Normalizer

Modify:

- `src/platform/benchmark/normalizers/gemini_frontend_analysis.py`

Add:

- `_normalize_scene_transcript(value)`
- `_normalize_transcript_availability(value)`
- `_normalize_transcript_confidence(value)`
- `_build_benchmark_scene_transcripts(scenes)`

Use accepted enum values:

```text
transcript_availability:
- PRESENT
- NO_SPEECH_OR_TEXT
- UNCLEAR

confidence:
- OBSERVED
- PARTIAL
- UNAVAILABLE
```

Validation:

- `scene_transcript` object must exist for every scene.
- `spoken_transcript` must be string.
- `on_screen_text` must be list of strings.
- If `transcript_availability=PRESENT`, at least one of `spoken_transcript` or `on_screen_text` must be non-empty.
- If no text is available, do not fail if availability is `NO_SPEECH_OR_TEXT` or `UNCLEAR`.

### Step 3. Raw payload builder

Modify `build_gemini_direct_analysis_raw_payload`:

```python
"benchmark_scene_transcripts": _build_benchmark_scene_transcripts(scenes)
```

### Step 4. Fixture payload

Modify:

- `src/platform/evaluation/benchmark_fixture_library.py`

Add scene transcript data to fixture analysis output.

### Step 5. Tests

Add/update:

- `tests.test_gemini_frontend_analysis_normalizer`
- `tests.test_benchmark_runtime`
- fixture benchmark tests in `tests/test_runtime_entrypoints.py`

Test cases:

1. Valid scene transcript is preserved.
2. Missing scene transcript fails normalization.
3. `PRESENT` with no spoken/on-screen text fails.
4. `NO_SPEECH_OR_TEXT` with empty fields passes.
5. Raw payload includes `benchmark_scene_transcripts`.
6. Fixture mode includes transcript scenes.

## 9. Frontend Integration Plan

No frontend code changes in this backend/AI implementation pass.

Later frontend changes should be limited to:

1. Add endpoint:

```ts
benchmarkSceneTranscripts: (projectId: string) =>
  `${BASE}/projects/${projectId}/benchmark-analysis/scene-transcripts`
```

2. Add zod schema:

```ts
BenchmarkSceneTranscriptsResponseSchema
BenchmarkSceneTranscriptItemSchema
```

3. Add service:

```ts
getBenchmarkSceneTranscripts(projectId)
```

4. Add UI panel under benchmark analysis scene/structure area.

Recommended display:

- Scene number and time range.
- Scene role label.
- Spoken transcript block.
- On-screen text chips/list.
- Notes/availability badge.

Important frontend behavior:

- If `available=false`, hide or show a neutral empty state.
- If `transcriptAvailability=UNCLEAR`, label as partial/unclear.
- Do not treat missing transcript as analysis failure.

## 10. Compatibility and Versioning

### 10.1 Analysis version

When AI contract changes, bump analysis version.

Implemented:

```text
temporal.benchmark.v3
```

Backend cache reuse previously used:

```java
CURRENT_BENCHMARK_ANALYSIS_VERSION = "temporal.benchmark.v1"
```

Implemented backend change:

```java
CURRENT_BENCHMARK_ANALYSIS_VERSION = "temporal.benchmark.v3"
```

Reason:

- If cache reuse keeps v1, old completed analyses without transcript may be cloned into new projects.
- New projects would then show `available=false` even after "new" analysis.
- Bumping cache version forces re-analysis for transcript-capable output.

### 10.2 Existing completed rows

No backfill required for launch.

Existing completed rows:

- remain readable
- return `available=false` for transcript API
- can be reanalyzed by resubmitting benchmark if needed

### 10.3 Cached analyses

When cached analysis clone is used:

- v2 analyses include `benchmark_scene_transcripts`.
- Clone path copies `analysisRawPayload`, so no additional work is required.
- Ensure clone event/log includes analysis version for debugging.

## 11. Security and Privacy

This API exposes text extracted from third-party benchmark videos.

Rules:

- Only project owner can access it.
- Do not expose transcripts from other projects.
- Do not expose internal raw Gemini request/response.
- Do not include uploaded Gemini file IDs.
- Do not include storage keys unless needed for media assets.
- Do not include hidden `token_probe` or cost/usage metadata.

Potential legal/product note:

- This is reference analysis text for the user's own selected benchmark URL.
- The UI should avoid presenting it as reusable copy to duplicate verbatim.
- Consider adding UI copy later: "레퍼런스 대본은 구조 분석용이며 그대로 복제하지 마세요."

## 12. Observability

Add logs:

Backend:

- When transcript API is requested:
  - project id
  - benchmark analysis id
  - available flag
  - scene count
  - unavailable reason

AI:

- When raw payload includes transcript:
  - scene count
  - present count
  - unclear count
  - no speech/text count

Do not log actual transcript text by default.

Reason:

- Transcript text can contain user or creator content.
- Logs should track health, not content.

## 13. Test Plan

### Backend tests

Add/update:

- `ProjectBenchmarkControllerTest`
- `ProjectBenchmarkServiceTest`

Cases:

1. `GET /benchmark-analysis/scene-transcripts` returns `401` without auth.
2. User cannot read another user's project.
3. No benchmark submission returns `404`.
4. Pending benchmark returns `available=false`, `BENCHMARK_ANALYSIS_NOT_COMPLETED`.
5. Completed v1 analysis without transcript returns `available=false`.
6. Completed v2 analysis with transcript returns typed scenes.
7. Malformed transcript scene is safely normalized:
   - missing optional text -> empty string/list
   - invalid number -> null
   - invalid availability -> `UNCLEAR`
8. Main `/benchmark-analysis` response remains unchanged.

### AI tests

Add/update:

- `tests.test_gemini_frontend_analysis_normalizer`
- `tests.test_benchmark_runtime`
- `tests.test_runtime_entrypoints`

Cases are listed in section 8.5.

### Contract/manual tests

1. Run fixture benchmark.
2. Confirm stored `analysis_raw_payload` has `benchmark_scene_transcripts`.
3. Call:

```bash
curl -H "Authorization: Bearer <token>" \
  https://api.../api/v1/projects/<projectId>/benchmark-analysis/scene-transcripts
```

4. Confirm frontend can render response without reading `analysisRawPayload`.

## 14. Rollout Plan

### Phase 1. Backend API accepts old and new payloads

- Add DTO/controller/service.
- Return empty typed state for old payloads.
- Tests pass.
- No AI deployment dependency yet.

### Phase 2. AI emits transcript payload

- Add prompt/schema/normalizer.
- Add fixture support.
- Bump analysis version/cache version.
- Deploy AI worker.

### Phase 3. Frontend consumes new API

- Add client service/schema.
- Render transcript panel.
- Keep graceful empty state.

### Phase 4. Production verification

- Submit a fresh benchmark after AI deployment.
- Verify DB payload.
- Verify new API.
- Verify frontend panel.

## 15. Risks

### Risk 1. Gemini invents transcript text

Mitigation:

- Strong prompt instruction: only observed speech/text.
- Availability/confidence fields.
- No backend fallback from analysis summaries.

### Risk 2. Transcript is too long

Mitigation:

- Scene-level transcript only, not full word-level timestamps.
- Store one combined item per scene in v1.
- If later needed, add `segments[]` behind the same API.

### Risk 3. Existing cache returns old no-transcript payload

Mitigation:

- Bump benchmark analysis cache version to v2.
- Return explicit unavailable reason for old rows.

### Risk 4. Frontend accidentally uses raw payload

Mitigation:

- Provide a typed API.
- Document that frontend should not parse `analysisRawPayload`.

### Risk 5. Main benchmark response gets heavier

Mitigation:

- Keep `/benchmark-analysis` unchanged.
- Use lazy separate API.

## 16. Definition of Done

- Backend exposes `GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts`.
- Endpoint is authenticated and project-owner scoped.
- Endpoint returns typed transcript DTO and never raw Gemini payload.
- Old analyses return graceful unavailable state.
- AI emits `normalized_analysis_tabs.structure.scenes[].scene_transcript`.
- AI may also emit derived `analysisRawPayload.benchmark_scene_transcripts`.
- AI prompt/schema requires scene transcript object per scene.
- AI normalizer validates transcript availability without inventing content.
- Fixture benchmark includes transcript samples.
- Cache version is bumped so new projects do not silently reuse old no-transcript analyses.
- Backend tests pass.
- AI tests pass.
- Contract docs are updated.

## 17. Recommended Implementation Order

1. Backend DTO and service mapper.
2. Backend controller endpoint.
3. Backend tests.
4. AI prompt/schema extension.
5. AI normalizer and raw payload builder.
6. Fixture payload update.
7. AI tests.
8. Docs update.
9. Deploy backend first.
10. Deploy AI worker.
11. Submit fresh benchmark and verify new API.

## 18. Implementation Notes

Implemented on 2026-05-19.

- Backend added `BenchmarkSceneTranscriptsResponse` and `BenchmarkSceneTranscriptItemResponse`.
- Backend added `GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts`.
- Backend maps canonical `normalized_analysis_tabs.structure.scenes[].scene_transcript` first and falls back to derived `benchmark_scene_transcripts` only when needed.
- Backend returns explicit unavailable states for pending analyses and old completed analyses without transcript fields.
- Backend benchmark cache version moved to `temporal.benchmark.v3`.
- AI Gemini prompt/schema now requires `scene_transcript` per scene.
- AI normalizer fixes `analysisVersion` to `temporal.benchmark.v3`, validates transcript availability/confidence, and rejects `PRESENT` without observed speech/text.
- AI raw payload now includes derived `benchmark_scene_transcripts`.
- Fixture benchmark path emits synthetic fixture transcript samples from fixture narration/subtitle fields.
- Frontend was intentionally not modified in this implementation pass.

Validation completed:

- `bukae-backend/api-server`: `./gradlew test`
- `bukae-backend`: `python3 scripts/check_agent_docs.py`
- `bukae-ai`: `./venv/bin/python -m unittest discover -s tests`
- `bukae-ai`: `./venv/bin/python scripts/check_agent_docs.py`
