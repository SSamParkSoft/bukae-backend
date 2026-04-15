import { expect, test } from "@playwright/test";

function staticPageUrl(fileName) {
  return `/${fileName}`;
}

async function seedProjectState(page, mutatorSource) {
  await page.evaluate((source) => {
    window.updateState?.(new Function("draft", source));
    window.agentTestModernRenderCurrentPage?.(true);
  }, mutatorSource);
}

async function expectNoHorizontalOverflow(page) {
  const overflow = await page.evaluate(() => ({
    clientWidth: document.documentElement.clientWidth,
    scrollWidth: document.documentElement.scrollWidth
  }));
  expect(overflow.scrollWidth).toBeLessThanOrEqual(overflow.clientWidth + 1);
}

test.describe("agent-test static UI smoke", () => {
  test("hub page keeps only the session setup card", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test.html"));

    await expect(page.locator(".agent-hub-hero")).toHaveCount(0);
    await expect(page.getByRole("button", { name: "흐름 보기" })).toBeVisible();
    await expect(page.locator(".agent-panel--session")).toBeVisible();
    await expect(page.locator(".agent-panel--storage-cleanup")).toBeVisible();
    await expect(page.locator(".agent-panel--storage-cleanup").getByRole("button", { name: "asset 조회" })).toBeDisabled();
    await expect(page.locator(".agent-flow-card")).toHaveCount(0);
    await expect(page.locator(".agent-panel--command, .agent-panel--quiet")).toHaveCount(0);
  });

  test("hub page renders benchmark storage cleanup rows from state", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "BENCHMARK_READY",
        currentStep: "BENCHMARK_ANALYSIS",
        title: "UI smoke"
      };
      draft.storageAssets = {
        projectId: "ui-smoke-project",
        configured: true,
        bucket: "videos",
        sourcePrefix: "sources/1f49ca1d-aa68-4bc5-a3c4-029652351537",
        assets: [
          {
            bucket: "videos",
            path: "sources/1f49ca1d-aa68-4bc5-a3c4-029652351537/scene_captures/scene_010.jpg",
            name: "scene_010.jpg",
            assetType: "scene_capture",
            publicUrl: "https://cdn.example/scene_010.jpg",
            sizeBytes: 2048,
            updatedAt: "2026-04-14T00:00:00Z"
          },
          {
            bucket: "videos",
            path: "sources/1f49ca1d-aa68-4bc5-a3c4-029652351537/source_video.mp4",
            name: "source_video.mp4",
            assetType: "source_video",
            publicUrl: "https://cdn.example/source_video.mp4",
            sizeBytes: 1048576,
            updatedAt: "2026-04-14T00:00:00Z"
          }
        ]
      };
    `);

    await expect(page.locator(".agent-panel--storage-cleanup")).toBeVisible();
    await expect(page.locator(".agent-storage-asset-row")).toHaveCount(2);
    await expect(page.getByText("scene_010.jpg", { exact: true })).toBeVisible();
    await expect(page.getByText("source_video.mp4", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-panel--storage-cleanup").getByRole("button", { name: "선택 삭제" })).toBeEnabled();
    await expectNoHorizontalOverflow(page);
  });

  test("url page keeps only the benchmark URL card", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-url.html"));

    await expect(page.locator(".agent-panel--workbench")).toHaveCount(1);
    await expect(page.getByLabel("벤치마크 URL")).toBeVisible();
    await expect(page.getByRole("button", { name: "AI 분석 시작" })).toBeVisible();
    await expect(page.locator(".agent-panel--insight")).toHaveCount(0);
    await expect(page.locator(".agent-panel--command")).toHaveCount(0);
  });

  test("analysis page keeps long evidence behind progressive disclosure", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-analysis.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "BENCHMARK_READY",
        currentStep: "BENCHMARK_ANALYSIS",
        title: "UI smoke"
      };
      draft.benchmark.analysis = {
        analysisStatus: "COMPLETED",
        readyForReferenceSelection: true,
        analysisVersion: "smoke",
        hookSummary: "첫 3초에 문제를 먼저 던집니다.",
        persuasionStructureSummary: "문제 제기에서 증거와 CTA로 이어집니다.",
        editPace: "fast cut",
        subtitleStyleSummary: "중앙 큰 자막",
        narrationStyleSummary: "dense voiceover",
        targetAudienceGuess: "1020 숏폼 시청자",
        analysisRawPayload: {
          benchmark_breakdown: {
            overview: {
              core_summary: "레퍼런스 분석 요약",
              viral_elements: ["문제 제기", "반전"],
              detected_elements: ["큰 자막", "빠른 컷"]
            },
            scenes: [
              {
                scene_number: 1,
                scene_role: "hook",
                start_time_sec: 0,
                end_time_sec: 3,
                visual_summary: "강한 문제 제기 장면",
                camera_language: "클로즈업",
                transition_hint: "점프컷",
                subtitle_texts: ["왜 이걸 지금 알았지?"],
                narration_summary: "문제를 던지는 내레이션",
                scene_point: "시청 정지",
                why_it_works: "궁금증을 만듭니다.",
                transfer_note: "우리 영상도 문제를 먼저 던집니다."
              },
              {
                scene_number: 2,
                scene_role: "proof",
                start_time_sec: 3,
                end_time_sec: 12,
                visual_summary: "근거를 빠르게 제시하는 장면",
                camera_language: "핸드헬드",
                transition_hint: "매치컷",
                subtitle_texts: ["실제로 써보면 다릅니다"],
                narration_summary: "증거를 압축해서 보여줍니다.",
                scene_point: "신뢰 형성",
                why_it_works: "주장을 장면으로 증명합니다.",
                transfer_note: "우리 영상도 결과 이전에 근거를 보여줍니다."
              }
            ],
            scene_evidence: [
              {
                transcript_segments: [{ start: 0, end: 2, text: "왜 이걸 지금 알았지?" }],
                ocr_events: [{ time_sec: 1, text: "왜 이걸 지금 알았지?", zone: "center" }]
              },
              {
                transcript_segments: [{ start: 4, end: 8, text: "실제로 써보면 다릅니다" }],
                ocr_events: [{ time_sec: 5, text: "실제로 써보면 다릅니다", zone: "bottom" }]
              }
            ]
          }
        }
      };
    `);

    await expect(page.locator(".agent-panel--analysis-report")).toHaveCount(2);
    await expect(page.locator(".agent-panel--scene-evidence")).toBeVisible();
    await expect(page.locator(".agent-scene-card")).toHaveCount(2);
    await expect(page.locator(".agent-scene-card[open]")).toHaveCount(2);
    await expect(page.getByRole("heading", { name: "분석 결과를 읽고 기획 설정으로 넘어갑니다" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "분석 새로고침" })).toHaveCount(0);
    await expect(page.locator(".agent-panel--digest")).toHaveCount(0);
    await expect(page.getByRole("link", { name: "URL로 돌아가기" })).toHaveCount(0);
  });

  test("analysis page renders normalized four-category tabs when pipeline v2 payload exists", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-analysis.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "BENCHMARK_READY",
        currentStep: "BENCHMARK_ANALYSIS",
        title: "UI smoke"
      };
      draft.benchmark.analysis = {
        analysisStatus: "COMPLETED",
        readyForReferenceSelection: true,
        analysisVersion: "smoke",
        hookSummary: "문제 제기형 훅",
        persuasionStructureSummary: "hook > problem > demo > cta",
        editPace: "fast",
        subtitleStyleSummary: "중앙 큰 자막",
        narrationStyleSummary: "dense voiceover",
        analysisRawPayload: {
          benchmark_breakdown: {
            scenes: [
              {
                scene_number: 1,
                scene_role: "hook",
                start_time_sec: 0,
                end_time_sec: 3,
                visual_summary: "문제 화면을 먼저 보여주는 장면",
                camera_language: "클로즈업",
                transition_hint: "하드컷",
                subtitle_texts: ["이거 아직도 불편하세요?"],
                narration_summary: "문제를 직접 묻는 내레이션",
                scene_point: "시청 정지",
                why_it_works: "사용자의 불편을 바로 건드립니다.",
                transfer_note: "우리 영상도 문제를 첫 컷에 고정합니다.",
                capture: {
                  status: "published",
                  public_url: "https://cdn.example/scene-1.jpg"
                }
              }
            ],
            scene_evidence: [
              {
                transcript_segments: [{ start: 0, end: 2, text: "이거 아직도 불편하세요?" }],
                ocr_events: [{ time_sec: 1, text: "이거 아직도 불편하세요?", zone: "center" }]
              }
            ]
          },
          normalized_analysis_tabs: {
            version: "benchmark_analysis_tabs.v1",
            source: {
              video: {
                status: "published",
                public_url: "https://cdn.example/video.mp4"
              },
              metadata: {
                platform_type: "Instagram",
                title: "Demo reel",
                description: "테스트 영상 설명",
                duration_sec: 28.7
              }
            },
            thumbnail: {
              status: "ready",
              imageUrl: "https://cdn.example/thumb.jpg",
              source: "opengraph_image",
              attemptedSources: ["ytdlp_thumbnail", "opengraph_image"],
              fallbackUsed: false,
              mainText: "아직도 불편하세요?",
              textRatio: 0.68,
              layoutComposition: "중앙 메시지 고정형",
              ctrGrade: "A",
              colors: ["#111111", "#eeeeee"],
              facePresence: "없음",
              numberEmphasis: false,
              emotionTrigger: "문제 해결 기대감",
              coreAnalysis: "문제 메시지 중심의 첫 화면입니다.",
              visualElements: ["큰 텍스트", "제품 이미지"],
              imageSize: { width: 1080, height: 1920 },
              evidence: ["대표 텍스트: 아직도 불편하세요?"],
              crossValidation: { match: false, evidence: "댓글 교차 검증 준비 중" }
            },
            hook: {
              status: "ready",
              coreCard: {
                hookRange: "0~3초",
                openingType: "문제 제기형 훅",
                emotionTrigger: "문제 해결 기대감",
                pacing: "fast"
              },
              insightBox: {
                viewerPositioning: "불편함이 있는 사용자",
                visualHook: "문제 화면을 먼저 보여주는 장면",
                firstSentence: "이거 아직도 불편하세요?"
              },
              coreAnalysis: "첫 컷에서 문제를 고정합니다.",
              evidence: ["초반 훅 컷 수: 2"],
              crossValidation: { match: false, evidence: "댓글 교차 검증 준비 중" }
            },
            comment: {
              status: "preparing",
              targetAudienceSignal: "댓글 본문 수집 준비 중",
              sentimentRatio: { positive: 0, negative: 0, neutral: 1 },
              conversionComments: 0,
              availableMetrics: { commentCount: 12, likeCount: 100, viewCount: 1000 },
              coreAnalysis: "댓글 본문 수집은 준비 중입니다.",
              evidence: ["메타데이터만 표시합니다."]
            },
            structure: {
              status: "ready",
              overview: "제품 문제를 빠르게 보여주는 숏폼",
              storyStructure: "hook > problem > demo > cta",
              editingPoints: "빠른 컷과 중앙 자막",
              targetAudience: "1인가구",
              viralPoints: ["문제 제기"],
              trendContext: "상품홍보 카테고리 레퍼런스",
              ctaStrategy: "soft_engagement",
              scenes: [
                {
                  scene_number: 1,
                  scene_role: "hook",
                  start_time_sec: 0,
                  end_time_sec: 3,
                  visual_summary: "문제 화면을 먼저 보여주는 장면",
                  camera_language: "클로즈업",
                  transition_type: "hard_cut",
                  subtitle_texts: ["이거 아직도 불편하세요?"],
                  narration_summary: "문제를 직접 묻는 내레이션",
                  scene_point: "시청 정지",
                  why_it_works: "사용자의 불편을 바로 건드립니다.",
                  transfer_note: "우리 영상도 문제를 첫 컷에 고정합니다.",
                  capture: {
                    status: "published",
                    public_url: "https://cdn.example/scene-1.jpg"
                  }
                }
              ]
            }
          }
        }
      };
    `);

    await expect(page.locator(".agent-panel--analysis-tabs")).toBeVisible();
    await expect(page.locator(".agent-panel--digest")).toHaveCount(0);
    await expect(page.locator(".agent-panel--scene-evidence")).toHaveCount(0);
    await expect(page.locator(".agent-panel--analysis-tabs").getByRole("link", { name: "기획 설정으로 이동" })).toBeVisible();
    await expect(page.getByText("썸네일 분석")).toBeVisible();
    await expect(page.getByText("훅 분석")).toBeVisible();
    await expect(page.getByText("댓글 반응 분석")).toBeVisible();
    await expect(page.getByText("영상 구조 분석")).toBeVisible();
    await expect(page.locator(".agent-analysis-source-card video")).toHaveCount(1);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("아직도 불편하세요?", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("이미지 출처", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("시도한 썸네일 소스", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("플랫폼/메타 이미지", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("1080x1920", { exact: true })).toBeVisible();
    await page.getByText("댓글 반응 분석").click();
    await expect(page.getByText("댓글 원문 기반 반응 분석은 준비 중입니다.")).toBeVisible();
    await page.getByText("영상 구조 분석").click();
    await expect(page.locator(".agent-analysis-scene-tile")).toHaveCount(1);
    await expect(page.getByText("씬 단위 편집 포인트 / 구조와 캡처")).toBeVisible();
    await expect(page.getByText("대사 근거")).toBeVisible();
    await expect(page.getByText("OCR 근거")).toBeVisible();
    await expectNoHorizontalOverflow(page);
  });

  test("intake page separates required setup from idea seed", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-intake.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "INTAKE_READY",
        currentStep: "INTAKE_FORM",
        title: "UI smoke"
      };
      draft.draft.category = "PRODUCT_PROMOTION";
      draft.benchmark.analysis = {
        analysisStatus: "COMPLETED",
        readyForReferenceSelection: true,
        hookSummary: "문제 제기",
        persuasionStructureSummary: "문제-증거-CTA"
      };
    `);

    await expect(page.locator(".agent-intake-section")).toHaveCount(3);
    await expect(page.locator(".agent-intake-section--seed .agent-fieldset__summary strong")).toHaveText("초기 아이디어 seed");
    await expect(page.getByRole("heading", { name: "고정 입력과 아이디어 seed를 정리합니다" })).toHaveCount(0);
    await expect(page.getByText("Analysis Handoff")).toHaveCount(0);
    await expect(page.getByRole("link", { name: "분석으로 돌아가기" })).toHaveCount(0);
    await expect(page.locator("[data-agent-focus-field='agent-intake-face-exposure']")).toBeVisible();
    await expect(page.getByRole("button", { name: "고정 입력 잠그고 planning으로 이동" })).toBeDisabled();
  });

  test("chat page keeps the composer reachable on mobile", async ({ page, isMobile }) => {
    test.skip(!isMobile, "mobile-only sticky composer smoke");
    await page.goto(staticPageUrl("agent-test-chat.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "PLANNING_READY",
        currentStep: "PLANNING",
        activeBriefVersionId: "brief-1"
      };
      draft.draft.selectedAngleIndex = 0;
      draft.draft.planningWorkspaceReady = true;
      draft.draft.committedPlanningSessionId = "session-1";
      draft.planning = {
        planningSessionId: "session-1",
        planningStatus: "WAITING_FOR_USER",
        latestSummary: "기획 요약",
        candidateAngles: [{ title: "문제 제기형", summary: "초반 문제를 강하게 던집니다." }],
        clarifyingQuestions: [
          {
            question_id: "q1",
            title: "후킹 방향",
            question: "어떤 훅을 쓰고 싶나요?",
            options: [{ label: "성취 결과 강조" }, { label: "노력 과정 강조" }]
          }
        ],
        canonicalSlotState: {
          required_slots: ["hook_point"],
          missing_slots: ["hook_point"],
          filled_slots: {}
        },
        messages: []
      };
      draft.briefs = [{
        briefVersionId: "brief-1",
        status: "REVIEW_READY",
        title: "UI smoke brief",
        planningSummary: "브리프 요약"
      }];
      draft.briefDetail = draft.briefs[0];
    `);

    const composer = page.locator(".agent-planning-composer");
    await expect(composer).toBeVisible();
    await expect(page.locator(".agent-planning-questions")).toBeVisible();
    await expect(composer).toHaveCSS("position", "sticky");

    await composer.scrollIntoViewIfNeeded();
    await page.waitForTimeout(100);
    const viewport = page.viewportSize();
    const box = await composer.boundingBox();
    expect(box).not.toBeNull();
    expect(box.height).toBeLessThan(viewport.height * 0.5);
    expect(box.y + box.height).toBeLessThanOrEqual(viewport.height + 1);
    await expectNoHorizontalOverflow(page);
  });

  test("guide page exposes review commands and artifact drawer actions", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-guide.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "COMPLETED",
        currentStep: "GENERATION",
        activeBriefVersionId: "brief-1"
      };
      draft.generation = {
        generationRequestId: "generation-1",
        generationStatus: "COMPLETED",
        selectedArtifactType: "GUIDE_JSON",
        briefVersionId: "brief-1",
        generationQualityReview: {
          required_fixes: [
            {
              title: "CTA가 약함",
              recommendation: "마지막 장면에서 댓글 유도 CTA를 더 직접적으로 바꿉니다."
            }
          ]
        },
        artifacts: [
          {
            artifactType: "GUIDE_JSON",
            contentChecksum: "checksum",
            publicUrl: "https://example.com/guide.json"
          }
        ],
        guidePreview: {
          hook: "강한 문제 제기 훅",
          output_audit_report: { status: "ok" },
          scenes: [{ title: "오프닝", summary: "문제 제기" }],
          scripts: [{ title: "스크립트", summary: "말할 내용" }],
          checklist: [{ title: "촬영", summary: "자막 확인" }]
        }
      };
    `);

    await expect(page.locator(".agent-panel--review-command")).toBeVisible();
    await expect(page.getByRole("button", { name: "선택 산출물 미리보기" }).first()).toBeEnabled();
    await expect(page.getByRole("link", { name: "원문 열기" })).toBeVisible();
    await expect(page.getByText("검수 기반 수정 제안")).toBeVisible();

    await page.getByRole("button", { name: "검수 메모에 추가" }).first().click();
    await expect(page.locator("#agent-generation-review-revision-note")).toHaveValue(/댓글 유도 CTA/);

    await page.evaluate(() => {
      window.agentTestModernShowArtifactPreview?.({
        artifactType: "GUIDE_JSON",
        generationRequestId: "generation-1",
        preview: JSON.stringify({ ok: true }, null, 2)
      });
    });

    await expect(page.locator(".agent-preview-drawer")).toBeVisible();
    await expect(page.getByRole("button", { name: "복사" })).toBeVisible();
    await expect(page.getByRole("button", { name: "다운로드" })).toBeVisible();
    await expectNoHorizontalOverflow(page);
  });
});
