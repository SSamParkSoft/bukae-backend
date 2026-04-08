let agentTestArtifactPreview = null;
let agentTestLastRenderedPage = null;
let agentTestRenderSequence = 0;

const AGENT_TEST_PAGE_FLOW = [
    { page: "hub", label: "시작", path: "/agent-test.html", hint: "시작 · 세션 · 토큰" },
    { page: "url", label: "벤치마크", path: "/agent-test-url.html", hint: "URL · 프로젝트" },
    { page: "analysis", label: "분석", path: "/agent-test-analysis.html", hint: "결과 · 카테고리" },
    { page: "intake", label: "인풋", path: "/agent-test-intake.html", hint: "카테고리 · 입력" },
    { page: "chat", label: "기획", path: "/agent-test-chat.html", hint: "기획 각도 · 브리프" },
    { page: "guide", label: "생성", path: "/agent-test-guide.html", hint: "생성 · 미리보기" }
];

const AGENT_TEST_PAGE_META = {
    hub: {
        eyebrow: "시작",
        title: "시작 화면",
        subtitle: "",
        footer: "권장 흐름은 시작 → 벤치마크 → 분석 → 기획 → 생성 입니다."
    },
    url: {
        eyebrow: "벤치마크 입력",
        title: "Benchmark URL을 실제 project에 연결",
        subtitle: "프로젝트 메타를 정리하고 benchmark URL을 제출하면 Temporal 워커가 실제 다운로드와 분석을 맡습니다.",
        footer: "fixture:// URL은 다운로드를 건너뛰고, 실 URL만 GPU 워커로 내려갑니다."
    },
    analysis: {
        eyebrow: "벤치마크 분석",
        title: "분석 결과를 읽고 reference와 category를 확정",
        subtitle: "실제 benchmark 결과를 읽고 참고 요소와 제작 카테고리를 정한 뒤 intake 단계로 넘어갑니다.",
        footer: "analysis 페이지에서는 benchmark 결과와 category 선택까지만 진행합니다."
    },
    intake: {
        eyebrow: "인풋 입력",
        title: "선택한 카테고리 기준으로 제작 인풋 입력",
        subtitle: "analysis에서 고른 category를 바탕으로 필요한 제작 정보를 입력하고 planning으로 넘깁니다.",
        footer: "intake 제출이 완료되면 planning이 자동으로 이어집니다."
    },
    chat: {
        eyebrow: "기획 작업실",
        title: "기획 각도를 비교하고 브리프를 정제",
        subtitle: "후보 각도를 빠르게 비교하고, 기획 메시지와 브리프 검토를 한 화면에서 처리합니다.",
        footer: "Enter 키로 기획 메시지를 보내고, 브리프는 승인 또는 수정 요청으로 마무리합니다."
    },
    guide: {
        eyebrow: "생성 제어",
        title: "승인된 브리프로 생성하고 산출물을 미리보기",
        subtitle: "생성 설정, 품질 검증, artifact preview를 한 화면에 묶어 운영 콘솔처럼 다룹니다.",
        footer: "artifact preview는 drawer로 열리고, 실제 generation 결과를 그대로 확인합니다."
    }
};

const REFERENCE_DIMENSION_LABELS = {
    structure: "구조",
    edit_style: "편집 리듬",
    subtitle_style: "자막 스타일",
    tone: "톤",
    hook_idea: "훅 아이디어",
    demo_style: "시연 방식",
    overall_feel: "전체 무드"
};

const CATEGORY_LABELS = {
    PRODUCT_PROMOTION: "제품 프로모션",
    REVIEW: "리뷰",
    TUTORIAL: "튜토리얼",
    VLOG: "브이로그",
    PERSONAL_BRANDING: "개인 브랜딩",
    VENUE_PROMOTION: "공간 프로모션",
    ENTERTAINMENT: "엔터테인먼트"
};

const CATEGORY_OPTIONS = Object.keys(CATEGORY_LABELS);
const SUPPORTED_INTAKE_CATEGORIES = ["PRODUCT_PROMOTION"];

const AGENT_TEST_STEP_SEQUENCE = [
    {
        step: "PROJECT_CREATED",
        title: "프로젝트 생성",
        description: "세션, JWT, benchmark 입력 준비"
    },
    {
        step: "BENCHMARK_INPUT",
        title: "벤치마크 입력",
        description: "실제 URL을 제출하고 분석을 시작"
    },
    {
        step: "BENCHMARK_ANALYSIS",
        title: "벤치마크 분석",
        description: "다운로드, 분석, reference 준비"
    },
    {
        step: "REFERENCE_SELECTION",
        title: "참고 요소 선택",
        description: "구조, 편집 스타일, 톤을 결정"
    },
    {
        step: "CATEGORY_SELECTION",
        title: "카테고리 선택",
        description: "현재 backend 지원 카테고리를 확정"
    },
    {
        step: "INTAKE_FORM",
        title: "인풋 작성",
        description: "오퍼, 타겟, CTA, 제약조건을 정리"
    },
    {
        step: "PLANNING",
        title: "기획",
        description: "각도 비교, 기획 메시지, 브리프 검토"
    },
    {
        step: "BRIEF_REVIEW",
        title: "브리프 검토",
        description: "승인 또는 수정 요청"
    },
    {
        step: "GENERATION",
        title: "생성",
        description: "guide, script, artifact를 생성"
    },
    {
        step: "RESULT",
        title: "결과",
        description: "생성 완료와 artifact preview 확인"
    }
];

function renderCurrentPage(initial = false) {
    const page = currentPageName();
    const root = document.querySelector("#agent-test-root") || document.body;
    document.body.dataset.agentPage = page;
    document.body.classList.add("is-ready");
    document.body.classList.remove("is-leaving");
    document.title = "BUKAE AGENT";

    const snapshot = captureRenderSnapshot(root, page, initial);
    agentTestRenderSequence = 0;

    if (page === "unknown") {
        renderFatalError(new Error("알 수 없는 agent-test 경로입니다."));
        return;
    }

    if (page === "hub") {
        renderHubPage(initial);
    } else if (page === "url") {
        renderUrlPage(initial);
    } else if (page === "analysis") {
        renderAnalysisPage(initial);
    } else if (page === "intake") {
        renderIntakePage(initial);
    } else if (page === "chat") {
        renderChatPage(initial);
    } else if (page === "guide") {
        renderGuidePage(initial);
    }

    restoreRenderSnapshot(snapshot);
    agentTestLastRenderedPage = page;
}

function renderFatalError(error) {
    const root = document.querySelector("#agent-test-root") || document.body;
    document.body.dataset.agentPage = "hub";
    document.title = "BUKAE AGENT";
    root.innerHTML = `
        <div class="agent-app">
            ${buildTopbar("hub")}
            <section class="agent-panel reveal" style="--stagger:1; max-width: 960px; margin: 10vh auto 0;">
                <div class="agent-panel__head">
                    <div>
                        <div class="agent-eyebrow">Agent Test Error</div>
                        <h2>테스트 런타임을 불러오지 못했습니다.</h2>
                    </div>
                </div>
                <p class="agent-panel__lead">브라우저에서 실행하는 UI 레이어에서 오류가 발생했습니다. 아래 스택을 확인하고 다시 시도하세요.</p>
                <pre class="agent-code">${escapeHTML(error?.stack || error?.message || String(error))}</pre>
                <div class="agent-actions">
                    <a class="agent-button agent-button--primary" href="/agent-test.html">Hub로 돌아가기</a>
                    <button class="agent-button agent-button--secondary" type="button" onclick="window.location.reload()">새로고침</button>
                </div>
            </section>
        </div>
    `;
}

function renderMissingProjectPage(message) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const page = currentPageName();
    document.body.dataset.agentPage = page;
    document.title = "BUKAE AGENT";
    root.innerHTML = `
        <div class="agent-app">
            ${buildTopbar(page)}
            <section class="agent-panel reveal" style="--stagger:1; max-width: 900px; margin: 12vh auto 0;">
                <div class="agent-panel__head">
                    <div>
                        <div class="agent-eyebrow">Project Required</div>
                        <h2>먼저 project를 생성해야 합니다.</h2>
                    </div>
                    <span class="agent-chip is-warning">project missing</span>
                </div>
                <p class="agent-panel__lead">${escapeHTML(message)}</p>
                <div class="agent-actions">
                    <a class="agent-button agent-button--primary" href="/agent-test-url.html" data-agent-skip-project-id="true">Benchmark 시작</a>
                    <a class="agent-button agent-button--secondary" href="/agent-test.html" data-agent-skip-project-id="true">Hub로 돌아가기</a>
                </div>
            </section>
        </div>
    `;
}

function renderHubPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const currentStep = project?.currentStep || "PROJECT_CREATED";

    root.innerHTML = buildShell("hub", {
        hideHeaderCopy: true,
        processStep: currentStep,
        actionsHTML: ``,
        leftHTML: [
            buildPanel({
                eyebrow: "Session",
                title: "JWT 토큰",
                bodyHTML: `
                    <div class="agent-fieldset">
                        <div class="agent-field">
                            <label class="agent-label" for="agent-jwt-token">JWT 토큰</label>
                            <textarea class="agent-textarea" id="agent-jwt-token" rows="5" placeholder="Bearer 없이 raw JWT를 붙여넣어도 됩니다.">${escapeHTML(state.draft.jwtToken || "")}</textarea>
                            <div class="agent-copy">이 토큰은 이후 모든 실제 API 요청의 Authorization 헤더로 사용됩니다.</div>
                        </div>
                        <div class="agent-actions">
                            <button class="agent-button agent-button--primary" type="button" data-agent-action="project-start-fresh">새 프로젝트 생성</button>
                        </div>
                    </div>
                `
            })
        ].join("")
    });

    bindHubPage(initial);
}

function renderUrlPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const sourceValue = state.draft.sourceUrl || project?.benchmarkUrl || "";
    const reuseCurrentProject = shouldReuseCurrentProject();
    const projectFlowNote = reuseCurrentProject
        ? "아직 benchmark가 없는 새 project를 재사용합니다."
        : project
            ? `현재 project는 ${humanizeStatus(project.status)} 상태라 새 benchmark 제출 시 새 project가 자동 생성됩니다.`
            : "현재 선택된 project가 없어서 제출 시 새 project가 생성됩니다.";
    const projectTitleValue = state.projectId || project?.title || "생성 후 project id 사용";

    root.innerHTML = buildShell("url", {
        hideHeaderCopy: true,
        processStep: project?.currentStep || "PROJECT_CREATED",
        actionsHTML: ``,
        leftHTML: [
            buildPanel({
                eyebrow: "Benchmark URL",
                title: "URL 제출",
                leadHTML: `${escapeHTML(projectFlowNote)} project 제목은 생성 후 project id를 기준으로 표시합니다.`,
                bodyHTML: `
                    <form id="agent-url-form" class="agent-workbench-grid">
                        ${buildFieldSet("Benchmark URL", [
                            buildFieldGroup({
                                id: "agent-project-title-display",
                                label: "프로젝트 제목",
                                value: projectTitleValue,
                                placeholder: "생성 후 project id 사용",
                                disabled: true,
                                span: 2
                            }),
                            buildFieldGroup({
                                id: "agent-source-url",
                                label: "벤치마크 URL",
                                value: sourceValue,
                                placeholder: "https://... 또는 fixture://...",
                                span: 2
                            })
                        ])}
                        <div class="agent-actions" style="grid-column: span 2;">
                            <button class="agent-button agent-button--primary" type="submit">benchmark 제출</button>
                        </div>
                    </form>
                `
            })
        ].join("")
    });

    bindUrlForm(initial);
}

function renderAnalysisPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("benchmark를 테스트하려면 먼저 project를 만들어야 합니다.");
        return;
    }

    if (agentTestArtifactPreview && agentTestArtifactPreview.generationRequestId && state.generation?.generationRequestId && agentTestArtifactPreview.generationRequestId !== state.generation.generationRequestId) {
        agentTestArtifactPreview = null;
    }

    const benchmark = state.benchmark.analysis || {};
    const submission = state.benchmark.submission || {};
    const currentStep = state.project?.currentStep || "BENCHMARK_ANALYSIS";

    root.innerHTML = buildShell("analysis", {
        hideHeaderCopy: true,
        processStep: currentStep,
        actionsHTML: `
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="analysis-refresh">분석 새로고침</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-url.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">URL로 돌아가기</a>
        `,
        leftHTML: [
            buildAnalysisNarrativePanel(benchmark, submission),
            buildSceneDeepDivePanel(benchmark),
            renderReferenceSelectionPanel(),
            renderCategorySelectionPanel(benchmark)
        ].join(""),
        rightHTML: buildAnalysisSignalPanel(benchmark, submission, currentStep),
        footerHTML: `
            <div class="agent-footnote">
                <strong>분석 체크포인트</strong>
                <span>구조, 편집 리듬, 톤, 훅 포인트를 읽고 reference selection을 제출한 뒤, 마지막 단계에서 category를 고르고 intake로 이동합니다.</span>
            </div>
        `
    });

    bindAnalysisForms(initial);
}

