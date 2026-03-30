let agentTestArtifactPreview = null;
let agentTestLastRenderedPage = null;
let agentTestRenderSequence = 0;

const AGENT_TEST_PAGE_FLOW = [
    { page: "hub", label: "Hub", path: "/agent-test.html", hint: "세션 · 토큰 · 상태" },
    { page: "url", label: "Benchmark", path: "/agent-test-url.html", hint: "URL · 프로젝트" },
    { page: "analysis", label: "Analysis", path: "/agent-test-analysis.html", hint: "Reference · Intake" },
    { page: "chat", label: "Planning", path: "/agent-test-chat.html", hint: "Angles · Brief" },
    { page: "guide", label: "Guide", path: "/agent-test-guide.html", hint: "Generate · Preview" }
];

const AGENT_TEST_PAGE_META = {
    hub: {
        eyebrow: "Agent Test Hub",
        title: "실제 시스템을 검증하는 운영 콘솔",
        subtitle: "세션, JWT, project 상태, 타임라인을 한 화면에서 확인하고 다음 단계로 자연스럽게 이동합니다.",
        footer: "권장 흐름은 Hub → Benchmark → Analysis → Planning → Guide 입니다."
    },
    url: {
        eyebrow: "Benchmark Intake",
        title: "Benchmark URL을 실제 project에 연결",
        subtitle: "프로젝트 메타를 정리하고 benchmark URL을 제출하면 Temporal 워커가 실제 다운로드와 분석을 맡습니다.",
        footer: "fixture:// URL은 다운로드를 건너뛰고, 실 URL만 GPU 워커로 내려갑니다."
    },
    analysis: {
        eyebrow: "Benchmark Analysis",
        title: "분석 결과를 읽고 reference selection으로 이어가기",
        subtitle: "실제 benchmark 결과를 바탕으로 구조, 편집 리듬, 톤, 훅 포인트를 선택한 뒤 intake를 제출합니다.",
        footer: "reference selection과 intake가 완료되면 planning이 자동으로 이어집니다."
    },
    chat: {
        eyebrow: "Planning Workspace",
        title: "기획 각도를 비교하고 brief를 정제",
        subtitle: "후보 각도를 빠르게 비교하고, planning 메시지와 brief 검토를 한 화면에서 처리합니다.",
        footer: "Enter 키로 planning 메시지를 보내고, brief는 승인 또는 수정 요청으로 마무리합니다."
    },
    guide: {
        eyebrow: "Generation Control",
        title: "승인된 brief로 생성하고 산출물을 미리보기",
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
    PRODUCT_PROMOTION: "제품 프로모션"
};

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
        description: "각도 비교, planning 메시지, brief 검토"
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
    document.title = `${AGENT_TEST_PAGE_META[page]?.title || "Agent Test"} · BUKAE`;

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
    document.title = "BUKAE Agent Test · Error";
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
    document.title = `${AGENT_TEST_PAGE_META[page]?.title || "Agent Test"} · Project Required`;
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
    const timeline = Array.isArray(state.timeline) ? state.timeline.slice(0, 6) : [];
    const statusLabel = project ? humanizeStatus(project.status) : "새 세션";
    const currentStep = project?.currentStep || "PROJECT_CREATED";
    const benchmarkLabel = state.draft.sourceUrl || project?.benchmarkUrl || "미제출";
    const tokenLabel = normalizeJwtToken(state.draft.jwtToken) ? "JWT 설정됨" : "JWT 미설정";

    root.innerHTML = buildShell("hub", {
        title: AGENT_TEST_PAGE_META.hub.title,
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.hub.subtitle)}</span>
            <span class="agent-inline-meta">
                <span class="agent-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(statusLabel)}</span>
                <span class="agent-chip">${escapeHTML(humanizeStep(currentStep))}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="project-start-fresh">새 project로 시작</button>
            ${canCancelCurrentProject()
                ? '<button class="agent-button agent-button--secondary" type="button" data-agent-action="project-cancel">현재 project 취소</button>'
                : '<a class="agent-button agent-button--secondary" href="/agent-test-url.html" data-agent-skip-project-id="true">Benchmark 화면 열기</a>'}
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="hub-refresh">현재 project 새로고침</button>
            <button class="agent-button agent-button--ghost" type="button" data-agent-action="hub-clear">세션 초기화</button>
        `,
        heroCardsHTML: [
            buildHeroCard("project", project?.title || "없음"),
            buildHeroCard("current step", humanizeStep(currentStep)),
            buildHeroCard("benchmark", benchmarkLabel),
            buildHeroCard("jwt token", tokenLabel)
        ].join(""),
        leftHTML: [
            buildPanel({
                eyebrow: "Session",
                title: "세션 정보와 JWT",
                leadHTML: "이 화면에서 project 상태와 인증 토큰을 확인하고, 다음 benchmark 입력으로 넘어갈 수 있습니다.",
                metaHTML: project ? `<span class="agent-chip is-success">${escapeHTML(humanizeStatus(project.status))}</span>` : `<span class="agent-chip is-neutral">새 세션</span>`,
                bodyHTML: `
                    ${buildStatGrid([
                        { title: "project id", value: state.projectId || "없음" },
                        { title: "workflow id", value: project?.activeWorkflowId || "없음" },
                        { title: "run id", value: project?.activeRunId || "없음" },
                        { title: "active brief", value: project?.activeBriefVersionId || "없음" },
                        { title: "current step", value: humanizeStep(currentStep) },
                        { title: "benchmark", value: benchmarkLabel }
                    ])}
                    <div class="agent-fieldset" style="margin-top: 14px;">
                        <div class="agent-fieldset__title">Authentication</div>
                        <div class="agent-field">
                            <label class="agent-label" for="agent-jwt-token">JWT 토큰</label>
                            <textarea class="agent-textarea" id="agent-jwt-token" rows="4" placeholder="Bearer 없이 raw JWT를 붙여넣어도 됩니다.">${escapeHTML(state.draft.jwtToken || "")}</textarea>
                            <div class="agent-copy">토큰은 sessionStorage에만 저장되고, 이후 모든 실제 API 요청의 Authorization 헤더로 사용됩니다.</div>
                        </div>
                    </div>
                `,
                footerHTML: `
                    <span class="agent-chip ${normalizeJwtToken(state.draft.jwtToken) ? "is-success" : "is-warning"}">${escapeHTML(tokenLabel)}</span>
                    <span class="agent-chip">${escapeHTML(state.projectId ? `project ${shortId(state.projectId)}` : "새 세션")}</span>
                    <button class="agent-button agent-button--ghost" type="button" data-agent-action="hub-clear-token">토큰 지우기</button>
                `
            }),
            buildPanel({
                eyebrow: "Timeline",
                title: "최근 이벤트",
                leadHTML: "backend가 저장한 timeline projection을 그대로 읽습니다.",
                bodyHTML: timeline.length ? buildTimelineList(timeline) : buildEmptyState("아직 이벤트가 없습니다."),
                footerHTML: `<span class="agent-chip is-neutral">최근 ${timeline.length}개</span>`
            })
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Process",
                title: "전체 흐름",
                leadHTML: "현재 project의 step과 상태를 기준으로 다음 행동을 빠르게 판단할 수 있습니다.",
                bodyHTML: buildStepRail(currentStep),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(AGENT_TEST_PAGE_META.hub.footer)}</span>`
            }),
            buildPanel({
                eyebrow: "Environment",
                title: "운영 노트",
                leadHTML: "실제 benchmark URL은 Temporal 워커가 내려받고, 분석 결과는 backend에 다시 반영됩니다.",
                bodyHTML: buildStatGrid([
                    { title: "JWT", value: tokenLabel },
                    { title: "benchmark", value: benchmarkLabel },
                    { title: "project", value: state.projectId || "없음" },
                    { title: "polling", value: isPage("analysis") || isPage("chat") || isPage("guide") ? "active" : "idle" }
                ]) + (project
                    ? `<div class="agent-copy" style="margin-top: 12px;">${escapeHTML(
                        canCancelCurrentProject()
                            ? "현재 project가 진행 중이면 여기서 취소하고 새 project로 다시 시작할 수 있습니다."
                            : "종료된 project는 읽기 전용으로 남고, 새 project는 별도로 시작할 수 있습니다."
                    )}</div>`
                    : "")
            })
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>BUKAE Agent Test</strong>
                <span>${escapeHTML(AGENT_TEST_PAGE_META.hub.footer)}</span>
            </div>
        `
    });

    bindHubPage(initial);
}

function renderUrlPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const sourceValue = state.draft.sourceUrl || project?.benchmarkUrl || "";
    const referenceValue = state.draft.requestedReferencePoints || "";
    const projectTitleValue = state.draft.projectTitle || guessTitleFromSource(sourceValue);
    const testLabelValue = state.draft.testLabel || `agent-${new Date().toISOString().slice(0, 10)}`;
    const reuseCurrentProject = shouldReuseCurrentProject();
    const projectFlowNote = reuseCurrentProject
        ? "아직 benchmark가 없는 새 project를 재사용합니다."
        : project
            ? `현재 project는 ${humanizeStatus(project.status)} 상태라 새 benchmark 제출 시 새 project가 자동 생성됩니다.`
            : "현재 선택된 project가 없어서 제출 시 새 project가 생성됩니다.";

    root.innerHTML = buildShell("url", {
        title: AGENT_TEST_PAGE_META.url.title,
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.url.subtitle)}</span>
            <span class="agent-inline-meta">
                <span class="agent-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(project ? humanizeStatus(project.status) : "새 세션")}</span>
                <span class="agent-chip">${escapeHTML(project ? humanizeStep(project.currentStep) : "PROJECT_CREATED")}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="project-start-fresh">새 project로 전환</button>
            ${canCancelCurrentProject()
                ? '<button class="agent-button agent-button--secondary" type="button" data-agent-action="project-cancel-and-start-fresh">현재 project 취소 후 새로 시작</button>'
                : '<a class="agent-button agent-button--secondary" href="/agent-test.html" data-agent-skip-project-id="true">Hub로 돌아가기</a>'}
            <button class="agent-button agent-button--ghost" type="button" data-agent-action="hub-refresh">현재 project 새로고침</button>
        `,
        heroCardsHTML: [
            buildHeroCard("project title", projectTitleValue || "없음"),
            buildHeroCard("source url", sourceValue || "미입력"),
            buildHeroCard("test label", testLabelValue),
            buildHeroCard("reference hints", referenceValue ? String(splitList(referenceValue).length) + "개" : "미입력")
        ].join(""),
        leftHTML: [
            buildPanel({
                eyebrow: "Project Setup",
                title: "프로젝트 메타",
                leadHTML: `benchmark를 제출하기 전에 프로젝트 제목, 테스트 라벨, 메모를 먼저 정리합니다. <strong>${escapeHTML(projectFlowNote)}</strong>`,
                bodyHTML: `
                    <form id="agent-url-form" class="agent-workbench-grid">
                        ${buildFieldSet("기본 정보", [
                            buildFieldGroup({
                                id: "agent-project-title",
                                label: "프로젝트 제목",
                                value: projectTitleValue,
                                placeholder: "프로젝트 제목",
                                span: 2
                            }),
                            buildFieldGroup({
                                id: "agent-test-label",
                                label: "테스트 라벨",
                                value: testLabelValue,
                                placeholder: "qa-e2e-01"
                            }),
                            buildFieldGroup({
                                id: "agent-project-memo",
                                label: "메모",
                                value: state.draft.projectMemo || "agent-test production console",
                                placeholder: "실험 목적이나 확인 포인트를 적어주세요.",
                                type: "textarea",
                                span: 2,
                                rows: 3
                            })
                        ])}
                        ${buildFieldSet("Benchmark URL", [
                            buildFieldGroup({
                                id: "agent-source-url",
                                label: "벤치마크 URL",
                                value: sourceValue,
                                placeholder: "https://... 또는 fixture://...",
                                span: 2
                            }),
                            buildFieldGroup({
                                id: "agent-requested-reference-points",
                                label: "초기 참고 포인트",
                                value: referenceValue || "hook, proof",
                                placeholder: "hook, proof",
                                type: "textarea",
                                span: 2,
                                rows: 3
                            })
                        ])}
                        <div class="agent-actions" style="grid-column: span 2;">
                            <button class="agent-button agent-button--primary" type="submit">benchmark 제출</button>
                            <button class="agent-button agent-button--secondary" type="button" data-agent-action="project-start-fresh">새 project로 전환</button>
                            <button class="agent-button agent-button--ghost" type="button" data-agent-action="hub-refresh">project 새로고침</button>
                        </div>
                    </form>
                `,
                footerHTML: `
                    <span class="agent-chip ${reuseCurrentProject ? "is-success" : "is-warning"}">${escapeHTML(reuseCurrentProject ? "현재 project 재사용" : "새 project 자동 생성")}</span>
                    <span class="agent-chip is-neutral">실 URL은 다운로드 후 분석됩니다.</span>
                    <span class="agent-chip is-neutral">fixture:// 는 바로 fixture analysis로 이어집니다.</span>
                `
            }),
            buildPanel({
                eyebrow: "Why it matters",
                title: "다운로드와 분석 흐름",
                leadHTML: "입력한 URL은 backend에서 normalization을 거친 뒤 Temporal signal로 전달되고, GPU 워커가 실제 다운로드와 분석을 담당합니다.",
                bodyHTML: buildStatGrid([
                    { title: "project id", value: state.projectId || "없음" },
                    { title: "current step", value: project ? humanizeStep(project.currentStep) : "PROJECT_CREATED" },
                    { title: "source url", value: sourceValue || "미입력" },
                    { title: "reference hints", value: referenceValue ? `${splitList(referenceValue).length}개` : "미입력" }
                ]),
                footerHTML: `<span class="agent-chip is-warning">Temporal + GPU worker</span>`
            })
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Live Preview",
                title: "입력 미리보기",
                leadHTML: "이 카드들은 입력 상태를 즉시 반영하는 읽기 전용 미리보기입니다.",
                bodyHTML: `
                    <div class="agent-preview-grid">
                        <article class="agent-preview-card">
                            <strong>project title</strong>
                            <span id="agent-live-project-title">${escapeHTML(projectTitleValue || "없음")}</span>
                        </article>
                        <article class="agent-preview-card">
                            <strong>test label</strong>
                            <span id="agent-live-test-label">${escapeHTML(testLabelValue)}</span>
                        </article>
                        <article class="agent-preview-card">
                            <strong>source url</strong>
                            <span id="agent-live-source-url">${escapeHTML(sourceValue || "미입력")}</span>
                        </article>
                        <article class="agent-preview-card">
                            <strong>reference hints</strong>
                            <span id="agent-live-reference-hints">${escapeHTML(referenceValue || "미입력")}</span>
                        </article>
                    </div>
                `,
                footerHTML: `<span class="agent-chip ${sourceValue ? "is-success" : "is-warning"}">${escapeHTML(sourceValue ? "입력됨" : "대기 중")}</span>`
            }),
            buildPanel({
                eyebrow: "Process",
                title: "진행 단계",
                leadHTML: "Benchmark를 제출하면 analysis 페이지로 자연스럽게 이동합니다.",
                bodyHTML: buildStepRail(project?.currentStep || "PROJECT_CREATED"),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(AGENT_TEST_PAGE_META.url.footer)}</span>`
            })
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>입력 팁</strong>
                <span>실 URL을 넣으면 GPU 워커가 다운로드를 책임지고, fixture URL은 빠르게 preview만 확인합니다.</span>
            </div>
        `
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
    const readyChip = benchmark.readyForReferenceSelection ? `<span class="agent-chip is-success">reference ready</span>` : `<span class="agent-chip is-warning">analysis pending</span>`;
    const benchmarkTitle = benchmark?.benchmarkProfile?.title || state.project?.title || "벤치마킹 영상";
    const sourceLabel = benchmark?.benchmarkProfile?.source_label || submission.normalizedSourceUrl || submission.sourceUrl || "source";
    const currentStep = state.project?.currentStep || "BENCHMARK_ANALYSIS";
    const selectedDimensions = Array.isArray(state.draft.selectedDimensions) ? state.draft.selectedDimensions : [];

    root.innerHTML = buildShell("analysis", {
        title: AGENT_TEST_PAGE_META.analysis.title,
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.analysis.subtitle)}</span>
            <span class="agent-inline-meta">
                ${readyChip}
                <span class="agent-chip">${escapeHTML(humanizeStep(currentStep))}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="analysis-refresh">분석 새로고침</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-url.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">URL로 돌아가기</a>
        `,
        heroCardsHTML: [
            buildHeroCard("analysis status", benchmark.analysisStatus || "대기 중"),
            buildHeroCard("benchmark title", benchmarkTitle),
            buildHeroCard("source label", sourceLabel),
            buildHeroCard("selected dimensions", selectedDimensions.length ? `${selectedDimensions.length}개` : "0개")
        ].join(""),
        leftHTML: [
            buildPanel({
                eyebrow: "Benchmark Summary",
                title: "분석 결과 개요",
                leadHTML: "실제 benchmark analysis 결과를 읽고 reference selection과 intake로 넘어갈 수 있도록 정리합니다.",
                metaHTML: readyChip,
                bodyHTML: buildStatGrid([
                    { title: "hook", value: benchmark.hookSummary || benchmark.videoTypeGuess || "분석 대기" },
                    { title: "edit pace", value: benchmark.editPace || benchmark.benchmarkDna?.edit_pace || "분석 대기" },
                    { title: "persuasion", value: benchmark.persuasionStructureSummary || "분석 대기" },
                    { title: "target audience", value: benchmark.targetAudienceGuess || "분석 대기" },
                    { title: "analysis version", value: benchmark.analysisVersion || "미확인" },
                    { title: "analysis id", value: benchmark.benchmarkAnalysisId || "미확인" }
                ]),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(benchmark?.riskReport?.cta_risk || "cta risk 미확인")}</span>`
            }),
            renderReferenceSelectionPanel(),
            renderCategoryAndIntakePanel()
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Submission Snapshot",
                title: "현재 분석 상태",
                leadHTML: "benchmark 제출 이후 backend가 저장한 상태를 그대로 확인합니다.",
                bodyHTML: buildStatGrid([
                    { title: "project id", value: state.projectId || "없음" },
                    { title: "submission id", value: submission.benchmarkSubmissionId || "없음" },
                    { title: "normalized url", value: submission.normalizedSourceUrl || "없음" },
                    { title: "current step", value: humanizeStep(currentStep) },
                    { title: "benchmark ready", value: benchmark.readyForReferenceSelection ? "yes" : "no" },
                    { title: "status", value: humanizeStatus(state.project?.status || "CREATED") }
                ]),
                footerHTML: `<span class="agent-chip ${benchmark.readyForReferenceSelection ? "is-success" : "is-warning"}">${escapeHTML(benchmark.readyForReferenceSelection ? "reference selection 가능" : "분석 진행 중")}</span>`
            }),
            buildPanel({
                eyebrow: "Workflow",
                title: "다음 단계",
                leadHTML: "reference selection과 intake가 끝나면 planning으로 넘어갑니다.",
                bodyHTML: buildStepRail(currentStep),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(AGENT_TEST_PAGE_META.analysis.footer)}</span>`
            })
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>분석 체크포인트</strong>
                <span>구조, 편집 리듬, 톤, 훅 포인트를 읽고, backend가 허용한 reference selection만 UI에서 선택합니다.</span>
            </div>
        `
    });

    bindAnalysisForms(initial);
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
        title: AGENT_TEST_PAGE_META.chat.title,
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.chat.subtitle)}</span>
            <span class="agent-inline-meta">
                <span class="agent-chip ${planning.planningStatus === "COMPLETED" ? "is-success" : "is-neutral"}">${escapeHTML(planning.planningStatus || "PENDING")}</span>
                <span class="agent-chip">${escapeHTML(angles.length ? `${angles.length}개 angle` : "angle 없음")}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="planning-submit-message">planning 메시지 제출</button>
            <button class="agent-button agent-button--ghost" type="button" data-agent-action="planning-refresh-options">angle 새로고침</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-analysis.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">Analysis로 돌아가기</a>
        `,
        heroCardsHTML: [
            buildHeroCard("planning status", planning.planningStatus || "PENDING"),
            buildHeroCard("selected angle", selectedAngle?.title || "없음"),
            buildHeroCard("brief count", String(briefs.length)),
            buildHeroCard("latest summary", planning.latestSummary || "대기 중")
        ].join(""),
        leftHTML: [
            buildPanel({
                eyebrow: "Candidate Angles",
                title: "각도 비교",
                leadHTML: "후보 각도를 카드 단위로 비교하고, 가장 설득력 있는 방향을 선택합니다.",
                metaHTML: `<span class="agent-chip is-neutral">${escapeHTML(selectedAngle?.title || "selected angle")}</span>`,
                bodyHTML: angles.length ? buildAngleGrid(angles, selectedIndex) : buildEmptyState("아직 candidate angle이 없습니다."),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(AGENT_TEST_PAGE_META.chat.footer)}</span>`
            }),
            buildPanel({
                eyebrow: "Composer",
                title: "planning 메시지",
                leadHTML: "짧은 지시문이나 수정 요청을 보내면 backend가 planning message로 기록합니다.",
                bodyHTML: `
                    <div class="agent-fieldset">
                        <div class="agent-fieldset__title">Message</div>
                        <div class="agent-field">
                            <label class="agent-label" for="agent-planning-message">planning 메시지</label>
                            <textarea class="agent-textarea" id="agent-planning-message" rows="4" placeholder="기획 방향을 더 공격적으로 바꿔줘">${escapeHTML(state.draft.planningMessage || "")}</textarea>
                            <div class="agent-copy">Enter 키로 바로 전송할 수 있고, Shift+Enter는 줄바꿈입니다.</div>
                        </div>
                        <article class="agent-preview-card" style="margin-top: 12px;">
                            <strong>live reply</strong>
                            <span id="agent-planning-live-reply">${escapeHTML(buildPlanningReplyText(selectedAngle, state.draft.planningMessage || ""))}</span>
                        </article>
                    </div>
                `,
                footerHTML: `
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="planning-submit-message">메시지 제출</button>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="planning-refresh-options">angle 다시 받기</button>
                    <span class="agent-chip is-neutral">refresh mode: ${escapeHTML(state.draft.planningRefreshMode || "more_options")}</span>
                `
            }),
            buildPanel({
                eyebrow: "Transcript",
                title: "planning 기록",
                leadHTML: "backend가 저장한 planning message와 assistant summary를 그대로 보여줍니다.",
                bodyHTML: messages.length ? buildTranscriptList(messages) : buildEmptyState("아직 planning message가 없습니다.")
            }),
            buildBriefReviewPanel(brief, briefs)
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Planning Snapshot",
                title: "현재 상태",
                leadHTML: "선택된 angle, planning 상태, 그리고 brief 검토 결과를 한 번에 봅니다.",
                bodyHTML: buildStatGrid([
                    { title: "planning status", value: planning.planningStatus || "PENDING" },
                    { title: "selected angle", value: selectedAngle?.title || "없음" },
                    { title: "selected index", value: String(selectedIndex + 1) },
                    { title: "brief versions", value: String(briefs.length) },
                    { title: "current step", value: humanizeStep(state.project?.currentStep || "PLANNING") },
                    { title: "last summary", value: planning.latestSummary || "대기 중" }
                ]),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(angles.length ? "Enter로 메시지 제출 가능" : "angles를 먼저 새로 받아보세요")}</span>`
            }),
            buildPanel({
                eyebrow: "Process",
                title: "다음 단계",
                leadHTML: "brief 승인 후 generation으로 넘어갑니다.",
                bodyHTML: buildStepRail(state.project?.currentStep || "PLANNING")
            })
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>Planning 운영 팁</strong>
                <span>각도 카드와 transcript, brief review를 한 번에 보면 의사결정이 훨씬 빨라집니다.</span>
            </div>
        `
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
        heroCardsHTML: [
            buildHeroCard("generation status", guide.generationStatus || "READY"),
            buildHeroCard("brief version", state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "없음"),
            buildHeroCard("variant count", String(state.draft.variantCount || "1")),
            buildHeroCard("artifact type", selectedArtifactType)
        ].join(""),
        leftHTML: [
            buildPanel({
                eyebrow: "Generation Control",
                title: "생성 요청",
                leadHTML: "승인된 brief를 선택하고 generation mode와 variant 수를 지정합니다.",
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
            buildQualitySurfacePanel(),
            buildArtifactManifestPanel(artifacts),
            buildGuidePreviewDrawer()
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "Generation Snapshot",
                title: "현재 상태",
                leadHTML: "생성 요청과 artifact 상태를 한 번에 추적합니다.",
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
            buildPanel({
                eyebrow: "Production Surface",
                title: "산출물 표면",
                leadHTML: "planningArtifacts, generationQualityReview, variantBundle, productionSurface를 함께 확인합니다.",
                bodyHTML: buildProductionSurfacePanel(),
                footerHTML: `<span class="agent-chip is-neutral">${escapeHTML(AGENT_TEST_PAGE_META.guide.footer)}</span>`
            }),
            buildPanel({
                eyebrow: "Process",
                title: "다음 단계",
                leadHTML: "generation 완료 후에는 artifact preview를 열어 세부 내용을 검토할 수 있습니다.",
                bodyHTML: buildStepRail(currentStep)
            })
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
    return `
        <div class="agent-app" data-agent-shell="${escapeAttribute(page)}">
            ${buildTopbar(page)}
            ${errorBannerHTML}
            <section class="agent-hero reveal" style="--stagger:1;">
                <div class="agent-hero__copy">
                    <div class="agent-eyebrow">${escapeHTML(meta.eyebrow)}</div>
                    <h1>${escapeHTML(options.title || meta.title)}</h1>
                    <p>${options.subtitleHTML || escapeHTML(meta.subtitle)}</p>
                    <div class="agent-hero__actions">${options.actionsHTML || ""}</div>
                </div>
                <aside class="agent-hero__rail">
                    ${options.heroCardsHTML || ""}
                </aside>
            </section>
            <section class="agent-layout">
                <div class="agent-column">
                    ${options.leftHTML || ""}
                </div>
                <aside class="agent-column">
                    ${options.rightHTML || ""}
                </aside>
            </section>
            ${options.footerHTML ? `<footer class="agent-footer reveal" style="--stagger:${agentTestRenderSequence++};">${options.footerHTML}</footer>` : ""}
        </div>
    `;
}

function buildTopbar(page) {
    const project = state.project;
    const statusLabel = project ? humanizeStatus(project.status) : "새 세션";
    const stepLabel = project ? humanizeStep(project.currentStep || "PROJECT_CREATED") : "프로젝트 없음";
    const tokenLabel = normalizeJwtToken(state.draft.jwtToken) ? "JWT 설정됨" : "JWT 미설정";
    const projectLabel = state.projectId ? `project ${shortId(state.projectId)}` : "새 세션";

    return `
        <header class="agent-topbar reveal" style="--stagger:0;">
            <div class="agent-brand">
                <div class="agent-brand__mark">BK</div>
                <div class="agent-brand__copy">
                    <strong>BUKAE Agent Test</strong>
                    <span>${escapeHTML(AGENT_TEST_PAGE_META[page]?.subtitle || "실제 backend 상태를 검증하는 운영 콘솔")}</span>
                </div>
            </div>
            <div class="agent-topbar__meta">
                <div class="agent-status-row">
                    <span class="agent-chip ${project ? "is-success" : "is-neutral"}" data-agent-role="project-chip">${escapeHTML(projectLabel)}</span>
                    <span class="agent-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(statusLabel)}</span>
                    <span class="agent-chip">${escapeHTML(stepLabel)}</span>
                    <span class="agent-chip ${normalizeJwtToken(state.draft.jwtToken) ? "is-success" : "is-warning"}" data-agent-role="jwt-chip">${escapeHTML(tokenLabel)}</span>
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

function buildHeroCard(title, value) {
    return `
        <article class="agent-hero__card reveal" style="--stagger:${agentTestRenderSequence++};">
            <strong>${escapeHTML(title)}</strong>
            <span>${escapeHTML(value || "없음")}</span>
        </article>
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
            <pre class="agent-code">${escapeHTML(compactJson(item.payload || {}))}</pre>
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

function buildFieldGroup({ id, label, value = "", placeholder = "", type = "text", rows = 3, span = 1, help = "", options = [] }) {
    const spanStyle = span === 2 ? ' style="grid-column: span 2;"' : "";
    let controlHTML = "";
    if (type === "textarea") {
        controlHTML = `<textarea class="agent-textarea" id="${escapeAttribute(id)}" rows="${rows}" placeholder="${escapeAttribute(placeholder || label)}">${escapeHTML(value)}</textarea>`;
    } else if (type === "select") {
        controlHTML = `
            <select class="agent-select" id="${escapeAttribute(id)}">
                ${options.map((option) => `<option value="${escapeAttribute(option.value)}" ${String(option.value) === String(value) ? "selected" : ""}>${escapeHTML(option.label)}</option>`).join("")}
            </select>
        `;
    } else {
        controlHTML = `<input class="agent-input" id="${escapeAttribute(id)}" type="${escapeAttribute(type)}" value="${escapeAttribute(value)}" placeholder="${escapeAttribute(placeholder || label)}">`;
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
    const summarySource = guidePreview.summary_cards || guidePreview.summaryCards || guidePreview.summary || guidePreview;
    const cards = normalizeCardItems(summarySource, [
        {
            title: "메인 훅",
            value: guessObjectTitle(guidePreview, ["hook", "hook_summary", "opening_hook", "title"]) || guide.guideUrl || "—"
        },
        {
            title: "quality review",
            value: renderCompactObject(guide.generationQualityReview || guidePreview.generation_quality_review || {})
        },
        {
            title: "variant bundle",
            value: renderCompactObject(guide.variantBundle || guidePreview.variant_bundle || {})
        },
        {
            title: "production surface",
            value: renderCompactObject(guidePreview.production_surface || guidePreview.productionSurface || {})
        }
    ]);

    return buildPanel({
        eyebrow: "Guide Preview",
        title: "생성 결과 미리보기",
        leadHTML: "generation artifact가 준비되면 핵심 요약 카드, scene, script, checklist를 바로 확인할 수 있습니다.",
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

function buildQualitySurfacePanel() {
    const planningSurface = state.planning?.planningArtifacts || {};
    const generationReview = state.generation?.generationQualityReview || {};
    const variantBundle = state.generation?.variantBundle || state.generation?.guidePreview?.variant_bundle || {};
    const productionSurface = {
        output_audit_report: state.generation?.guidePreview?.output_audit_report || state.generation?.guidePreview?.outputAuditReport || {},
        script_payload: state.generation?.guidePreview?.script_payload || state.generation?.guidePreview?.scriptPayload || {},
        production_surface: state.generation?.guidePreview?.production_surface || state.generation?.guidePreview?.productionSurface || {}
    };

    return buildPanel({
        eyebrow: "Quality Surface",
        title: "planning / generation / production 검증표면",
        leadHTML: "실제 backend 객체를 compact summary로 보여주어, QA 중에 구조를 빠르게 파악할 수 있습니다.",
        bodyHTML: buildStatGrid([
            { title: "planning surface", value: renderCompactObject(planningSurface) },
            { title: "generation quality review", value: renderCompactObject(generationReview) },
            { title: "variant bundle", value: renderCompactObject(variantBundle) },
            { title: "production surface", value: renderCompactObject(productionSurface) }
        ])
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
        leadHTML: "artifact endpoint와 generation response를 함께 확인합니다.",
        bodyHTML: `<div class="agent-preview-grid">${listHTML}</div>`
    });
}

function buildProductionSurfacePanel() {
    const guidePreview = state.generation?.guidePreview || {};
    const summarySource = guidePreview.production_surface || guidePreview.productionSurface || {};
    return `
        <div class="agent-preview-grid">
            ${normalizeCardItems(summarySource).slice(0, 4).map((item) => `
                <article class="agent-preview-card">
                    <strong>${escapeHTML(item.title)}</strong>
                    <span>${escapeHTML(item.value || "없음")}</span>
                </article>
            `).join("") || buildEmptyState("production surface 데이터가 아직 없습니다.")}
        </div>
    `;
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
                    ${normalizeCardItems({
                        projectBrief: selectedBrief.projectBrief,
                        adaptationRules: selectedBrief.adaptationRules,
                        riskReport: selectedBrief.riskReport
                    }).map((item) => `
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
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise">brief 수정 요청</button>
        `
    });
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
        <div class="agent-message-grid">
            ${messages.map((message) => renderPlanningMessage(message)).join("")}
        </div>
    `;
}

function renderPlanningMessage(message) {
    const role = String(message.role || "assistant").toLowerCase();
    return `
        <article class="agent-message ${role === "user" ? "is-user" : "is-assistant"}">
            <div class="agent-message__meta">
                <span>${escapeHTML(message.role || "assistant")} · ${escapeHTML(message.messageType || "message")}</span>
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
    const title = guessObjectTitle(angle, ["title", "name", "angle_title", "label", "summary"]) || `angle ${index + 1}`;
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

function renderCategoryAndIntakePanel() {
    const category = state.draft.category || "PRODUCT_PROMOTION";
    return buildPanel({
        eyebrow: "Category & Intake",
        title: "카테고리와 인풋 제출",
        leadHTML: "현재 backend는 PRODUCT_PROMOTION만 정식 지원합니다. 인풋은 product, offer, target, CTA 중심으로 정리합니다.",
        bodyHTML: `
            <div class="agent-chip-grid" data-agent-role="category-chips">
                <button type="button" class="agent-chip agent-chip--toggle is-active" data-category="PRODUCT_PROMOTION" aria-pressed="${category === "PRODUCT_PROMOTION" ? "true" : "false"}">
                    ${escapeHTML(CATEGORY_LABELS.PRODUCT_PROMOTION)}
                </button>
            </div>
            ${buildIntakeFieldMarkup(state.draft.intake)}
        `,
        footerHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="analysis-submit-category">category 선택</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="analysis-submit-intake">intake 제출</button>
        `
    });
}

function buildIntakeFieldMarkup(intake) {
    const fieldsets = [
        buildFieldSet("브랜드 기본", [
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
                id: "agent-intake-one-line",
                label: "한 줄 소개",
                value: intake.oneLineIntro || "",
                placeholder: "한 줄 소개",
                span: 2
            })
        ]),
        buildFieldSet("문제와 가치", [
            buildFieldGroup({
                id: "agent-intake-core-problem",
                label: "핵심 문제",
                value: intake.coreProblem || "",
                placeholder: "핵심 문제",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-core-benefits",
                label: "핵심 장점",
                value: intake.coreBenefits || "",
                placeholder: "핵심 장점",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-proof-points",
                label: "신뢰 근거",
                value: intake.proofPoints || "",
                placeholder: "신뢰 근거",
                type: "textarea",
                rows: 3,
                span: 2
            })
        ]),
        buildFieldSet("오퍼와 타겟", [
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
                placeholder: "타겟 고객"
            }),
            buildFieldGroup({
                id: "agent-intake-cta-goal",
                label: "CTA 목표",
                value: intake.ctaGoal || "",
                placeholder: "CTA 목표",
                span: 2
            })
        ]),
        buildFieldSet("제작 방향", [
            buildFieldGroup({
                id: "agent-intake-face-exposure",
                label: "얼굴 노출 계획",
                value: intake.faceExposurePlan || "",
                placeholder: "얼굴 노출 계획"
            }),
            buildFieldGroup({
                id: "agent-intake-narration",
                label: "나레이션 방식",
                value: intake.narrationStyle || "",
                placeholder: "나레이션 방식"
            }),
            buildFieldGroup({
                id: "agent-intake-duration",
                label: "목표 길이(초)",
                value: intake.targetDurationSec || "",
                placeholder: "15",
                type: "number"
            })
        ]),
        buildFieldSet("문구 제약", [
            buildFieldGroup({
                id: "agent-intake-must-include",
                label: "꼭 넣고 싶은 문구",
                value: intake.mustIncludePhrases || "",
                placeholder: "꼭 넣고 싶은 문구",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-avoid",
                label: "피하고 싶은 표현",
                value: intake.avoidPhrases || "",
                placeholder: "피하고 싶은 표현",
                type: "textarea",
                rows: 3,
                span: 2
            })
        ])
    ];

    return `<div class="agent-workbench-grid">${fieldsets.join("")}</div>`;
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
    const titleInput = document.querySelector("#agent-project-title");
    const memoInput = document.querySelector("#agent-project-memo");
    const labelInput = document.querySelector("#agent-test-label");
    const referenceInput = document.querySelector("#agent-requested-reference-points");

    bindDraftInput(titleInput, "projectTitle");
    bindDraftInput(memoInput, "projectMemo");
    bindDraftInput(labelInput, "testLabel");
    bindDraftInput(referenceInput, "requestedReferencePoints");
    bindDraftInput(sourceInput, "sourceUrl");

    if (sourceInput && !sourceInput.dataset.agentModernBound) {
        sourceInput.dataset.agentModernBound = "1";
        sourceInput.addEventListener("input", () => {
            const nextValue = sourceInput.value.trim();
            updateState((draft) => {
                draft.draft.sourceUrl = nextValue;
                if (!draft.draft.projectTitle) {
                    draft.draft.projectTitle = guessTitleFromSource(nextValue);
                }
            });
            if (titleInput && !titleInput.value.trim() && nextValue) {
                titleInput.value = guessTitleFromSource(nextValue);
            }
            syncUrlPreview();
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
                const requestedReferencePoints = splitList(state.draft.requestedReferencePoints);
                const benchmark = await apiRequest(`/projects/${project.projectId}/benchmark`, {
                    method: "POST",
                    body: {
                        sourceUrl,
                        requestedReferencePoints
                    }
                });

                updateState((draft) => {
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

    syncUrlPreview();
}

function syncUrlPreview() {
    const titleInput = document.querySelector("#agent-project-title");
    const labelInput = document.querySelector("#agent-test-label");
    const sourceInput = document.querySelector("#agent-source-url");
    const referenceInput = document.querySelector("#agent-requested-reference-points");

    const title = titleInput?.value || state.draft.projectTitle || guessTitleFromSource(sourceInput?.value || "");
    const label = labelInput?.value || state.draft.testLabel || `agent-${new Date().toISOString().slice(0, 10)}`;
    const source = sourceInput?.value || state.draft.sourceUrl || "미입력";
    const refs = referenceInput?.value || state.draft.requestedReferencePoints || "미입력";

    updateLiveText("#agent-live-project-title", title || "없음");
    updateLiveText("#agent-live-test-label", label || "없음");
    updateLiveText("#agent-live-source-url", source || "미입력");
    updateLiveText("#agent-live-reference-hints", refs || "미입력");
}

function updateLiveText(selector, value) {
    const node = document.querySelector(selector);
    if (node) {
        node.textContent = value;
    }
}

function bindAnalysisForms(initial = false) {
    bindDraftInput(document.querySelector("#agent-reference-notes"), "selectionNotes");
    bindIntakeFieldInputs();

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

    const categoryButton = document.querySelector("button[data-category='PRODUCT_PROMOTION']");
    if (categoryButton && !categoryButton.dataset.agentModernBound) {
        categoryButton.dataset.agentModernBound = "1";
        categoryButton.addEventListener("click", () => {
            updateState((draft) => {
                draft.draft.category = "PRODUCT_PROMOTION";
            });
            renderCurrentPage();
        });
    }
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

function buildPlanningReplyText(selectedAngle, message) {
    const promptCopy = message && String(message).trim()
        ? `“${String(message).trim()}” 기준으로 다시 묶어볼게요.`
        : "좋습니다. 현재 planning 결과를 기반으로 다시 정리해보겠습니다.";
    return `${promptCopy} ${selectedAngle?.summary || selectedAngle?.title || "selected angle"} 중심으로 next step을 이어갑니다.`;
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
        SUPERSEDED: "대체됨"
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

function buildPlanningReplyText(selectedAngle, message) {
    const promptCopy = message && String(message).trim()
        ? `“${String(message).trim()}” 기준으로 다시 묶어볼게요.`
        : "좋습니다. 현재 planning 결과를 기반으로 다시 정리해보겠습니다.";

    return `${promptCopy} ${selectedAngle?.summary || selectedAngle?.title || "selected angle"} 중심으로 next step을 이어갑니다.`;
}

function bindIntakeFieldInputs() {
    const mapping = {
        "agent-intake-product-url": "productUrl",
        "agent-intake-product-name": "productName",
        "agent-intake-one-line": "oneLineIntro",
        "agent-intake-core-problem": "coreProblem",
        "agent-intake-core-benefits": "coreBenefits",
        "agent-intake-proof-points": "proofPoints",
        "agent-intake-price-offer": "priceOrOffer",
        "agent-intake-target-customer": "targetCustomer",
        "agent-intake-cta-goal": "ctaGoal",
        "agent-intake-face-exposure": "faceExposurePlan",
        "agent-intake-narration": "narrationStyle",
        "agent-intake-duration": "targetDurationSec",
        "agent-intake-must-include": "mustIncludePhrases",
        "agent-intake-avoid": "avoidPhrases"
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

function renderPlanningReply(selectedAngle, message) {
    return `
        <span class="agent-copy">${escapeHTML(buildPlanningReplyText(selectedAngle, message))}</span>
    `;
}
