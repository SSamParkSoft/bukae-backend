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
    await expect(page.locator(".agent-flow-card")).toHaveCount(0);
    await expect(page.locator(".agent-panel--command, .agent-panel--quiet")).toHaveCount(0);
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
              }
            ],
            scene_evidence: [
              {
                transcript_segments: [{ start: 0, end: 2, text: "왜 이걸 지금 알았지?" }],
                ocr_events: [{ time_sec: 1, text: "왜 이걸 지금 알았지?", zone: "center" }]
              }
            ]
          }
        }
      };
    `);

    await expect(page.locator(".agent-panel--analysis-report")).toHaveCount(2);
    await expect(page.locator(".agent-panel--scene-evidence")).toBeVisible();
    await expect(page.locator(".agent-scene-card").first()).toHaveAttribute("open", "");
    await expect(page.getByRole("link", { name: "기획 설정으로 이동" })).toBeVisible();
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