function renderIntakePage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("intake를 입력하려면 먼저 project와 category 선택이 필요합니다.");
        return;
    }

    const projectCategory = state.project?.category || "";
    if (!projectCategory) {
        root.innerHTML = buildShell("intake", {
            hideHeaderCopy: true,
            processStep: state.project?.currentStep || "CATEGORY_SELECTION",
            actionsHTML: `
                <a class="agent-button agent-button--primary" href="/agent-test-analysis.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">Analysis로 돌아가기</a>
            `,
            leftHTML: buildPanel({
                eyebrow: "Category Required",
                title: "먼저 analysis에서 category를 선택해야 합니다.",
                leadHTML: "이 페이지는 category 선택 이후의 intake 전용 화면입니다.",
                bodyHTML: `
                    <div class="agent-preview-grid">
                        <article class="agent-preview-card">
                            <strong>현재 단계</strong>
                            <span>${escapeHTML(state.project?.currentStep || "CATEGORY_SELECTION")}</span>
                        </article>
                    </div>
                `
            })
        });
        return;
    }

    const selectedCategory = projectCategory || state.draft.category || DEFAULT_CATEGORY;
    const benchmark = state.benchmark.analysis || {};
    const currentStep = state.project?.currentStep || "INTAKE_FORM";

    root.innerHTML = buildShell("intake", {
        hideHeaderCopy: true,
        processStep: currentStep,
        actionsHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="intake-submit">intake 제출</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-analysis.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">Analysis로 돌아가기</a>
        `,
        leftHTML: renderIntakeWorkspacePanel(selectedCategory, benchmark),
        rightHTML: buildIntakeSignalPanel(selectedCategory, benchmark, currentStep),
        footerHTML: `
            <div class="agent-footnote">
                <strong>입력 체크포인트</strong>
                <span>category는 analysis에서 이미 확정했습니다. 여기서는 제작에 필요한 입력만 정리해서 planning으로 넘깁니다.</span>
            </div>
        `
    });

    bindIntakePage(initial);
}

function renderChatPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("planning을 보려면 먼저 project와 intake가 필요합니다.");
        return;
    }

    const planning = state.planning || {};
    const angles = Array.isArray(planning.candidateAngles) ? planning.candidateAngles : [];
    const selectedIndex = getSelectedAngleIndex();
    const selectedAngle = getSelectedPlanningAngle();
    const messages = Array.isArray(planning.messages) ? planning.messages : [];
    const briefs = Array.isArray(state.briefs) ? state.briefs : [];
    const brief = state.briefDetail || briefs.find((item) => item.briefVersionId === state.project?.activeBriefVersionId) || briefs[0] || null;

    root.innerHTML = buildShell("chat", {
        hideHeaderCopy: true,
        processStep: state.project?.currentStep || "PLANNING",
        actionsHTML: ``,
        leftHTML: buildPlanningConversationPanel({
            planning,
            angles,
            selectedIndex,
            selectedAngle,
            messages,
            brief,
            briefs,
        })
    });

    bindChatForms(initial);
}

function renderGuidePage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("generation을 테스트하려면 먼저 project와 brief가 필요합니다.");
        return;
    }

    if (agentTestArtifactPreview && agentTestArtifactPreview.generationRequestId && state.generation?.generationRequestId && agentTestArtifactPreview.generationRequestId !== state.generation.generationRequestId) {
        agentTestArtifactPreview = null;
    }

    const guide = state.generation || {};
    const guidePreview = guide.guidePreview || {};
    const selectedArtifactType = guide.selectedArtifactType || "GUIDE_JSON";
    const currentStep = state.project?.currentStep || "GENERATION";
    const artifacts = Array.isArray(guide.artifacts) ? guide.artifacts : [];

    root.innerHTML = buildShell("guide", {
        title: AGENT_TEST_PAGE_META.guide.title,
        processStep: currentStep,
        processFooter: "생성 완료 후에는 필요한 artifact만 골라 내용을 검토하면 됩니다.",
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.guide.subtitle)}</span>
            <span class="agent-inline-meta">
                <span class="agent-chip ${guide.generationStatus === "COMPLETED" ? "is-success" : "is-neutral"}">${escapeHTML(guide.generationStatus || "READY")}</span>
                <span class="agent-chip" data-agent-role="artifact-chip">${escapeHTML(selectedArtifactType)}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-create">생성 실행</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">Planning으로 돌아가기</a>
        `,
        summaryItems: [
            { title: "generation status", value: guide.generationStatus || "READY" },
            { title: "brief version", value: state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "없음" },
            { title: "variant count", value: String(state.draft.variantCount || "1") },
            { title: "artifact type", value: selectedArtifactType }
        ],
        leftHTML: [
            buildPanel({
                eyebrow: "Generation Control",
                title: "생성 요청",
                leadHTML: "필수 생성 설정만 노출해서 한 번에 실행할 수 있게 정리했습니다.",
                metaHTML: `<span class="agent-chip ${guide.generationStatus === "COMPLETED" ? "is-success" : "is-neutral"}">${escapeHTML(guide.generationStatus || "READY")}</span>`,
                bodyHTML: `
                    <form id="agent-generation-form" class="agent-workbench-grid">
                        ${buildFieldSet("기본 설정", [
                            buildFieldGroup({
                                id: "agent-generation-brief-id",
                                label: "briefVersionId",
                                value: state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "",
                                placeholder: "승인된 briefVersionId",
                                span: 2
                            }),
                            buildFieldGroup({
                                id: "agent-generation-mode",
                                label: "generation mode",
                                value: state.draft.generationMode || "single",
                                placeholder: "single"
                            }),
                            buildFieldGroup({
                                id: "agent-generation-variant-count",
                                label: "variant count",
                                value: state.draft.variantCount || "1",
                                placeholder: "1",
                                type: "number"
                            }),
                            buildFieldGroup({
                                id: "agent-generation-artifact-type",
                                label: "artifact fetch",
                                value: selectedArtifactType,
                                type: "select",
                                options: ARTIFACT_TYPES.map((type) => ({ value: type, label: type }))
                            })
                        ])}
                        <div class="agent-actions" style="grid-column: span 2;">
                            <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-create">생성 실행</button>
                            <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
                        </div>
                    </form>
                `
            }),
            buildGuideSummaryPanel(guide, guidePreview),
            buildArtifactManifestPanel(artifacts),
            buildGuidePreviewDrawer()
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Generation Snapshot",
                title: "현재 상태",
                leadHTML: "생성 요청과 현재 진행 상태만 짧게 확인합니다.",
                bodyHTML: buildStatGrid([
                    { title: "generation status", value: guide.generationStatus || "READY" },
                    { title: "generation request id", value: guide.generationRequestId || "없음" },
                    { title: "brief version", value: guide.briefVersionId || state.draft.generationBriefVersionId || "없음" },
                    { title: "variant count", value: String(guide.variantCount || state.draft.variantCount || "1") },
                    { title: "artifact type", value: selectedArtifactType },
                    { title: "current step", value: humanizeStep(currentStep) }
                ]),
                footerHTML: `<span class="agent-chip ${guide.generationStatus === "COMPLETED" ? "is-success" : "is-warning"}">${escapeHTML(guide.generationStatus === "COMPLETED" ? "생성 완료" : "생성 대기")}</span>`
            }),
            buildQualitySurfacePanel()
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>Artifact preview</strong>
                <span>preview 버튼을 누르면 JSON/text 산출물이 drawer로 열리고, alert 대신 읽기 좋은 패널로 확인할 수 있습니다.</span>
            </div>
        `
    });

    bindGenerationForms(initial);
    bindGuidePreviewDrawer();
}

function buildShell(page, options) {
    const meta = AGENT_TEST_PAGE_META[page] || AGENT_TEST_PAGE_META.hub;
    const errorBannerHTML = state.error ? buildErrorBanner(state.error) : "";
    const hasHeaderCopy = !options.hideHeaderCopy && Boolean(options.title || meta.title || options.subtitleHTML || meta.subtitle);
    const rightHTML = options.rightHTML || "";
    const hasRightColumn = rightHTML.trim().length > 0;
    return `
        <div class="agent-app" data-agent-shell="${escapeAttribute(page)}">
            ${buildTopbar(page)}
            ${errorBannerHTML}
            <section class="agent-page-header reveal ${hasHeaderCopy ? "" : "agent-page-header--compact"}" style="--stagger:1;">
                ${hasHeaderCopy ? `
                    <div class="agent-page-header__copy">
                        <div class="agent-eyebrow">${escapeHTML(meta.eyebrow)}</div>
                        <h1>${escapeHTML(options.title || meta.title)}</h1>
                        ${(options.subtitleHTML || meta.subtitle) ? `<p>${options.subtitleHTML || escapeHTML(meta.subtitle)}</p>` : ""}
                    </div>
                ` : ""}
                <div class="agent-actions">${options.actionsHTML || ""}</div>
            </section>
            ${Array.isArray(options.summaryItems) && options.summaryItems.length ? `
                <section class="agent-page-summary reveal" style="--stagger:2;">
                    ${buildStatGrid(options.summaryItems)}
                </section>
            ` : ""}
            <section class="agent-layout ${hasRightColumn ? "" : "agent-layout--single"}">
                <div class="agent-column">
                    ${options.leftHTML || ""}
                </div>
                ${hasRightColumn ? `
                    <aside class="agent-column">
                        ${rightHTML}
                    </aside>
                ` : ""}
            </section>
            ${options.footerHTML ? `<footer class="agent-footer reveal" style="--stagger:${agentTestRenderSequence++};">${options.footerHTML}</footer>` : ""}
            ${buildProcessModal(page, options.processStep || state.project?.currentStep || "PROJECT_CREATED", options.processFooter || meta.footer)}
        </div>
    `;
}

function buildTopbar(page) {
    const project = state.project;
    const statusLabel = project ? humanizeStatus(project.status) : "새 세션";
    const stepLabel = project ? humanizeStep(project.currentStep || "PROJECT_CREATED") : "프로젝트 없음";
    const tokenLabel = normalizeJwtToken(state.draft.jwtToken) ? "JWT 설정됨" : "JWT 미설정";
    const projectLabel = state.projectId ? `project ${shortId(state.projectId)}` : "새 세션";
    const showStatusRow = page !== "hub";

    return `
        <header class="agent-topbar reveal" style="--stagger:0;">
            <div class="agent-brand">
                <div class="agent-brand__copy">
                    <strong>BUKAE Agent Test</strong>
                    <span>${escapeHTML(AGENT_TEST_PAGE_META[page]?.eyebrow || "실제 backend 상태를 검증하는 운영 콘솔")}</span>
                </div>
            </div>
            <div class="agent-topbar__meta">
                ${showStatusRow ? `
                    <div class="agent-status-row">
                        <span class="agent-chip ${project ? "is-success" : "is-neutral"}" data-agent-role="project-chip">${escapeHTML(projectLabel)}</span>
                        <span class="agent-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(statusLabel)}</span>
                        <span class="agent-chip">${escapeHTML(stepLabel)}</span>
                        <span class="agent-chip ${normalizeJwtToken(state.draft.jwtToken) ? "is-success" : "is-warning"}" data-agent-role="jwt-chip">${escapeHTML(tokenLabel)}</span>
                    </div>
                ` : ""}
                <div class="agent-action-row">
                    <button class="agent-chip agent-chip--toggle" type="button" data-agent-action="process-open">Process</button>
                </div>
                <nav class="agent-nav" aria-label="Agent test pages">
                    ${AGENT_TEST_PAGE_FLOW.map((item) => `
                        <a class="agent-nav__pill ${item.page === page ? "is-active" : ""}" href="${escapeAttribute(pageHref(item.path))}" ${item.page === page ? 'aria-current="page"' : ""} title="${escapeAttribute(item.hint)}">
                            ${escapeHTML(item.label)}
                        </a>
                    `).join("")}
                </nav>
            </div>
        </header>
    `;
}

function buildPanel({ eyebrow = "", title = "", leadHTML = "", metaHTML = "", bodyHTML = "", footerHTML = "", className = "" }) {
    return `
        <section class="agent-panel reveal ${className}" style="--stagger:${agentTestRenderSequence++};">
            <div class="agent-panel__head">
                <div>
                    ${eyebrow ? `<div class="agent-eyebrow">${escapeHTML(eyebrow)}</div>` : ""}
                    <h2>${escapeHTML(title)}</h2>
                </div>
                ${metaHTML ? `<div class="agent-panel__meta">${metaHTML}</div>` : ""}
            </div>
            ${leadHTML ? `<p class="agent-panel__lead">${leadHTML}</p>` : ""}
            ${bodyHTML}
            ${footerHTML ? `<div class="agent-inline-meta">${footerHTML}</div>` : ""}
        </section>
    `;
}

function buildProcessModal(page, currentStep, footerText = "") {
    const meta = AGENT_TEST_PAGE_META[page] || AGENT_TEST_PAGE_META.hub;
    return `
        <div class="agent-process-modal" data-agent-role="process-modal" aria-hidden="true">
            <button class="agent-process-modal__backdrop" type="button" data-agent-action="process-close" aria-label="프로세스 창 닫기"></button>
            <section class="agent-process-modal__dialog" role="dialog" aria-modal="true" aria-label="Process">
                <div class="agent-process-modal__head">
                    <div>
                        <div class="agent-eyebrow">Process</div>
                        <strong>${escapeHTML(meta.eyebrow)} 흐름</strong>
                        <p>${escapeHTML(footerText || meta.footer || "현재 단계와 전체 흐름을 확인합니다.")}</p>
                    </div>
                    <button class="agent-button agent-button--ghost" type="button" data-agent-action="process-close">닫기</button>
                </div>
                <div class="agent-process-modal__body">
                    ${buildStepRail(currentStep)}
                </div>
            </section>
        </div>
    `;
}

function buildStatGrid(items) {
    return `
        <div class="agent-summary-grid">
            ${items.map((item, index) => `
                <article class="agent-stat reveal" style="--stagger:${index};">
                    <strong>${escapeHTML(item.title)}</strong>
                    <span>${escapeHTML(item.value || "없음")}</span>
                </article>
            `).join("")}
        </div>
    `;
}

function buildStepRail(currentStep) {
    const activeIndex = getStepIndex(currentStep);
    return `
        <div class="agent-step-rail">
            ${AGENT_TEST_STEP_SEQUENCE.map((item, index) => `
                <article class="agent-step ${index < activeIndex ? "is-complete" : ""} ${index === activeIndex ? "is-active" : ""}">
                    <div class="agent-step__index">${index + 1}</div>
                    <div>
                        <strong>${escapeHTML(item.title)}</strong>
                        <span>${escapeHTML(item.description)}</span>
                    </div>
                </article>
            `).join("")}
        </div>
    `;
}

function buildTimelineList(items) {
    return `
        <div class="agent-timeline">
            ${items.map((item) => renderTimelineItem(item)).join("")}
        </div>
    `;
}

function renderTimelineItem(item) {
    return `
        <article class="agent-timeline-item">
            <strong>${escapeHTML(item.eventType || "event")}</strong>
            <span>${escapeHTML(item.eventSummary || item.summary || "")}</span>
            <div class="agent-inline-meta">
                <span class="agent-chip is-neutral">${escapeHTML(formatDateTime(item.createdAt) || "")}</span>
            </div>
            ${item.payload && Object.keys(item.payload).length ? `<div class="agent-copy">${escapeHTML(renderCompactObject(item.payload))}</div>` : ""}
        </article>
    `;
}

function buildEmptyState(message) {
    return `<div class="agent-empty-state">${escapeHTML(message)}</div>`;
}

function buildFieldSet(title, fieldGroups) {
    return `
        <section class="agent-fieldset">
            <div class="agent-fieldset__title">${escapeHTML(title)}</div>
            <div class="agent-field-grid">
                ${fieldGroups.join("")}
            </div>
        </section>
    `;
}

function buildFieldGroup({ id, label, value = "", placeholder = "", type = "text", rows = 3, span = 1, help = "", options = [], disabled = false }) {
    const spanStyle = span === 2 ? ' style="grid-column: span 2;"' : "";
    const disabledAttr = disabled ? " disabled" : "";
    let controlHTML = "";
    if (type === "textarea") {
        controlHTML = `<textarea class="agent-textarea" id="${escapeAttribute(id)}" rows="${rows}" placeholder="${escapeAttribute(placeholder || label)}"${disabledAttr}>${escapeHTML(value)}</textarea>`;
    } else if (type === "select") {
        controlHTML = `
            <select class="agent-select" id="${escapeAttribute(id)}"${disabledAttr}>
                ${options.map((option) => `<option value="${escapeAttribute(option.value)}" ${String(option.value) === String(value) ? "selected" : ""}>${escapeHTML(option.label)}</option>`).join("")}
            </select>
        `;
    } else {
        controlHTML = `<input class="agent-input" id="${escapeAttribute(id)}" type="${escapeAttribute(type)}" value="${escapeAttribute(value)}" placeholder="${escapeAttribute(placeholder || label)}"${disabledAttr}>`;
    }

    return `
        <div class="agent-field"${spanStyle}>
            <label class="agent-label" for="${escapeAttribute(id)}">${escapeHTML(label)}</label>
            ${controlHTML}
            ${help ? `<div class="agent-copy">${help}</div>` : ""}
        </div>
    `;
}

function buildErrorBanner(error) {
    return `
        <section class="agent-panel reveal" style="--stagger:2;">
            <div class="agent-panel__head">
                <div>
                    <div class="agent-eyebrow">Last Error</div>
                    <h2>최근 요청에서 오류가 발생했습니다.</h2>
                </div>
                <span class="agent-chip is-danger">error</span>
            </div>
            <p class="agent-panel__lead">${escapeHTML(String(error || "알 수 없는 오류"))}</p>
        </section>
    `;
}

function buildGuideSummaryPanel(guide, guidePreview) {
    const scenes = guidePreview.scenes || guidePreview.scene_cards || [];
    const scripts = guidePreview.scripts || guidePreview.script_blocks || [];
    const checklist = guidePreview.checklist || guidePreview.checklist_items || [];
    const cards = [
        {
            title: "메인 훅",
            value: guessObjectTitle(guidePreview, ["hook", "hook_summary", "opening_hook", "title"]) || guide.guideUrl || "—"
        },
        {
            title: "scene blocks",
            value: String(Array.isArray(scenes) ? scenes.length : 0)
        },
        {
            title: "script blocks",
            value: String(Array.isArray(scripts) ? scripts.length : 0)
        },
        {
            title: "checklist",
            value: String(Array.isArray(checklist) ? checklist.length : 0)
        }
    ];

    return buildPanel({
        eyebrow: "Guide Preview",
        title: "생성 결과 미리보기",
        leadHTML: "긴 덤프 대신 생성 결과의 핵심 윤곽만 먼저 보여줍니다.",
        bodyHTML: `
            <div class="agent-preview-grid">
                ${cards.slice(0, 4).map((item) => `
                    <article class="agent-preview-card">
                        <strong>${escapeHTML(item.title)}</strong>
                        <span>${escapeHTML(item.value || "없음")}</span>
                    </article>
                `).join("")}
            </div>
            ${buildGuidePreviewSections(guidePreview)}
        `
    });
}

function buildGuidePreviewSections(guidePreview) {
    const sceneSource = guidePreview.scenes || guidePreview.scene_cards || [];
    const scriptSource = guidePreview.scripts || guidePreview.script_blocks || [];
    const checklistSource = guidePreview.checklist || guidePreview.checklist_items || [];

    return `
        <div class="agent-workbench-grid" style="margin-top: 16px;">
            ${buildPreviewGroup("Scenes", normalizeCardItems(sceneSource))}
            ${buildPreviewGroup("Scripts", normalizeCardItems(scriptSource))}
            ${buildPreviewGroup("Checklist", normalizeCardItems(checklistSource))}
        </div>
    `;
}

function buildPreviewGroup(title, items) {
    return `
        <section class="agent-workbench-card">
            <h3>${escapeHTML(title)}</h3>
            ${items.length ? `
                <div class="agent-preview-grid">
                    ${items.slice(0, 6).map((item) => `
                        <article class="agent-preview-card">
                            <strong>${escapeHTML(item.title)}</strong>
                            <span>${escapeHTML(item.value || "없음")}</span>
                            ${Array.isArray(item.bullets) && item.bullets.length ? `<pre class="agent-preview-code">${escapeHTML(item.bullets.join("\n"))}</pre>` : ""}
                        </article>
                    `).join("")}
                </div>
            ` : buildEmptyState("데이터가 아직 없습니다.")}
        </section>
    `;
}

function buildPlanningConversationPanel({ planning, angles, selectedIndex, selectedAngle, messages, brief, briefs }) {
    const assistantSummary = planning.latestSummary || selectedAngle?.summary || "기획 방향을 고르는 단계입니다. 아래 제안들을 비교한 뒤 메시지로 바로 수정 요청을 보낼 수 있습니다.";
    const briefCount = Array.isArray(briefs) ? briefs.length : 0;
    const transcriptMessages = getVisiblePlanningMessages(messages);

    return `
        <section class="agent-panel reveal agent-panel--planning" style="--stagger:${agentTestRenderSequence++};">
            <div class="agent-panel__head">
                <div>
                    <div class="agent-eyebrow">기획</div>
                    <h2>기획 대화</h2>
                </div>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(humanizeStatus(planning.planningStatus || "PENDING"))}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(angles.length ? `기획 각도 ${angles.length}개` : "기획 각도 없음")}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(briefCount ? `브리프 ${briefCount}개` : "브리프 없음")}</span>
                </div>
            </div>
            <div class="agent-planning-layout">
                <div class="agent-planning-main">
                    <section class="agent-planning-section agent-planning-summary">
                        <div class="agent-planning-section__head">
                            <strong>현재 기획 요약</strong>
                            <span>${escapeHTML(humanizeStatus(planning.planningStatus || "PENDING"))}</span>
                        </div>
                        <p>${escapeHTML(assistantSummary)}</p>
                    </section>

                    <section class="agent-planning-section agent-planning-transcript">
                        <div class="agent-planning-section__head">
                            <strong>대화 기록</strong>
                            <span>${escapeHTML(transcriptMessages.length ? `${transcriptMessages.length}개 메시지` : "대화 대기")}</span>
                        </div>
                        ${transcriptMessages.length
                            ? buildTranscriptList(transcriptMessages)
                            : buildEmptyState("아직 대화 메시지가 없습니다. 아래에서 바로 기획 피드백을 보낼 수 있습니다.")}
                    </section>

                    <section class="agent-planning-section agent-planning-composer">
                        <div class="agent-planning-section__head">
                            <strong>기획 피드백 보내기</strong>
                            <span>Enter 전송 · Shift+Enter 줄바꿈</span>
                        </div>
                        <div class="agent-field">
                            <label class="agent-label" for="agent-planning-message">메시지</label>
                            <textarea class="agent-textarea" id="agent-planning-message" rows="6" placeholder="기획 방향을 더 공격적으로 바꿔줘">${escapeHTML(state.draft.planningMessage || "")}</textarea>
                        </div>
                        <article class="agent-preview-card agent-planning-live-reply">
                            <strong>미리 보는 응답 방향</strong>
                            <span id="agent-planning-live-reply">${escapeHTML(buildPlanningReplyText(selectedAngle, state.draft.planningMessage || ""))}</span>
                        </article>
                        <div class="agent-actions">
                            <button class="agent-button agent-button--primary" type="button" data-agent-action="planning-submit-message">메시지 보내기</button>
                            <button class="agent-button agent-button--secondary" type="button" data-agent-action="planning-refresh-options">기획 각도 다시 받기</button>
                        </div>
                    </section>
                </div>

                <aside class="agent-planning-side">
                    <section class="agent-planning-section">
                        <div class="agent-planning-section__head">
                            <strong>기획 각도</strong>
                            <span>${escapeHTML(angles.length ? `${selectedIndex + 1}번 선택` : "선택 없음")}</span>
                        </div>
                        ${angles.length ? buildAngleGrid(angles, selectedIndex) : buildEmptyState("아직 기획 각도가 없습니다.")}
                        ${buildPlanningAngleDetail(selectedAngle, selectedIndex)}
                    </section>

                    <section class="agent-planning-section">
                        <div class="agent-planning-section__head">
                            <strong>브리프 검토</strong>
                            <span>${escapeHTML(briefCount ? `${briefCount}개 버전` : "브리프 없음")}</span>
                        </div>
                        ${buildPlanningBriefSection(brief, briefs)}
                    </section>
                </aside>
            </div>
        </section>
    `;
}

function buildPlanningBriefSection(selectedBrief, briefs) {
    const listHTML = Array.isArray(briefs) && briefs.length
        ? briefs.map((item) => {
            const active = selectedBrief?.briefVersionId === item.briefVersionId;
            return `
                <button type="button" class="agent-angle-card ${active ? "is-active" : ""}" data-brief-id="${escapeAttribute(item.briefVersionId)}" aria-pressed="${active ? "true" : "false"}">
                    <div class="agent-angle-card__top">
                        <div class="agent-angle-card__index">${escapeHTML(String(item.versionNumber || "?"))}</div>
                        <span class="agent-chip ${active ? "is-success" : "is-neutral"}">${escapeHTML(active ? "선택됨" : "브리프")}</span>
                    </div>
                    <strong>${escapeHTML(item.title || `브리프 ${item.versionNumber || ""}`)}</strong>
                    <p>${escapeHTML(item.summary || item.briefSummary || item.status || "요약 없음")}</p>
                </button>
            `;
        }).join("")
        : buildEmptyState("아직 브리프가 없습니다.");

    const briefDetail = selectedBrief
        ? `
            <div class="agent-brief-detail">
                <div class="agent-preview-grid">
                    ${[
                        { title: "브리프 제목", value: selectedBrief.title || "없음" },
                        { title: "상태", value: humanizeStatus(selectedBrief.status || "") || "없음" },
                        { title: "브리프 본문", value: summarizeObjectShape(selectedBrief.projectBrief) },
                        { title: "적용 규칙", value: summarizeObjectShape(selectedBrief.adaptationRules) },
                        { title: "리스크 리포트", value: summarizeObjectShape(selectedBrief.riskReport) }
                    ].map((item) => `
                        <article class="agent-preview-card">
                            <strong>${escapeHTML(item.title)}</strong>
                            <span>${escapeHTML(item.value || "없음")}</span>
                        </article>
                    `).join("")}
                </div>
                <div class="agent-fieldset" style="margin-top: 12px;">
                    <div class="agent-fieldset__title">수정 메모</div>
                    <div class="agent-field">
                        <label class="agent-label" for="agent-brief-revision-note">수정 요청 메모</label>
                        <textarea class="agent-textarea" id="agent-brief-revision-note" rows="3" placeholder="CTA를 더 직접적으로 바꿔줘">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
                    </div>
                </div>
                <div class="agent-actions">
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="brief-approve">브리프 승인</button>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise">브리프 수정 요청</button>
                </div>
            </div>
        `
        : buildEmptyState("선택된 브리프가 없습니다.");

    return `
        <div class="agent-chat-brief">
            <div class="agent-angle-grid">${listHTML}</div>
            ${briefDetail}
        </div>
    `;
}

function buildQualitySurfacePanel() {
    const planningSurface = state.planning?.planningArtifacts || {};
    const generationReview = state.generation?.generationQualityReview || {};
    const variantBundle = state.generation?.variantBundle || state.generation?.guidePreview?.variant_bundle || {};
    const productionSurface = state.generation?.guidePreview?.production_surface || state.generation?.guidePreview?.productionSurface || {};
    const auditReport = state.generation?.guidePreview?.output_audit_report || state.generation?.guidePreview?.outputAuditReport || {};

    return buildPanel({
        eyebrow: "Quality Surface",
        title: "품질 체크",
        leadHTML: "QA에 필요한 핵심 항목만 요약합니다.",
        bodyHTML: buildStatGrid([
            { title: "planning artifacts", value: summarizeObjectShape(planningSurface) },
            { title: "quality review", value: summarizeObjectShape(generationReview) },
            { title: "variant bundle", value: summarizeVariantBundle(variantBundle) },
            { title: "production surface", value: summarizeObjectShape(productionSurface) },
            { title: "audit report", value: summarizeObjectShape(auditReport) }
        ]),
        footerHTML: `<span class="agent-chip is-neutral">필요 시 artifact preview에서 원문 확인</span>`
    });
}

function buildArtifactManifestPanel(artifacts) {
    const listHTML = artifacts.length
        ? artifacts.map((artifact) => `
            <article class="agent-selection-card">
                <strong>${escapeHTML(artifact.artifactType || "artifact")}</strong>
                <p>${escapeHTML(artifact.publicUrl || artifact.storageKey || "—")}</p>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(artifact.contentChecksum || "")}</span>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="${escapeAttribute(artifact.artifactType || "GUIDE_JSON")}">미리보기</button>
                </div>
            </article>
        `).join("")
        : buildEmptyState("아직 artifact가 없습니다.");

    return buildPanel({
        eyebrow: "Artifacts",
        title: "산출물 목록",
        leadHTML: "실제로 확인할 산출물만 선택해서 미리봅니다.",
        bodyHTML: `<div class="agent-preview-grid">${listHTML}</div>`
    });
}

function buildBriefReviewPanel(selectedBrief, briefs) {
    const listHTML = briefs.length
        ? briefs.map((brief) => {
            const active = brief.briefVersionId === state.draft.generationBriefVersionId || brief.briefVersionId === selectedBrief?.briefVersionId;
            return `
                <button type="button" class="agent-selection-card ${active ? "is-active" : ""}" data-brief-id="${escapeAttribute(brief.briefVersionId)}">
                    <strong>v${escapeHTML(String(brief.versionNo || 0))} · ${escapeHTML(brief.status || "")}</strong>
                    <p>${escapeHTML(brief.title || brief.planningSummary || "brief")}</p>
                </button>
            `;
        }).join("")
        : buildEmptyState("아직 brief가 없습니다.");

    const briefDetail = selectedBrief
        ? `
            <article class="agent-preview-card">
                <strong>${escapeHTML(selectedBrief.title || `brief v${selectedBrief.versionNo || ""}`)}</strong>
                <span>${escapeHTML(selectedBrief.planningSummary || "")}</span>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">status: ${escapeHTML(selectedBrief.status || "")}</span>
                    <span class="agent-chip is-neutral">version: ${escapeHTML(String(selectedBrief.versionNo || ""))}</span>
                </div>
                <div class="agent-preview-grid">
                    ${[
                        { title: "project brief", value: summarizeObjectShape(selectedBrief.projectBrief) },
                        { title: "adaptation rules", value: summarizeObjectShape(selectedBrief.adaptationRules) },
                        { title: "risk report", value: summarizeObjectShape(selectedBrief.riskReport) }
                    ].map((item) => `
                        <article class="agent-preview-card">
                            <strong>${escapeHTML(item.title)}</strong>
                            <span>${escapeHTML(item.value || "없음")}</span>
                        </article>
                    `).join("")}
                </div>
            </article>
        `
        : buildEmptyState("선택된 brief가 없습니다.");

    return buildPanel({
        eyebrow: "Brief Review",
        title: "브리프 검토",
        leadHTML: "planning 결과로 만들어진 brief를 승인하거나 수정 요청할 수 있습니다.",
        bodyHTML: `
            <div class="agent-workbench-grid">
                <div class="agent-workbench-card">
                    <h3>Brief list</h3>
                    <div class="agent-preview-grid">${listHTML}</div>
                </div>
                <div class="agent-workbench-card">
                    <h3>Selected brief</h3>
                    ${briefDetail}
                </div>
                <div class="agent-fieldset" style="grid-column: span 2;">
                    <div class="agent-fieldset__title">Revision note</div>
                    <div class="agent-field">
                        <label class="agent-label" for="agent-brief-revision-note">수정 요청 메모</label>
                        <textarea class="agent-textarea" id="agent-brief-revision-note" rows="3" placeholder="CTA를 더 직접적으로 바꿔줘">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
                    </div>
                </div>
            </div>
        `,
        footerHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="brief-approve">brief 승인</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise">브리프 수정 요청</button>
        `
    });
}

