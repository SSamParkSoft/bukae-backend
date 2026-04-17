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
  test("hub page uses the Figma-style login and project start hero", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test.html"));

    await expect(page.locator(".agent-hub-start-page")).toBeVisible();
    await expect(page.locator(".agent-hub-hero")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "Plan Your Shorts" })).toBeVisible();
    await expect(page.getByRole("link", { name: "Google 로그인" })).toBeVisible();
    await expect(page.getByRole("button", { name: "프로젝트 생성" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "전체 흐름 보기" })).toBeVisible();
    await expect(page.locator(".agent-panel--session")).toHaveCount(0);
    await expect(page.locator(".agent-panel--storage-cleanup")).toHaveCount(0);
    await expect(page.locator(".agent-flow-card")).toHaveCount(0);
    await expect(page.locator(".agent-panel--command, .agent-panel--quiet")).toHaveCount(0);
  });

  test("hub page reflects an existing project in the start hero", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test.html"));
    await seedProjectState(page, `
      draft.draft.jwtToken = "ui-smoke-token";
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

    await expect(page.locator(".agent-hub-start-page")).toBeVisible();
    await expect(page.getByRole("button", { name: "새 프로젝트 생성" })).toBeVisible();
    await expect(page.getByRole("link", { name: "Google 로그인" })).toHaveCount(0);
    await expect(page.getByRole("link", { name: "현재 프로젝트 이어가기" })).toBeVisible();
    await expect(page.locator(".agent-panel--storage-cleanup")).toHaveCount(0);
    await expectNoHorizontalOverflow(page);
  });

  test("url page keeps only the benchmark URL card", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-url.html"));

    await expect(page.locator(".agent-url-hero-page")).toBeVisible();
    await expect(page.getByRole("heading", { name: "Plan Your Shorts" })).toBeVisible();
    await expect(page.getByPlaceholder("YouTube, Instagram, TikTok 레퍼런스 영상 URL를 입력하세요.")).toBeVisible();
    await expect(page.getByRole("button", { name: "AI 분석 시작" })).toBeVisible();
    await expect(page.locator(".agent-url-hero-sidebar__step.is-active")).toHaveCount(0);
  });

  test("missing project states use the new guard page instead of legacy panel UI", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-analysis.html"));

    await expect(page.locator(".agent-guard-page")).toBeVisible();
    await expect(page.getByRole("heading", { name: "먼저 프로젝트를 생성해야 합니다." })).toBeVisible();
    await expect(page.getByRole("link", { name: "프로젝트 생성하러 가기" })).toBeVisible();
    await expect(page.locator(".agent-topbar")).toHaveCount(0);
    await expect(page.locator(".agent-page-header")).toHaveCount(0);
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

    await expect(page.locator(".agent-panel--analysis-report")).toHaveCount(0);
    await expect(page.locator(".agent-panel--scene-evidence")).toHaveCount(0);
    await expect(page.locator(".agent-scene-card")).toHaveCount(0);
    await expect(page.getByText("분석 결과를 정규화하는 중입니다")).toHaveCount(0);
    await expect(page.locator(".agent-analysis-loading-page")).toBeVisible();
    await expect(page.getByRole("heading", { name: "AI 분석 중..." })).toBeVisible();
    await expect(page.getByRole("heading", { name: "분석 결과를 읽고 기획 설정으로 넘어갑니다" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "분석 새로고침" })).toHaveCount(0);
    await expect(page.locator(".agent-panel--digest")).toHaveCount(0);
    await expect(page.getByRole("link", { name: "URL로 돌아가기" })).toHaveCount(0);
  });

  test("analysis page uses logo indicator skeleton while benchmark is processing", async ({ page }) => {
    await page.goto(staticPageUrl("agent-test-analysis.html"));
    await seedProjectState(page, `
      draft.projectId = "ui-smoke-project";
      draft.project = {
        projectId: "ui-smoke-project",
        status: "BENCHMARK_ANALYZING",
        currentStep: "BENCHMARK_ANALYSIS",
        title: "UI smoke"
      };
      draft.benchmark.submission = {
        sourceUrl: "https://example.com/shorts/1",
        normalizedSourceUrl: "https://example.com/shorts/1"
      };
    `);

    await expect(page.locator(".agent-analysis-loading-page")).toBeVisible();
    await expect(page.getByRole("heading", { name: "AI 분석 중..." })).toBeVisible();
    await expect(page.locator(".agent-analysis-loading-stage__indicator img")).toHaveAttribute("src", /bukae\.svg$/);
    await expect(page.locator(".agent-skeleton-card")).toHaveCount(0);
    await expect(page.locator(".agent-panel").filter({ hasText: "처리 중" })).toHaveCount(0);
    await expectNoHorizontalOverflow(page);
  });

  test("analysis page renders normalized three-category tabs when pipeline v2 payload exists", async ({ page }) => {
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
          deep_dive_analysis: {
            status: "COMPLETED",
            intrinsic_analysis: {
              hook_breakdown: "중복 훅 상세",
              plot_breakdown: "중복 스토리 상세",
              editing_breakdown: "중복 편집 상세",
              target_audience_profile: "중복 타겟 상세",
              viral_point_breakdown: "중복 바이럴 상세"
            },
            trend_overlay: {
              trend_summary: "중복 트렌드 상세"
            },
            grounding: {
              sources: [],
              grounded_claims: []
            },
            final_deep_dive: {
              benchmark_deep_dive_long: "딥다이브 리포트 본문",
              analysis_summary_long: "딥다이브 요약",
              applied_takeaways: ["첫 컷 문제 제기"]
            }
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
              evidence: ["대표 텍스트: 아직도 불편하세요?"]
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
              evidence: ["초반 훅 컷 수: 2"]
            },
            structure: {
              status: "ready",
              overview: "상품 홍보형 성격의 레퍼런스로, 빠른 템포와 높은 자막 밀도, 고밀도 보이스오버를 함께 사용합니다.",
              storyStructure: "훅 → 문제 제기 → 사용 장면/데모 → 행동 유도. 처음에는 시청자가 겪을 법한 문제를 바로 고정합니다.",
              storySegments: [
                {
                  role: "hook",
                  label: "HOOK",
                  startSec: 0,
                  endSec: 3,
                  sceneCount: 1,
                  summary: "첫 인상 구간입니다. 문제 메시지를 전면에 두고 시선을 멈추게 합니다."
                },
                {
                  role: "proof",
                  label: "PROOF",
                  startSec: 3,
                  endSec: 12,
                  sceneCount: 4,
                  summary: "근거 제시 구간입니다. 데모와 비교 근거를 하나의 흐름으로 묶습니다."
                }
              ],
              editingPoints: "평균 컷 길이는 약 1.8초, 10초당 컷 밀도는 약 5.5회입니다. 빠른 장면 전환으로 시청자가 이탈하기 전에 근거를 계속 공급합니다.",
              editingDirections: [
                { key: "cut", title: "컷", summary: "평균 컷 길이는 약 1.8초입니다." },
                { key: "graphic", title: "그래픽", summary: "중앙 큰 자막으로 메시지를 고정합니다." },
                { key: "bgm", title: "BGM", summary: "고밀도 보이스오버가 리듬을 만듭니다." },
                { key: "emphasis", title: "강조", summary: "문제 메시지를 반복 노출합니다." }
              ],
              targetAudience: "1인가구",
              targetAudienceKeywords: ["1인가구", "불편 해결", "빠른 데모", "실용 구매층"],
              viralPoints: ["문제 제기: 시작하자마자 해결해야 할 상황을 던져 시청자가 그냥 넘기기 전에 이유를 제공합니다."],
              viralPointCards: [
                {
                  title: "문제 공감 훅",
                  mechanism: "불편함을 확인하려는 자기진단 욕구",
                  summary: "시청자가 자신의 상황과 비교하게 만들어 스크롤 이탈을 늦춥니다.",
                  evidence: "첫 문장 '이거 아직도 불편하세요?'와 hook 구간 자막이 근거입니다."
                }
              ],
              trendContext: "상품 홍보형 레퍼런스에서는 초반 이해 속도가 중요합니다.",
              ctaStrategy: "가벼운 반응 유도 중심의 행동 유도입니다.",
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
    await expect(page.locator(".agent-analysis-experience-nav--next")).toBeVisible();
    await expect(page.getByText("Thumbnail 분석")).toBeVisible();
    await expect(page.getByText("Hook 분석")).toBeVisible();
    await expect(page.getByText("댓글 반응 분석")).toHaveCount(0);
    await expect(page.getByText("Video Structure 분석")).toBeVisible();
    await expect(page.locator(".agent-analysis-experience-preview img")).toHaveCount(1);
    await expect(page.locator(".agent-analysis-fact-row").filter({ hasText: "메인 텍스트" }).getByText("아직도 불편하세요?", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("이미지 출처", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("시도한 썸네일 소스", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("분석 근거", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail'] .agent-analysis-key-callout__icon")).toHaveCount(1);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail'] .agent-analysis-line-item")).toHaveCount(0);
    await expect(page.locator(".agent-analysis-fact-row").filter({ hasText: "Fallback" }).getByText("플랫폼/메타 이미지", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='thumbnail']").getByText("1080x1920", { exact: true })).toBeVisible();
    await expect(page.getByText("댓글 교차 검증")).toHaveCount(0);
    await page.locator("label[for='agent-analysis-tab-hook']").click();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='hook'] .agent-analysis-hook-metric__asset")).toHaveCount(6);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='hook'] .agent-analysis-key-callout__icon")).toHaveCount(1);
    await page.locator("label[for='agent-analysis-tab-structure']").click();
    await expect(page.getByText("훅 → 문제 제기 → 사용 장면/데모 → 행동 유도")).toBeVisible();
    await expect(page.getByText("가벼운 반응 유도 중심의 행동 유도입니다.")).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure'] .agent-analysis-timeline-item")).toHaveCount(2);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("PROOF", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("근거 제시 구간입니다. 데모와 비교 근거를 하나의 흐름으로 묶습니다.")).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("영상 오버뷰", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("핵심 타겟층", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("실용 구매층", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("스토리 전개 구성", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("편집 및 연출 포인트", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure'] .agent-analysis-editing-directions .agent-analysis-mini-line")).toHaveCount(4);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("컷", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("그래픽", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("BGM", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("강조", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("바이럴 포인트", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure'] .agent-analysis-viral-card")).toHaveCount(1);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure'] .agent-analysis-viral-card .agent-analysis-mini-line__badge")).toHaveText("1");
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("문제 공감 훅 — 시청자가 자신의 상황과 비교하게 만들어 스크롤 이탈을 늦춥니다.", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("불편함을 확인하려는 자기진단 욕구", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("현재 트렌드 맥락", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("CTA 전략", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure'] .agent-analysis-scene-tile")).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='structure']").getByText("씬 단위 편집 포인트 / 구조와 캡처")).toHaveCount(0);
    await page.locator("label[for='agent-analysis-tab-deep-dive']").click();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("딥다이브 리포트 본문", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("적용 인사이트", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("첫 컷 문제 제기", { exact: true })).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("훅 브레이크다운", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("스토리 브레이크다운", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("편집 브레이크다운", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("타겟층 해석", { exact: true })).toHaveCount(0);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("씬 단위 편집 포인트 / 구조와 캡처")).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive'] .agent-analysis-scene-tile")).toHaveCount(1);
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("대사 근거")).toBeVisible();
    await expect(page.locator(".agent-analysis-tab-panel[data-analysis-panel='deep-dive']").getByText("OCR 근거")).toBeVisible();
    await expectNoHorizontalOverflow(page);
  });

  test("intake page follows the preset-first layout", async ({ page }) => {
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
      draft.draft.intake = {
        categoryPreset: "",
        faceExposurePlan: "",
        targetDurationSec: "",
        shootPlanned: false,
        shootEnvironment: "",
        coreMaterial: ""
      };
    `);

    await expect(page.locator(".agent-intake-preset-page")).toBeVisible();
    await expect(page.getByRole("heading", { name: "기획 프리세팅" })).toBeVisible();
    await expect(page.locator(".agent-intake-preset-sidebar__step.is-active")).toContainText("기획 프리세팅");
    await expect(page.getByRole("button", { name: "상품 홍보형" })).toBeVisible();
    await expect(page.getByRole("button", { name: "정보 전달형" })).toBeVisible();
    await expect(page.locator("[data-intake-category-key].is-active")).toHaveCount(0);
    const productButton = page.getByRole("button", { name: "상품 홍보형" });
    await expect(productButton).toHaveCSS("background-color", "rgba(255, 255, 255, 0.4)");
    await productButton.click();
    await expect(productButton).toHaveClass(/is-active/);
    await expect(productButton).toHaveCSS("background-color", "rgba(255, 255, 255, 0.1)");
    await expect(page.locator("#agent-intake-duration")).toBeVisible();
    await expect(page.locator("#agent-intake-shoot-environment")).toHaveCount(0);
    await page.locator("#agent-intake-shoot-planned").check();
    await expect(page.locator("#agent-intake-shoot-environment")).toBeVisible();
    await expect(page.locator("#agent-intake-shoot-environment")).toHaveValue("");
    await expect(page.locator("#agent-intake-core-material")).toBeVisible();
    await expect(page.getByRole("button", { name: "다음 단계" })).toBeDisabled();
    await expectNoHorizontalOverflow(page);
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

    await expect(page.getByText("AI 촬영 가이드 & 스크립트")).toBeVisible();
    await expect(page.getByText("비주얼 촬영 가이드").first()).toBeVisible();
    await expect(page.getByText("자막 스크립트").first()).toBeVisible();
    await expect(page.getByText("오디오 스크립트").first()).toBeVisible();
    await expect(page.getByRole("button", { name: "AI 디렉터 코멘트 보기" })).toBeEnabled();

    await page.locator(".agent-guide-scene-actions").getByRole("button", { name: "수정" }).click();
    await expect(page.locator("#agent-generation-review-revision-note")).toHaveValue(/CTA/);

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