function buildAnalysisDetailGrid(benchmark) {
    const adaptable = compactList(benchmark.adaptableElements || benchmark.benchmarkDna?.adaptable_elements || []);
    const forbidden = compactList(benchmark.doNotCopyElements || benchmark.riskReport?.do_not_copy_elements || []);
    const risks = compactList(benchmark.riskReport || {});

    return buildStatGrid([
        { title: "adaptable", value: adaptable || "없음" },
        { title: "do not copy", value: forbidden || "없음" },
        { title: "risk summary", value: risks || "없음" },
        { title: "dna snapshot", value: summarizeObjectShape(benchmark.benchmarkDna || {}) }
    ]);
}

function getBenchmarkBreakdown(benchmark) {
    return benchmark?.analysisRawPayload?.benchmark_breakdown || {};
}

function getBenchmarkOverview(benchmark) {
    return getBenchmarkBreakdown(benchmark)?.overview || {};
}

function getBenchmarkScenes(benchmark) {
    const breakdown = getBenchmarkBreakdown(benchmark);
    return Array.isArray(breakdown?.scenes) ? breakdown.scenes : [];
}

function getBenchmarkSceneEvidence(benchmark) {
    const breakdown = getBenchmarkBreakdown(benchmark);
    return Array.isArray(breakdown?.scene_evidence) ? breakdown.scene_evidence : [];
}

function getDeepDiveAnalysis(benchmark) {
    return benchmark?.analysisRawPayload?.deep_dive_analysis || null;
}

function getBenchmarkPairedScenes(benchmark) {
    const scenes = getBenchmarkScenes(benchmark);
    const evidence = getBenchmarkSceneEvidence(benchmark);
    return scenes.map((scene, index) => ({
        scene,
        evidence: evidence[index] || null,
    }));
}

function buildAnalysisNarrativePanel(benchmark, submission) {
    const overview = getBenchmarkOverview(benchmark);
    const pairs = getBenchmarkPairedScenes(benchmark);
    const deepDive = getDeepDiveAnalysis(benchmark);
    const finalDeepDive = deepDive?.final_deep_dive || {};
    const intrinsic = deepDive?.intrinsic_analysis || {};
    const trendOverlay = deepDive?.trend_overlay || {};
    const targetAudienceText = intrinsic.target_audience_profile || buildAudienceProfileText(benchmark, overview);
    const viralPointText = intrinsic.viral_point_breakdown || buildViralNarrativeText(benchmark, overview, pairs);
    const hasDeepDive = Boolean(
        finalDeepDive.analysis_summary_long
        || intrinsic.hook_breakdown
        || intrinsic.plot_breakdown
        || intrinsic.editing_breakdown
        || intrinsic.target_audience_profile
        || intrinsic.viral_point_breakdown
        || intrinsic.audience_and_viral_breakdown
    );

    return buildPanel({
        eyebrow: "Analysis Summary",
        title: "영상 분석 결과",
        bodyHTML: `
            ${buildNarrativeSection("영상 개요", finalDeepDive.analysis_summary_long || intrinsic.analysis_summary_long || buildOverviewNarrativeText(benchmark, submission, overview, pairs))}
            ${buildNarrativeSection("⏱️ 첫 3초 시선 강탈 전략 (Hook)", intrinsic.hook_breakdown || buildHookNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("📖 스토리 전개 구성 (Plot)", intrinsic.plot_breakdown || buildPlotNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("✂️ 편집 및 연출 포인트 (Editing)", intrinsic.editing_breakdown || buildEditingNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("🎯 핵심 타겟층", targetAudienceText)}
            ${buildNarrativeSection("🔥 바이럴 포인트", viralPointText)}
            ${buildNarrativeSection("🌐 현재 트렌드 맥락", trendOverlay.trend_summary || "")}
            ${buildNarrativeSection("📌 포맷/훅 트렌드", joinNarrativeParts([trendOverlay.format_context, trendOverlay.hook_trend_context]))}
            ${buildNarrativeSection("🧩 편집/CTA 트렌드", joinNarrativeParts([trendOverlay.editing_trend_context, trendOverlay.cta_trend_context, trendOverlay.audience_trend_context]))}
        `,
        footerHTML: `
            <span class="agent-chip ${benchmark.readyForReferenceSelection ? "is-success" : "is-warning"}">${escapeHTML(benchmark.readyForReferenceSelection ? "reference selection 가능" : "analysis 진행 중")}</span>
            <span class="agent-chip is-neutral">${escapeHTML(benchmark.analysisVersion || "analysis version 없음")}</span>
            ${hasDeepDive ? `<span class="agent-chip ${deepDive?.status === "FAILED" ? "is-warning" : "is-success"}">${escapeHTML(deepDive?.status || "deep dive")}</span>` : ""}
            ${deepDive?.cache_status ? `<span class="agent-chip is-neutral">${escapeHTML(`cache ${deepDive.cache_status}`)}</span>` : ""}
        `
    });
}

function buildSceneDeepDivePanel(benchmark) {
    const overview = getBenchmarkOverview(benchmark);
    const pairs = getBenchmarkPairedScenes(benchmark);
    const scenes = pairs.map(({ scene }) => scene);
    const deepDive = getDeepDiveAnalysis(benchmark);
    const finalDeepDive = deepDive?.final_deep_dive || {};
    const intrinsic = deepDive?.intrinsic_analysis || {};
    const grounding = deepDive?.grounding || {};
    const viralElements = Array.isArray(overview.viral_elements) ? overview.viral_elements : [];
    const detectedElements = Array.isArray(overview.detected_elements) ? overview.detected_elements : [];
    const targetAudienceText = intrinsic.target_audience_profile || buildAudienceProfileText(benchmark, overview);
    const viralPointText = intrinsic.viral_point_breakdown || buildViralNarrativeText(benchmark, overview, pairs);

    return buildPanel({
        eyebrow: "Benchmark Deep Dive",
        title: "벤치마크 딥다이브 : 핵심 요약",
        bodyHTML: `
            ${buildNarrativeSection("핵심 요약", finalDeepDive.benchmark_deep_dive_long || buildDeepDiveSummaryText(benchmark, overview, pairs))}
            ${buildNarrativeSection("초반 훅 전략", intrinsic.hook_breakdown || buildHookNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("스토리 구조", intrinsic.plot_breakdown || buildDetailedPlotNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("편집 스타일", intrinsic.editing_breakdown || buildEditingNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("비주얼 톤", buildVisualToneNarrativeText(benchmark, overview, pairs))}
            ${buildNarrativeSection("예상 타겟층", targetAudienceText)}
            ${buildNarrativeSection("바이럴 포인트", viralPointText)}
            ${buildBulletSection("바이럴 요소", viralElements.length ? viralElements : summarizeRecurringPhrases(pairs))}
            ${buildBulletSection("반복 요소", detectedElements.length ? detectedElements : summarizeDetectedHooks(pairs))}
            ${buildBulletSection("우리 영상에 가져올 점", finalDeepDive.applied_takeaways || [])}
            ${buildGroundingSourceSection(grounding.sources, grounding.grounded_claims, deepDive)}
            ${scenes.length ? `<div class="agent-inline-meta"><span class="agent-chip is-neutral">${escapeHTML(`씬 ${scenes.length}개 분석됨`)}</span></div>` : ""}
        `
    });
}

function buildGroundingSourceSection(sources, claims, deepDive) {
    const normalized = Array.isArray(sources) ? sources : [];
    const normalizedClaims = Array.isArray(claims) ? claims : [];
    const status = String(deepDive?.status || "").trim();
    if (!normalized.length && !normalizedClaims.length && !status) {
        return "";
    }
    return `
        <section class="agent-narrative-section">
            <h3>Grounding sources</h3>
            ${status === "FAILED" ? `<p>${escapeHTML("Grounding은 실패했고, 지금 화면은 intrinsic evidence 기반 fallback 분석을 보여주고 있습니다.")}</p>` : ""}
            ${normalized.length ? `
                <ul class="agent-bullet-list">
                    ${normalized.slice(0, 5).map((source) => `
                        <li>
                            <a href="${escapeAttribute(source.url || "#")}" target="_blank" rel="noreferrer">${escapeHTML(source.title || source.url || "source")}</a>
                            ${escapeHTML(` · ${source.publisher || "publisher"} · ${source.published_at || "unknown"} · ${source.reason_used || "context"}`)}
                        </li>
                    `).join("")}
                </ul>
            ` : ""}
            ${normalizedClaims.length ? `
                <h3>Grounded claims</h3>
                <ul class="agent-bullet-list">
                    ${normalizedClaims.slice(0, 5).map((claim) => `
                        <li>${escapeHTML(`${claim.claim || ""} (${claim.confidence_note || "grounded"})`)}</li>
                    `).join("")}
                </ul>
            ` : ""}
        </section>
    `;
}

function buildAnalysisSignalPanel(benchmark, submission, currentStep) {
    const scenes = getBenchmarkScenes(benchmark);
    const evidence = getBenchmarkSceneEvidence(benchmark);
    const pairedScenes = scenes.slice(0, 6).map((scene, index) => ({
        scene,
        evidence: evidence[index] || null,
    }));

    return buildPanel({
        eyebrow: "Scene Evidence",
        title: "씬 단위 편집 포인트",
        leadHTML: "hook, proof, payoff, CTA 흐름이 실제 컷과 자막/대사 근거로 어떻게 잡히는지 보여줍니다.",
        bodyHTML: pairedScenes.length
            ? `<div class="agent-scene-list">${pairedScenes.map(({ scene, evidence }) => renderSceneEvidenceCard(scene, evidence)).join("")}</div>`
            : buildEmptyState("scene evidence가 아직 없습니다."),
        footerHTML: `
            <span class="agent-chip is-neutral">${escapeHTML(`project ${shortId(state.projectId || "")}`)}</span>
            <span class="agent-chip is-neutral">${escapeHTML(submission?.normalizedSourceUrl || submission?.sourceUrl || humanizeStep(currentStep))}</span>
        `
    });
}

function renderSceneEvidenceCard(scene, evidence) {
    const sceneRole = sceneRoleLabel(scene?.scene_role);
    const confidence = Number(scene?.confidence || 0);
    const transcriptItems = Array.isArray(evidence?.transcript_segments) ? evidence.transcript_segments : [];
    const ocrItems = Array.isArray(evidence?.ocr_events) ? evidence.ocr_events : [];

    return `
        <article class="agent-scene-card">
            <div class="agent-scene-card__head">
                <div>
                    <div class="agent-eyebrow">SCENE ${escapeHTML(String(scene?.scene_number || "?"))} · ${escapeHTML(formatSceneRange(scene))}</div>
                    <h3>${escapeHTML(sceneRole)}</h3>
                </div>
                <span class="agent-chip is-neutral">${escapeHTML(`CONF ${confidence ? confidence.toFixed(2) : "0.00"}`)}</span>
            </div>
            ${buildNarrativeSection("장면 요약", scene?.visual_summary || "장면 요약이 없습니다.")}
            ${buildNarrativeSection("카메라 문법", scene?.camera_language || "카메라 문법 추정 없음")}
            ${buildNarrativeSection("전환 추정", scene?.transition_hint || "전환 추정 없음")}
            ${buildBulletSection("자막 힌트", arrayOrSingle(scene?.subtitle_texts || scene?.subtitle_summary))}
            ${buildNarrativeSection("내레이션 / 대사", scene?.narration_summary || scene?.narration_excerpt || "대사 힌트 없음")}
            ${buildNarrativeSection("이 씬의 포인트", scene?.scene_point || "장면 포인트 요약 없음")}
            ${buildNarrativeSection("왜 먹히는지", scene?.why_it_works || "설명 없음")}
            ${buildNarrativeSection("우리 영상에 가져올 점", scene?.transfer_note || scene?.editing_takeaway || "적용 포인트 없음")}
            ${buildEvidenceList("SCENE EVIDENCE", transcriptItems, (item) => `- end: ${item.end} · text: ${item.text} · start: ${item.start}`)}
            ${buildEvidenceList("OCR 힌트", ocrItems, (item) => `- text: ${item.text} · zone: ${item.zone} · time_sec: ${item.time_sec}`)}
        </article>
    `;
}

function buildNarrativeSection(title, body) {
    if (!body) {
        return "";
    }
    return `
        <section class="agent-narrative-section">
            <h3>${escapeHTML(title)}</h3>
            <p>${escapeHTML(String(body))}</p>
        </section>
    `;
}

function buildBulletSection(title, items) {
    const normalized = arrayOrSingle(items).filter(Boolean);
    if (!normalized.length) {
        return "";
    }
    return `
        <section class="agent-narrative-section">
            <h3>${escapeHTML(title)}</h3>
            <ul class="agent-bullet-list">
                ${normalized.map((item) => `<li>${escapeHTML(String(item))}</li>`).join("")}
            </ul>
        </section>
    `;
}

function buildEvidenceList(title, items, formatter) {
    const normalized = Array.isArray(items) ? items : [];
    if (!normalized.length) {
        return "";
    }
    return `
        <section class="agent-narrative-section">
            <h3>${escapeHTML(title)}</h3>
            <pre class="agent-code">${escapeHTML(normalized.map(formatter).join("\n"))}</pre>
        </section>
    `;
}

function joinNarrativeParts(parts) {
    return (parts || []).filter(Boolean).join(" ");
}

function arrayOrSingle(value) {
    if (!value) {
        return [];
    }
    if (Array.isArray(value)) {
        return value;
    }
    return [value];
}

function formatSceneRange(scene) {
    if (!scene) {
        return "00.00s - 00.00s";
    }
    const start = Number(scene.start_time_sec || 0).toFixed(2);
    const end = Number(scene.end_time_sec || 0).toFixed(2);
    return `${start}s - ${end}s`;
}

function sceneRoleLabel(role) {
    const mapping = {
        hook: "HOOK",
        problem_setup: "PROBLEM",
        proof_or_demo: "PROOF",
        bridge: "PAYOFF",
        cta: "CTA",
    };
    return mapping[String(role || "").toLowerCase()] || String(role || "SCENE").toUpperCase();
}

function buildOverviewNarrativeText(benchmark, submission, overview, pairs) {
    const title = benchmark?.benchmarkProfile?.title || state.project?.title || "벤치마크 영상";
    const source = benchmark?.benchmarkProfile?.source_label || benchmark?.benchmarkProfile?.sourceUrl || submission?.normalizedSourceUrl || submission?.sourceUrl || "source";
    const scenes = pairs.map(({ scene }) => scene);
    const sceneCount = scenes.length ? `총 ${scenes.length}개의 씬으로 분석되며` : "씬 수 정보는 제한적이지만";
    const hookLead = pairs[0] ? describeSceneWithEvidence(pairs[0].scene, pairs[0].evidence) : "";
    return joinNarrativeParts([
        `${title} 영상입니다. 소스는 ${source} 기준으로 수집되었습니다.`,
        overview.core_summary,
        sceneCount,
        hookLead ? `첫 장면은 ${hookLead}로 읽힙니다.` : "",
        benchmark?.targetAudienceGuess ? `${benchmark.targetAudienceGuess}를 겨냥한 메시지로 읽힙니다.` : "",
    ]) || "영상 개요 요약이 아직 없습니다.";
}

function buildHookNarrativeText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    const hookPair = findPairByRole(pairs, "hook") || pairs[0];
    const hookScene = hookPair?.scene || findSceneByRole(scenes, "hook") || scenes[0];
    const evidenceLead = hookPair ? evidenceNarrativeSnippet(hookPair.evidence) : "";
    return joinNarrativeParts([
        benchmark?.hookSummary || overview.hook_strategy,
        hookScene ? `${hookScene.visual_summary}으로 시작하며 ${sceneTextSnippet(hookScene)}가 초반 시선을 잡습니다.` : "",
        evidenceLead,
        hookScene?.scene_point,
        hookScene?.why_it_works,
    ]) || "아직 hook 요약이 없습니다.";
}

function buildPlotNarrativeText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    const sequence = sceneRoleSequenceText(scenes);
    return joinNarrativeParts([
        benchmark?.persuasionStructureSummary || overview.story_structure,
        sequence ? `실제 씬 흐름은 ${sequence} 순으로 전개됩니다.` : "",
        scenes.length ? `중간 전개에서는 ${summarizeSceneCluster(scenes.slice(1, Math.max(2, scenes.length - 1)))}가 이어지며 마지막에는 ${summarizeSceneCluster([scenes[scenes.length - 1]])}로 마무리됩니다.` : "",
        pairs.length > 2 ? `특히 중간 구간에서는 ${pairs.slice(1, Math.min(4, pairs.length - 1)).map(({ scene, evidence }) => describeSceneWithEvidence(scene, evidence)).filter(Boolean).join(", ")} 같은 장면이 반복되며 설득 논리를 쌓습니다.` : "",
    ]) || "아직 스토리 구조 요약이 없습니다.";
}

function buildDetailedPlotNarrativeText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    const first = scenes[0];
    const middle = scenes.length > 2 ? scenes.slice(1, scenes.length - 1) : scenes.slice(1);
    const last = scenes.length ? scenes[scenes.length - 1] : null;
    const middleDescriptions = pairs.slice(1, Math.max(1, pairs.length - 1))
        .slice(0, 3)
        .map(({ scene, evidence }) => describeSceneWithEvidence(scene, evidence))
        .filter(Boolean);

    return joinNarrativeParts([
        benchmark?.persuasionStructureSummary || overview.story_structure,
        first ? `도입에서는 ${first.visual_summary}과 ${sceneTextSnippet(first)}가 함께 배치됩니다.` : "",
        middle.length ? `중간 구간은 ${summarizeSceneCluster(middle)} 중심으로 리듬을 이어가며 설득 근거를 쌓습니다.` : "",
        middleDescriptions.length ? `세부적으로는 ${middleDescriptions.join(", ")} 흐름이 이어집니다.` : "",
        last ? `마지막 구간은 ${last.visual_summary}으로 정리되고 ${last.transfer_note || last.editing_takeaway || "CTA나 핵심 메시지를 고정"}하는 역할을 합니다.` : "",
    ]) || "아직 스토리 구조 요약이 없습니다.";
}

function buildEditingNarrativeText(benchmark, overview, pairs) {
    const representativeScenes = pairs.map(({ scene }) => scene).slice(0, 3);
    const evidenceSignals = summarizeEditingSignals(pairs);
    return joinNarrativeParts([
        overview.editing_style,
        benchmark?.editPace ? `편집 템포는 ${benchmark.editPace}로 읽히며` : "",
        benchmark?.subtitleStyleSummary,
        benchmark?.narrationStyleSummary,
        representativeScenes.length ? `대표 씬에서는 ${representativeScenes.map((scene) => scene.camera_language).filter(Boolean).slice(0, 3).join(", ")} 같은 카메라 문법이 반복됩니다.` : "",
        representativeScenes.length ? `전환은 ${representativeScenes.map((scene) => scene.transition_hint).filter(Boolean).slice(0, 2).join(", ")} 쪽 성격이 강합니다.` : "",
        evidenceSignals,
    ]) || "아직 편집 포인트 요약이 없습니다.";
}

function buildVisualToneNarrativeText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    const detectedElements = Array.isArray(overview.detected_elements) ? overview.detected_elements : [];
    return joinNarrativeParts([
        overview.visual_style,
        detectedElements.length ? `반복적으로 감지된 비주얼 요소는 ${detectedElements.slice(0, 8).join(", ")} 입니다.` : "",
        scenes.length ? `씬 배치는 ${sceneRoleSequenceText(scenes)} 흐름으로 구성되어 화면 온도를 유지합니다.` : "",
    ]) || "아직 비주얼 톤 요약이 없습니다.";
}

function buildAudienceProfileText(benchmark, overview) {
    return benchmark?.targetAudienceGuess
        || overview.estimated_audience
        || "아직 타겟층 추정 정보가 없습니다.";
}

function buildViralNarrativeText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    const viralElements = Array.isArray(overview.viral_elements) ? overview.viral_elements : [];
    const detectedElements = Array.isArray(overview.detected_elements) ? overview.detected_elements : [];
    const ctaScene = findSceneByRole(scenes, "cta");
    const ctaPair = findPairByRole(pairs, "cta");
    return joinNarrativeParts([
        viralElements.length ? `바이럴 포인트는 ${viralElements.slice(0, 5).join(", ")}처럼 바로 반응을 일으키는 요소에 있습니다.` : "",
        detectedElements.length ? `반복 요소로는 ${detectedElements.slice(0, 6).join(", ")} 등이 확인됩니다.` : "",
        !viralElements.length ? `실제 장면 기준으로는 ${summarizeRecurringPhrases(pairs).slice(0, 4).join(", ")} 같은 문구가 반응 포인트로 읽힙니다.` : "",
        ctaScene ? `마무리에서는 ${ctaScene.narration_summary || ctaScene.scene_point}가 행동 유도 역할을 맡습니다.` : "",
        ctaPair?.evidence ? evidenceNarrativeSnippet(ctaPair.evidence) : "",
    ]) || "아직 바이럴 포인트 요약이 없습니다.";
}

function buildDeepDiveSummaryText(benchmark, overview, pairs) {
    const scenes = pairs.map(({ scene }) => scene);
    return joinNarrativeParts([
        overview.core_summary,
        benchmark?.hookSummary ? `핵심 훅은 ${benchmark.hookSummary}입니다.` : "",
        scenes.length ? `전체 구성은 ${sceneRoleSequenceText(scenes)} 순으로 이어집니다.` : "",
        pairs.length ? `세부 씬을 보면 ${pairs.slice(0, 3).map(({ scene, evidence }) => describeSceneWithEvidence(scene, evidence)).filter(Boolean).join(", ")} 흐름이 특히 두드러집니다.` : "",
    ]) || "아직 핵심 요약이 없습니다.";
}

function findSceneByRole(scenes, role) {
    return (scenes || []).find((scene) => String(scene?.scene_role || "").toLowerCase() === role) || null;
}

function findPairByRole(pairs, role) {
    return (pairs || []).find(({ scene }) => String(scene?.scene_role || "").toLowerCase() === role) || null;
}

function sceneRoleSequenceText(scenes) {
    const labels = (scenes || [])
        .map((scene) => sceneRoleKorean(scene?.scene_role))
        .filter(Boolean);
    if (!labels.length) {
        return "";
    }
    const compact = [];
    labels.forEach((label) => {
        if (compact[compact.length - 1] !== label) {
            compact.push(label);
        }
    });
    return compact.join(" -> ");
}

function sceneRoleKorean(role) {
    const mapping = {
        hook: "Hook",
        problem_setup: "Problem/Setup",
        proof_or_demo: "Proof/Demo",
        bridge: "Payoff/Bridge",
        cta: "CTA",
    };
    return mapping[String(role || "").toLowerCase()] || "Scene";
}

function sceneTextSnippet(scene) {
    const subtitles = arrayOrSingle(scene?.subtitle_texts).filter(Boolean).slice(0, 2);
    const narration = String(scene?.narration_summary || scene?.narration_excerpt || "").trim();
    const parts = [];
    if (subtitles.length) {
        parts.push(`자막은 '${subtitles.join("' / '")}'처럼 잡히고`);
    }
    if (narration) {
        parts.push(`대사는 '${trimSentence(narration, 80)}' 수준으로 포착됩니다.`);
    }
    return parts.join(" ");
}

function summarizeSceneCluster(scenes) {
    const summaries = (scenes || [])
        .map((scene) => scene?.visual_summary || sceneRoleKorean(scene?.scene_role))
        .filter(Boolean);
    if (!summaries.length) {
        return "전개 장면";
    }
    const compact = [];
    summaries.forEach((summary) => {
        if (compact[compact.length - 1] !== summary) {
            compact.push(summary);
        }
    });
    return compact.slice(0, 3).join(", ");
}

function summarizeRecurringPhrases(pairs) {
    const counts = new Map();
    (pairs || []).forEach(({ scene, evidence }) => {
        arrayOrSingle(scene?.subtitle_texts).forEach((text) => pushCount(counts, normalizePhrase(text)));
        (evidence?.ocr_events || []).forEach((event) => pushCount(counts, normalizePhrase(event?.text)));
        (evidence?.transcript_segments || []).forEach((segment) => pushCount(counts, normalizePhrase(segment?.text)));
    });
    return Array.from(counts.entries())
        .filter(([text]) => text && text.length >= 4)
        .sort((a, b) => b[1] - a[1])
        .slice(0, 6)
        .map(([text]) => text);
}

function summarizeDetectedHooks(pairs) {
    return (pairs || [])
        .map(({ scene, evidence }) => describeSceneWithEvidence(scene, evidence))
        .filter(Boolean)
        .slice(0, 6);
}

function summarizeEditingSignals(pairs) {
    const speechDense = [];
    const textDense = [];
    const zones = [];
    (pairs || []).slice(0, 4).forEach(({ evidence }) => {
        if (!evidence) {
            return;
        }
        if (Number(evidence.speech_density || 0) >= 0.8) {
            speechDense.push("대사가 끊기지 않게 밀도 높게 이어집니다.");
        }
        if (Number(evidence.text_density || 0) >= 0.6) {
            textDense.push("텍스트 오버레이가 짧은 구간 안에 반복적으로 들어옵니다.");
        }
        const dominantZone = mostCommonZone(evidence.ocr_events || []);
        if (dominantZone) {
            zones.push(`${dominantZone} 영역 자막 사용`);
        }
    });
    const parts = [];
    if (speechDense.length) {
        parts.push(speechDense[0]);
    }
    if (textDense.length) {
        parts.push(textDense[0]);
    }
    if (zones.length) {
        parts.push(`OCR 기준으로는 ${dedupeList(zones).slice(0, 2).join(", ")} 패턴이 보입니다.`);
    }
    return parts.join(" ");
}

function describeSceneWithEvidence(scene, evidence) {
    const base = scene?.visual_summary || sceneRoleKorean(scene?.scene_role);
    const ocrLead = firstMeaningfulText((evidence?.ocr_events || []).map((item) => item?.text));
    const transcriptLead = firstMeaningfulText((evidence?.transcript_segments || []).map((item) => item?.text));
    const cue = ocrLead || transcriptLead;
    if (!base && !cue) {
        return "";
    }
    if (cue) {
        return `${base}에서 '${trimSentence(cue, 40)}' 메시지를 전면에 둔 장면`;
    }
    return `${base} 장면`;
}

function evidenceNarrativeSnippet(evidence) {
    if (!evidence) {
        return "";
    }
    const transcriptLead = firstMeaningfulText((evidence.transcript_segments || []).map((item) => item?.text));
    const ocrLead = firstMeaningfulText((evidence.ocr_events || []).map((item) => item?.text));
    const parts = [];
    if (ocrLead) {
        parts.push(`OCR에서는 '${trimSentence(ocrLead, 44)}' 문구가 먼저 잡히고`);
    }
    if (transcriptLead) {
        parts.push(`대사로는 '${trimSentence(transcriptLead, 56)}' 흐름이 확인됩니다.`);
    }
    return parts.join(" ");
}

function firstMeaningfulText(items) {
    return (items || [])
        .map((item) => normalizePhrase(item))
        .find((item) => item.length >= 2) || "";
}

function normalizePhrase(text) {
    return String(text || "").replace(/\s+/g, " ").trim();
}

function pushCount(map, text) {
    if (!text) {
        return;
    }
    map.set(text, (map.get(text) || 0) + 1);
}

function mostCommonZone(events) {
    const counts = new Map();
    (events || []).forEach((event) => {
        const zone = normalizePhrase(event?.zone);
        if (zone) {
            pushCount(counts, zone);
        }
    });
    return Array.from(counts.entries()).sort((a, b) => b[1] - a[1])[0]?.[0] || "";
}

function dedupeList(items) {
    const seen = new Set();
    return (items || []).filter((item) => {
        if (!item || seen.has(item)) {
            return false;
        }
        seen.add(item);
        return true;
    });
}

function trimSentence(text, maxLength = 100) {
    const normalized = String(text || "").replace(/\s+/g, " ").trim();
    if (!normalized) {
        return "";
    }
    return normalized.length > maxLength ? `${normalized.slice(0, maxLength - 1)}…` : normalized;
}

function buildGuidePreviewDrawer() {
    if (!agentTestArtifactPreview) {
        return "";
    }

    return `
        <section class="agent-preview-drawer reveal" style="--stagger:3;">
            <div class="agent-preview-drawer__head">
                <div>
                    <strong>${escapeHTML(agentTestArtifactPreview.artifactType || "artifact")}</strong>
                    <span>${escapeHTML(formatDateTime(agentTestArtifactPreview.fetchedAt) || "")}</span>
                </div>
                <button class="agent-button agent-button--ghost" type="button" id="agent-artifact-preview-close">닫기</button>
            </div>
            <pre>${escapeHTML(agentTestArtifactPreview.preview || "")}</pre>
        </section>
    `;
}

function buildTranscriptList(messages) {
    return `
        <div class="agent-message-grid agent-message-grid--planning">
            ${messages.map((message) => renderPlanningMessage(message)).join("")}
        </div>
    `;
}

function renderPlanningMessage(message) {
    const role = String(message.role || "assistant").toLowerCase();
    return `
        <article class="agent-message ${role === "user" ? "is-user" : "is-assistant"}">
            <div class="agent-message__meta">
                <span>${escapeHTML(planningRoleLabel(message.role))} · ${escapeHTML(planningMessageTypeLabel(message.messageType))}</span>
                <span>${escapeHTML(formatDateTime(message.createdAt) || "")}</span>
            </div>
            <p>${escapeHTML(message.content || "")}</p>
        </article>
    `;
}

function buildAngleGrid(angles, selectedIndex) {
    return `
        <div class="agent-angle-grid">
            ${angles.map((angle, index) => renderPlanningAngleCard(angle, index, index === selectedIndex)).join("")}
        </div>
    `;
}

function renderPlanningAngleCard(angle, index, active) {
    const title = guessObjectTitle(angle, ["title", "name", "angle_title", "label", "summary"]) || `기획 각도 ${index + 1}`;
    const summary = guessObjectTitle(angle, ["summary", "description", "rationale", "why_it_works", "body"]) || compactValue(angle);
    const emoji = angle?.emoji || "✦";
    const highlights = deriveAngleHighlights(angle);

    return `
        <button type="button" class="agent-angle-card ${active ? "is-active" : ""}" data-angle-index="${index}" aria-pressed="${active ? "true" : "false"}">
            <div class="agent-angle-card__top">
                <div class="agent-angle-card__index">${index + 1}</div>
                <span class="agent-chip ${active ? "is-success" : "is-neutral"}">${escapeHTML(active ? "선택됨" : "비교")}</span>
            </div>
            <strong>${escapeHTML(`${emoji} ${title}`.trim())}</strong>
            <p>${escapeHTML(summary)}</p>
            ${highlights.length ? `
                <ul>
                    ${highlights.slice(0, 4).map((item) => `<li>${escapeHTML(item)}</li>`).join("")}
                </ul>
            ` : ""}
        </button>
    `;
}

function deriveAngleHighlights(angle) {
    const pairs = [
        ["must_show", "보여줄 것"],
        ["must_say", "말할 것"],
        ["retention_trigger", "리텐션"],
        ["proof_requirement", "증거"],
        ["forbidden_actions", "금지"],
        ["risk", "위험"]
    ];

    const highlights = pairs
        .map(([key, label]) => {
            const value = angle?.[key];
            if (value === null || value === undefined || value === "") {
                return "";
            }
            return `${label}: ${compactValue(value)}`;
        })
        .filter(Boolean);

    if (!highlights.length) {
        return extractBullets(angle);
    }

    return highlights;
}

function getVisiblePlanningMessages(messages) {
    const source = Array.isArray(messages) ? messages : [];
    const hiddenTypes = new Set(["planning_summary", "candidate_angles", "system_summary"]);
    const filtered = source.filter((message) => !hiddenTypes.has(String(message?.messageType || "").toLowerCase()));
    return filtered.length ? filtered : source.slice(-6);
}

function buildPlanningAngleDetail(angle, selectedIndex) {
    if (!angle) {
        return buildEmptyState("기획 각도를 선택하면 여기서 상세 설명을 볼 수 있습니다.");
    }

    const detailRows = [
        ["한 줄 요약", guessObjectTitle(angle, ["summary", "description", "rationale", "why_it_works", "body"]) || compactValue(angle)],
        ["핵심 훅", compactValue(angle.hook || angle.hook_line || angle.hookIdea || angle.hook_idea)],
        ["증명 방식", compactValue(angle.proof_requirement || angle.proof || angle.evidence || angle.must_show)],
        ["주의할 점", compactValue(angle.forbidden_actions || angle.risk || angle.must_avoid)]
    ].filter(([, value]) => value && value !== "없음");

    const highlights = deriveAngleHighlights(angle).slice(0, 5);
    const title = guessObjectTitle(angle, ["title", "name", "angle_title", "label", "summary"]) || `기획 각도 ${selectedIndex + 1}`;

    return `
        <article class="agent-angle-detail">
            <div class="agent-angle-detail__head">
                <strong>${escapeHTML(`${selectedIndex + 1}. ${title}`)}</strong>
                <span class="agent-chip is-success">현재 선택</span>
            </div>
            ${detailRows.length ? `
                <div class="agent-angle-detail__grid">
                    ${detailRows.map(([label, value]) => `
                        <article class="agent-preview-card">
                            <strong>${escapeHTML(label)}</strong>
                            <span>${escapeHTML(value)}</span>
                        </article>
                    `).join("")}
                </div>
            ` : ""}
            ${highlights.length ? `
                <div class="agent-angle-detail__bullets">
                    ${highlights.map((item) => `<p>${escapeHTML(item)}</p>`).join("")}
                </div>
            ` : ""}
        </article>
    `;
}

function planningRoleLabel(role) {
    const map = {
        assistant: "어시스턴트",
        user: "사용자",
        system: "시스템"
    };
    return map[String(role || "assistant").toLowerCase()] || humanizeKey(role || "assistant");
}

function planningMessageTypeLabel(type) {
    const map = {
        message: "메시지",
        free_text: "대화",
        planning_summary: "기획 요약",
        candidate_angles: "기획 각도",
        system_summary: "시스템 요약"
    };
    return map[String(type || "message").toLowerCase()] || humanizeKey(type || "message");
}

function renderReferenceSelectionPanel() {
    const selectedDimensions = Array.isArray(state.draft.selectedDimensions) ? state.draft.selectedDimensions : [];
    return buildPanel({
        eyebrow: "Reference Selection",
        title: "참고 요소 선택",
        leadHTML: "backend가 허용하는 reference dimension만 카드 형태로 선택합니다.",
        metaHTML: `<span class="agent-chip is-neutral">${escapeHTML(`${selectedDimensions.length}개 선택됨`)}</span>`,
        bodyHTML: `
            <div class="agent-chip-grid" data-agent-role="reference-dimensions">
                ${REFERENCE_DIMENSIONS.map((dimension) => {
                    const active = selectedDimensions.includes(dimension);
                    return `
                        <button type="button" class="agent-chip agent-chip--toggle ${active ? "is-active" : ""}" data-dimension="${escapeAttribute(dimension)}" aria-pressed="${active ? "true" : "false"}" title="${escapeAttribute(dimension)}">
                            ${escapeHTML(REFERENCE_DIMENSION_LABELS[dimension] || humanizeKey(dimension))}
                        </button>
                    `;
                }).join("")}
            </div>
            <div class="agent-fieldset" style="margin-top: 14px;">
                <div class="agent-fieldset__title">Selection Note</div>
                <div class="agent-field">
                    <label class="agent-label" for="agent-reference-notes">선택 메모</label>
                    <textarea class="agent-textarea" id="agent-reference-notes" rows="3" placeholder="구조와 자막 리듬은 참고하되 문구는 바꾸고 싶음">${escapeHTML(state.draft.selectionNotes || "")}</textarea>
                </div>
            </div>
        `,
        footerHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="analysis-submit-reference">reference selection 제출</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="analysis-refresh">분석 새로고침</button>
        `
    });
}

function renderCategorySelectionPanel(benchmark) {
    const category = state.draft.category || DEFAULT_CATEGORY;
    const benchmarkCategory = benchmark?.videoTypeGuess || benchmark?.benchmarkProfile?.content_category || "미분류";
    return buildPanel({
        eyebrow: "Category Selection",
        title: "제작 카테고리 선택",
        leadHTML: "analysis 페이지의 마지막 단계에서 실제 제작에 사용할 category를 고릅니다. 선택이 끝나면 intake 페이지로 이동합니다.",
        metaHTML: `<span class="agent-chip is-neutral">benchmark 분류: ${escapeHTML(CATEGORY_LABELS[benchmarkCategory] || benchmarkCategory)}</span>`,
        bodyHTML: `
            <div class="agent-copy" style="margin-bottom: 12px;">벤치마킹 영상 카테고리 추정값을 참고해서 제작 category를 선택하세요. 현재 intake 제출은 제품 프로모션만 활성화되어 있습니다.</div>
            <div class="agent-chip-grid" data-agent-role="category-chips">
                ${CATEGORY_OPTIONS.map((option) => {
                    const active = category === option;
                    const supported = SUPPORTED_INTAKE_CATEGORIES.includes(option);
                    return `
                        <button
                            type="button"
                            class="agent-chip agent-chip--toggle ${active ? "is-active" : ""}"
                            data-category="${escapeAttribute(option)}"
                            aria-pressed="${active ? "true" : "false"}"
                            ${supported ? "" : "disabled"}
                            title="${escapeAttribute(supported ? CATEGORY_LABELS[option] : `${CATEGORY_LABELS[option]} (준비 중)`)}"
                        >
                            ${escapeHTML(CATEGORY_LABELS[option])}
                            ${supported ? "" : ' <span class="agent-chip__meta">준비 중</span>'}
                        </button>
                    `;
                }).join("")}
            </div>
        `,
        footerHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="analysis-submit-category">category 선택 후 intake로 이동</button>
        `
    });
}

function buildIntakeFieldMarkup(intake) {
    const fieldsets = [
        buildFieldSet("상품 정보", [
            buildFieldGroup({
                id: "agent-intake-product-url",
                label: "상품 URL",
                value: intake.productUrl || "",
                placeholder: "https://...",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-product-name",
                label: "상품명",
                value: intake.productName || "",
                placeholder: "상품명"
            }),
            buildFieldGroup({
                id: "agent-intake-core-benefits",
                label: "핵심 장점",
                value: intake.coreBenefits || "",
                placeholder: "가볍다, 흡입력이 좋다, 관리가 쉽다",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-price-offer",
                label: "가격/혜택",
                value: intake.priceOrOffer || "",
                placeholder: "가격 또는 혜택"
            }),
            buildFieldGroup({
                id: "agent-intake-target-customer",
                label: "타겟 고객",
                value: intake.targetCustomer || "",
                placeholder: "예: 청소를 자주 하는 40~50대 주부"
            })
        ]),
        buildFieldSet("제작 정보", [
            buildFieldGroup({
                id: "agent-intake-face-exposure",
                label: "얼굴 노출 계획",
                value: intake.faceExposurePlan || "",
                type: "select",
                options: [
                    { value: "", label: "선택 안 함" },
                    { value: "face_on", label: "얼굴 노출 있음" },
                    { value: "face_off", label: "얼굴 노출 없음" },
                    { value: "hands_only", label: "손만 노출" }
                ]
            }),
            buildFieldGroup({
                id: "agent-intake-narration",
                label: "나레이션 방식",
                value: intake.narrationStyle || "",
                type: "select",
                options: [
                    { value: "", label: "선택 안 함" },
                    { value: "tts", label: "TTS" },
                    { value: "human_voice", label: "사람 보이스" },
                    { value: "mixed", label: "혼합" },
                    { value: "no_narration", label: "나레이션 없음" }
                ]
            }),
            buildFieldGroup({
                id: "agent-intake-duration",
                label: "목표 길이(초)",
                value: intake.targetDurationSec || "",
                placeholder: "30",
                type: "number"
            })
        ])
    ];

    return `<div class="agent-workbench-grid">${fieldsets.join("")}</div>`;
}

function renderIntakeWorkspacePanel(selectedCategory, benchmark) {
    return [
        buildPanel({
            eyebrow: "Selected Category",
            title: "analysis에서 고른 category",
            leadHTML: "category는 analysis 페이지에서 고정했고, intake 페이지에서는 입력만 받습니다.",
            metaHTML: `<span class="agent-chip is-success">${escapeHTML(CATEGORY_LABELS[selectedCategory] || selectedCategory || DEFAULT_CATEGORY)}</span>`,
            bodyHTML: `
                <div class="agent-preview-grid">
                    <article class="agent-preview-card">
                        <strong>선택 category</strong>
                        <span>${escapeHTML(CATEGORY_LABELS[selectedCategory] || selectedCategory || DEFAULT_CATEGORY)}</span>
                    </article>
                    <article class="agent-preview-card">
                        <strong>benchmark category</strong>
                        <span>${escapeHTML(CATEGORY_LABELS[benchmark?.videoTypeGuess] || benchmark?.videoTypeGuess || "미분류")}</span>
                    </article>
                    <article class="agent-preview-card">
                        <strong>planning step</strong>
                        <span>${escapeHTML(state.project?.currentStep || "INTAKE_FORM")}</span>
                    </article>
                </div>
            `
        }),
        buildPanel({
            eyebrow: "Category Intake",
            title: "제작 정보 입력",
            leadHTML: "지금은 category별 intake 분리를 시작하는 단계라 제품 프로모션 입력 폼을 우선 제공합니다.",
            bodyHTML: buildIntakeFieldMarkup(state.draft.intake),
            footerHTML: `
                <button class="agent-button agent-button--primary" type="button" data-agent-action="intake-submit">intake 제출</button>
            `
        })
    ].join("");
}

function buildIntakeSignalPanel(selectedCategory, benchmark, currentStep) {
    const benchmarkCategory = CATEGORY_LABELS[benchmark?.videoTypeGuess] || benchmark?.videoTypeGuess || "미분류";
    const summaryItems = [
        { title: "selected category", value: CATEGORY_LABELS[selectedCategory] || selectedCategory || DEFAULT_CATEGORY },
        { title: "benchmark category", value: benchmarkCategory },
        { title: "narration hint", value: benchmark?.narrationStyleSummary || "분석 요약 없음" },
        { title: "current step", value: currentStep || "INTAKE_FORM" }
    ];

    return buildPanel({
        eyebrow: "Intake Summary",
        title: "입력 컨텍스트",
        leadHTML: "analysis 결과를 옆에서 확인하면서 intake를 채울 수 있게 최소 요약만 둡니다.",
        bodyHTML: buildStatGrid(summaryItems)
    });
}

function bindHubPage(initial = false) {
    const tokenInput = document.querySelector("#agent-jwt-token");
    bindDraftInput(tokenInput, "jwtToken");

    if (tokenInput && !tokenInput.dataset.agentModernBound) {
        tokenInput.dataset.agentModernBound = "1";
        tokenInput.addEventListener("input", () => {
            const chip = document.querySelector('[data-agent-role="jwt-chip"]');
            if (chip) {
                const hasToken = normalizeJwtToken(tokenInput.value);
                chip.textContent = hasToken ? "JWT 설정됨" : "JWT 미설정";
                chip.className = `agent-chip ${hasToken ? "is-success" : "is-warning"}`;
            }
        });
    }
}

function bindUrlForm(initial = false) {
    const form = document.querySelector("#agent-url-form");
    const sourceInput = document.querySelector("#agent-source-url");
    bindDraftInput(sourceInput, "sourceUrl");

    if (sourceInput && !sourceInput.dataset.agentModernBound) {
        sourceInput.dataset.agentModernBound = "1";
        sourceInput.addEventListener("input", () => {
            const nextValue = sourceInput.value.trim();
            updateState((draft) => {
                draft.draft.sourceUrl = nextValue;
            });
        });
    }

    if (form && !form.dataset.agentModernBound) {
        form.dataset.agentModernBound = "1";
        form.addEventListener("submit", async (event) => {
            event.preventDefault();
            try {
                saveState(state);
                const sourceUrl = (sourceInput?.value || "").trim();
                if (!sourceUrl) {
                    sourceInput?.setCustomValidity("벤치마크 URL은 필수입니다.");
                    sourceInput?.reportValidity();
                    return;
                }

                sourceInput?.setCustomValidity("");
                updateState((draft) => {
                    draft.draft.sourceUrl = sourceUrl;
                });

                const project = await ensureProjectForUrl(sourceUrl);
                const benchmark = await apiRequest(`/projects/${project.projectId}/benchmark`, {
                    method: "POST",
                    body: {
                        sourceUrl,
                        requestedReferencePoints: []
                    }
                });

                updateState((draft) => {
                    draft.draft.projectTitle = project.projectId;
                    draft.benchmark.submission = benchmark;
                });
                await refreshProjectBundle();
                await refreshBenchmarkBundle();
                renderCurrentPage();

                document.body.classList.add("is-leaving");
                window.setTimeout(() => {
                    window.location.href = "/agent-test-analysis.html";
                }, 140);
            } catch (error) {
                updateState((draft) => {
                    draft.error = error.message || String(error);
                });
                renderCurrentPage();
            }
        });
    }
}

function updateLiveText(selector, value) {
    const node = document.querySelector(selector);
    if (node) {
        node.textContent = value;
    }
}

function bindAnalysisForms(initial = false) {
    bindDraftInput(document.querySelector("#agent-reference-notes"), "selectionNotes");

    const dimensionButtons = Array.from(document.querySelectorAll("button[data-dimension]"));
    dimensionButtons.forEach((button) => {
        if (button.dataset.agentModernBound) {
            return;
        }
        button.dataset.agentModernBound = "1";
        button.addEventListener("click", () => {
            const dimension = button.getAttribute("data-dimension");
            updateState((draft) => {
                const current = new Set(draft.draft.selectedDimensions || []);
                if (current.has(dimension)) {
                    current.delete(dimension);
                } else {
                    current.add(dimension);
                }
                draft.draft.selectedDimensions = Array.from(current);
            });
            renderCurrentPage();
        });
    });

    const categoryButtons = Array.from(document.querySelectorAll("button[data-category]"));
    categoryButtons.forEach((button) => {
        if (button.dataset.agentModernBound || button.disabled) {
            return;
        }
        button.dataset.agentModernBound = "1";
        button.addEventListener("click", () => {
            const category = button.getAttribute("data-category");
            updateState((draft) => {
                draft.draft.category = category || DEFAULT_CATEGORY;
            });
            renderCurrentPage();
        });
    });
}

function bindIntakePage(initial = false) {
    bindIntakeFieldInputs();
}

function bindChatForms(initial = false) {
    const input = document.querySelector("#agent-planning-message");
    const revisionNote = document.querySelector("#agent-brief-revision-note");
    bindDraftInput(input, "planningMessage");
    bindDraftInput(revisionNote, "briefRevisionNote");

    if (input && !input.dataset.agentModernBound) {
        input.dataset.agentModernBound = "1";
        input.addEventListener("input", () => {
            syncPlanningPreview(input.value);
        });
        input.addEventListener("keydown", (event) => {
            if (event.key === "Enter" && !event.shiftKey) {
                event.preventDefault();
                handleActionClick("planning-submit-message", input);
            }
        });
    }

    const angleCards = Array.from(document.querySelectorAll("button[data-angle-index]"));
    angleCards.forEach((card) => {
        if (card.dataset.agentModernBound) {
            return;
        }
        card.dataset.agentModernBound = "1";
        card.addEventListener("click", () => {
            const index = Number(card.getAttribute("data-angle-index"));
            updateState((draft) => {
                draft.draft.selectedAngleIndex = index;
            });
            renderCurrentPage();
        });
    });

    const briefCards = Array.from(document.querySelectorAll("[data-brief-id]"));
    briefCards.forEach((card) => {
        if (card.dataset.agentModernBound) {
            return;
        }
        card.dataset.agentModernBound = "1";
        card.addEventListener("click", async () => {
            const briefVersionId = card.getAttribute("data-brief-id");
            updateState((draft) => {
                draft.draft.generationBriefVersionId = briefVersionId;
            });
            await refreshBriefDetail(briefVersionId);
            renderCurrentPage();
        });
    });
}

function syncPlanningPreview(message) {
    const reply = document.querySelector("#agent-planning-live-reply");
    if (reply) {
        reply.textContent = buildPlanningReplyText(getSelectedPlanningAngle(), message);
    }
}

function bindGenerationForms(initial = false) {
    bindDraftInput(document.querySelector("#agent-generation-brief-id"), "generationBriefVersionId");
    bindDraftInput(document.querySelector("#agent-generation-mode"), "generationMode");
    bindDraftInput(document.querySelector("#agent-generation-variant-count"), "variantCount");

    const artifactSelect = document.querySelector("#agent-generation-artifact-type");
    if (artifactSelect && !artifactSelect.dataset.agentModernBound) {
        artifactSelect.dataset.agentModernBound = "1";
        artifactSelect.addEventListener("change", () => {
            updateState((draft) => {
                draft.generation = draft.generation || {};
                draft.generation.selectedArtifactType = artifactSelect.value;
            });
            renderCurrentPage();
        });
    }
}

function bindGuidePreviewDrawer() {
    const closeButton = document.querySelector("#agent-artifact-preview-close");
    if (closeButton && !closeButton.dataset.agentModernBound) {
        closeButton.dataset.agentModernBound = "1";
        closeButton.addEventListener("click", () => {
            agentTestArtifactPreview = null;
            renderCurrentPage();
        });
    }
}

function fetchArtifact(artifactType) {
    return (async () => {
        if (!state.projectId) {
            throw new Error("project가 없습니다.");
        }

        const generationRequestId = state.generation?.generationRequestId || state.project?.activeRunId || state.draft.generationRequestId;
        if (!generationRequestId) {
            throw new Error("artifact를 불러올 generationRequestId가 없습니다.");
        }

        const artifact = await apiRequest(`/projects/${state.projectId}/generations/${generationRequestId}/artifacts/${artifactType}`, {
            responseType: artifactType === "GUIDE_JSON" ? "json" : "text"
        });

        const preview = artifactType === "GUIDE_JSON" && typeof artifact === "object"
            ? JSON.stringify(artifact, null, 2)
            : String(artifact || "");

        agentTestArtifactPreview = {
            artifactType,
            preview,
            generationRequestId,
            fetchedAt: new Date().toISOString()
        };

        renderCurrentPage();
    })();
}

function shortId(value, length = 8) {
    const text = String(value || "");
    if (!text) {
        return "—";
    }
    return text.length > length ? `${text.slice(0, length)}…` : text;
}

function pageHref(path) {
    const url = new URL(path, window.location.origin);
    if (state.projectId) {
        url.searchParams.set("projectId", state.projectId);
    }
    return `${url.pathname}${url.search}${url.hash}`;
}

function captureRenderSnapshot(root, page, initial) {
    const active = document.activeElement;
    const preserveFocus = !!active && root.contains(active) && ["INPUT", "TEXTAREA", "SELECT"].includes(active.tagName);

    return {
        page,
        scrollX: window.scrollX,
        scrollY: window.scrollY,
        preserveScroll: !initial && agentTestLastRenderedPage === page,
        focusId: preserveFocus && active.id ? active.id : "",
        selectionStart: preserveFocus && typeof active.selectionStart === "number" ? active.selectionStart : null,
        selectionEnd: preserveFocus && typeof active.selectionEnd === "number" ? active.selectionEnd : null
    };
}

function restoreRenderSnapshot(snapshot) {
    window.requestAnimationFrame(() => {
        if (snapshot.preserveScroll) {
            window.scrollTo(snapshot.scrollX, snapshot.scrollY);
        }

        if (snapshot.focusId) {
            const element = document.getElementById(snapshot.focusId);
            if (element && typeof element.focus === "function") {
                element.focus({ preventScroll: true });
                if (typeof element.setSelectionRange === "function" && snapshot.selectionStart !== null && snapshot.selectionEnd !== null) {
                    try {
                        element.setSelectionRange(snapshot.selectionStart, snapshot.selectionEnd);
                    } catch (error) {
                        // ignore selection restore issues
                    }
                }
            }
        }
    });
}

function getStepIndex(currentStep) {
    const index = AGENT_TEST_STEP_SEQUENCE.findIndex((item) => item.step === currentStep);
    if (index >= 0) {
        return index;
    }

    const page = currentPageName();
    const pageIndex = AGENT_TEST_PAGE_FLOW.findIndex((item) => item.page === page);
    return pageIndex >= 0 ? pageIndex : 0;
}

function humanizeStatus(value) {
    if (!value) {
        return "알 수 없음";
    }

    const map = {
        CREATED: "생성됨",
        BENCHMARK_SUBMITTED: "벤치마크 제출됨",
        BENCHMARK_ANALYZING: "벤치마크 분석 중",
        BENCHMARK_READY: "분석 완료",
        REFERENCE_SELECTION_READY: "참고 선택 가능",
        INTAKE_READY: "인풋 준비됨",
        PLANNING_READY: "기획 준비됨",
        PLANNING_IN_PROGRESS: "기획 중",
        BRIEF_REVIEW_READY: "브리프 검토 가능",
        BRIEF_APPROVED: "브리프 승인됨",
        GENERATION_IN_PROGRESS: "생성 중",
        COMPLETED: "완료",
        FAILED: "실패",
        CANCELLED: "취소됨",
        PENDING: "대기중",
        PREPARING: "준비 중",
        GENERATING_GUIDE: "가이드 생성 중",
        GENERATING_SCRIPT: "스크립트 생성 중",
        REVIEWING: "검토 중",
        DRAFT: "초안",
        REVIEW_READY: "검토 가능",
        APPROVED: "승인됨",
        SUPERSEDED: "대체됨",
        WAITING_FOR_USER: "사용자 확인 대기"
    };

    return map[value] || String(value).toLowerCase().replaceAll("_", " ");
}

function humanizeStep(value) {
    if (!value) {
        return "알 수 없음";
    }

    const map = {
        PROJECT_CREATED: "프로젝트 생성",
        BENCHMARK_INPUT: "벤치마크 입력",
        BENCHMARK_ANALYSIS: "벤치마크 분석",
        REFERENCE_SELECTION: "참고 요소 선택",
        CATEGORY_SELECTION: "카테고리 선택",
        INTAKE_FORM: "인풋 작성",
        PLANNING: "기획",
        BRIEF_REVIEW: "브리프 검토",
        GENERATION: "생성",
        RESULT: "결과"
    };

    return map[value] || String(value).toLowerCase().replaceAll("_", " ");
}

function humanizeKey(key) {
    return String(key)
        .replaceAll("_", " ")
        .replace(/([a-z])([A-Z])/g, "$1 $2")
        .replace(/\s+/g, " ")
        .trim();
}

function normalizeCardItems(source, fallback = []) {
    if (Array.isArray(source)) {
        return source.map((item, index) => {
            if (item && typeof item === "object") {
                return {
                    title: guessObjectTitle(item, ["title", "name", "label", "question", "brief_title", "briefTitle", "angle_title", "summary"]) || `item ${index + 1}`,
                    value: guessObjectTitle(item, ["summary", "description", "body", "content", "rationale", "why_it_works", "planning_summary", "planningSummary"]) || compactJson(item),
                    bullets: extractBullets(item)
                };
            }

            return {
                title: `item ${index + 1}`,
                value: String(item ?? ""),
                bullets: []
            };
        });
    }

    if (source && typeof source === "object") {
        return Object.entries(source).map(([key, value]) => ({
            title: humanizeKey(key),
            value: compactValue(value),
            bullets: Array.isArray(value) ? value.map(compactValue).slice(0, 4) : []
        }));
    }

    return fallback;
}

function extractBullets(item) {
    const candidate = item?.bullets || item?.points || item?.items || item?.list || [];
    return Array.isArray(candidate) ? candidate.map(compactValue).slice(0, 4) : [];
}

function guessObjectTitle(object, keys) {
    if (!object || typeof object !== "object") {
        return "";
    }

    for (const key of keys) {
        const value = object[key];
        if (typeof value === "string" && value.trim()) {
            return value.trim();
        }
    }

    return "";
}

function compactValue(value) {
    if (value === null || value === undefined) {
        return "";
    }

    if (Array.isArray(value)) {
        return value.map(compactValue).filter(Boolean).join(" · ");
    }

    if (typeof value === "object") {
        return compactJson(value);
    }

    return String(value);
}

function compactJson(value) {
    try {
        const raw = JSON.stringify(value);
        return raw.length > 220 ? `${raw.slice(0, 217)}…` : raw;
    } catch (error) {
        return String(value);
    }
}

function renderCompactObject(value) {
    if (value === null || value === undefined) {
        return "없음";
    }

    if (Array.isArray(value)) {
        return value.map(compactValue).filter(Boolean).join(" · ") || "없음";
    }

    if (typeof value === "object") {
        return compactJson(value);
    }

    return String(value);
}

function summarizeObjectShape(value) {
    if (!value) {
        return "없음";
    }

    if (Array.isArray(value)) {
        return value.length ? `${value.length} items` : "없음";
    }

    if (typeof value === "object") {
        const keys = Object.keys(value).filter((key) => value[key] !== null && value[key] !== undefined && value[key] !== "");
        if (!keys.length) {
            return "없음";
        }
        const preview = keys.slice(0, 4).map(humanizeKey).join(", ");
        return keys.length > 4 ? `${preview} +${keys.length - 4}` : preview;
    }

    return String(value);
}

function compactList(value) {
    if (!value) {
        return "";
    }

    if (Array.isArray(value)) {
        return value.map(compactValue).filter(Boolean).slice(0, 4).join(" · ");
    }

    if (typeof value === "object") {
        return Object.entries(value)
            .filter(([, item]) => item !== null && item !== undefined && item !== "")
            .slice(0, 4)
            .map(([key, item]) => `${humanizeKey(key)}: ${compactValue(item)}`)
            .join(" · ");
    }

    return String(value);
}

function summarizeVariantBundle(value) {
    if (!value) {
        return "없음";
    }

    if (Array.isArray(value)) {
        return `${value.length} variants`;
    }

    if (typeof value === "object") {
        const count = Array.isArray(value.variants) ? value.variants.length : Array.isArray(value.items) ? value.items.length : 0;
        const selected = value.selectedVariant || value.selected_variant || value.primaryVariant || value.primary_variant;
        const parts = [];
        if (count) {
            parts.push(`${count} variants`);
        }
        if (selected) {
            parts.push(`selected ${compactValue(selected)}`);
        }
        return parts.join(" · ") || summarizeObjectShape(value);
    }

    return String(value);
}

function buildPlanningReplyText(selectedAngle, message) {
    const promptCopy = message && String(message).trim()
        ? `“${String(message).trim()}” 기준으로 다시 묶어볼게요.`
        : "좋습니다. 현재 planning 결과를 기반으로 다시 정리해보겠습니다.";

    return `${promptCopy} ${selectedAngle?.summary || selectedAngle?.title || "선택된 기획 각도"} 중심으로 다음 단계를 이어갑니다.`;
}

function bindIntakeFieldInputs() {
    const mapping = {
        "agent-intake-product-url": "productUrl",
        "agent-intake-product-name": "productName",
        "agent-intake-core-benefits": "coreBenefits",
        "agent-intake-price-offer": "priceOrOffer",
        "agent-intake-target-customer": "targetCustomer",
        "agent-intake-face-exposure": "faceExposurePlan",
        "agent-intake-narration": "narrationStyle",
        "agent-intake-duration": "targetDurationSec"
    };

    Object.entries(mapping).forEach(([id, key]) => {
        const element = document.querySelector(`#${id}`);
        bindDraftInput(element, ["intake", key]);
    });
}

function bindDraftInput(element, path) {
    if (!element || element.dataset.bound) {
        return;
    }

    element.dataset.bound = "1";
    const current = getDraftValue(path);
    if (current !== undefined && current !== null && element.value !== String(current)) {
        element.value = String(current);
    }

    element.addEventListener("input", () => {
        updateDraftValue(path, element.value);
    });
}

function getDraftValue(path) {
    if (Array.isArray(path)) {
        return path.reduce((acc, key) => (acc && acc[key] !== undefined ? acc[key] : undefined), state.draft);
    }

    return state.draft[path];
}

function updateDraftValue(path, value) {
    updateState((draft) => {
        if (Array.isArray(path)) {
            let target = draft.draft;
            for (let index = 0; index < path.length - 1; index += 1) {
                target = target[path[index]];
            }
            target[path[path.length - 1]] = value;
            return;
        }

        draft.draft[path] = value;
    });
}

function normalizeProjectTitle(sourceUrl) {
    const title = String(sourceUrl || "").trim();
    if (!title) {
        return `agent-test ${new Date().toISOString().slice(0, 10)}`;
    }

    return title.length > 80 ? `${title.slice(0, 77)}…` : title;
}

function guessTitleFromSource(sourceUrl) {
    if (!sourceUrl) {
        return `agent-test ${new Date().toISOString().slice(0, 10)}`;
    }

    if (sourceUrl.startsWith("fixture://")) {
        return sourceUrl.replace("fixture://", "fixture ");
    }

    try {
        const url = new URL(sourceUrl);
        return url.hostname.replace(/^www\./, "");
    } catch (error) {
        return sourceUrl.length > 60 ? `${sourceUrl.slice(0, 57)}…` : sourceUrl;
    }
}
