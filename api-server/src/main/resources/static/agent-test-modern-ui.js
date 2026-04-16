(() => {
let agentTestArtifactPreview = null;
let agentTestLastRenderedPage = null;
let agentTestRenderSequence = 0;

const AGENT_TEST_PAGE_FLOW = [
    { page: "hub", label: "시작", path: "/agent-test.html", hint: "시작 · 세션 · 토큰" },
    { page: "url", label: "벤치마크", path: "/agent-test-url.html", hint: "URL · 프로젝트" },
    { page: "analysis", label: "분석", path: "/agent-test-analysis.html", hint: "결과 읽기" },
    { page: "intake", label: "기획 설정", path: "/agent-test-intake.html", hint: "고정 입력 · 아이디어" },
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
        title: "벤치마크 URL을 실제 프로젝트에 연결",
        subtitle: "프로젝트 정보를 정리하고 벤치마크 URL을 제출하면 Temporal 워커가 실제 다운로드와 분석을 맡습니다.",
        footer: "fixture:// URL은 다운로드를 건너뛰고, 실 URL만 GPU 워커로 내려갑니다."
    },
    analysis: {
        eyebrow: "벤치마크 분석",
        title: "분석 결과를 정확히 읽고 다음 설정으로 이동",
        subtitle: "실제 benchmark 결과의 썸네일, 훅, 구조, 편집, CTA 전략을 먼저 이해합니다.",
        footer: "analysis 페이지에서는 선택을 받지 않고 분석 결과만 보여줍니다."
    },
    intake: {
        eyebrow: "기획 설정",
        title: "기획 설정과 초기 아이디어 입력",
        subtitle: "만들 영상의 기본 조건을 고르고, 이미 생각해둔 아이디어가 있으면 최대한 적어 AI 기획으로 넘깁니다.",
        footer: "기획 설정과 초기 아이디어가 정리되면 planning 단계에서 필요한 질문만 남도록 합니다."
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
        subtitle: "생성 설정, 품질 검증, 산출물 미리보기를 한 화면에 묶어 운영 콘솔처럼 다룹니다.",
        footer: "산출물 미리보기는 서랍 패널로 열리고, 실제 생성 결과를 그대로 확인합니다."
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
    PRODUCT_PROMOTION: "상품 홍보형",
    REVIEW: "후기/리뷰형",
    TUTORIAL: "정보 전달형 / 튜토리얼형",
    INFORMATION_TUTORIAL: "정보 전달형",
    VLOG: "브이로그형",
    DAILY_VLOG: "브이로그형",
    PERSONAL_BRANDING: "자기서사형",
    VENUE_PROMOTION: "공간/이벤트 홍보형",
    EVENT_PROMOTION: "공간/이벤트 홍보형",
    ENTERTAINMENT: "챌린지/밈 활용형"
};

const CATEGORY_OPTIONS = [
    "PRODUCT_PROMOTION",
    "REVIEW",
    "INFORMATION_TUTORIAL",
    "DAILY_VLOG",
    "PERSONAL_BRANDING",
    "EVENT_PROMOTION",
    "ENTERTAINMENT"
];
const SUPPORTED_INTAKE_CATEGORIES = CATEGORY_OPTIONS;
const FACE_EXPOSURE_OPTIONS = [
    { value: "face-cam", label: "얼굴 포함 직접 출연" },
    { value: "part-shot", label: "손/신체 일부만 등장" },
    { value: "voiceover", label: "목소리만" },
    { value: "no-face", label: "화면 녹화/자료 위주" }
];
const DURATION_BUCKET_OPTIONS = [
    { value: "15", label: "15초 이내" },
    { value: "30", label: "15~30초" },
    { value: "45", label: "30~45초" },
    { value: "60", label: "45~60초" }
];
const PLATFORM_OPTIONS = [
    { value: "YOUTUBE", label: "유튜브" },
    { value: "INSTAGRAM", label: "인스타그램" },
    { value: "TIKTOK", label: "틱톡" }
];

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
        description: "훅, 구조, 편집, CTA 근거 확인"
    },
    {
        step: "REFERENCE_SELECTION",
        title: "분석 근거 확인",
        description: "가져올 원리와 피할 요소를 읽기"
    },
    {
        step: "CATEGORY_SELECTION",
        title: "카테고리 선택",
        description: "만들 영상의 목적 확정"
    },
    {
        step: "INTAKE_FORM",
        title: "기획 설정",
        description: "고정 입력과 초기 아이디어 seed 수집"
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
        description: "가이드, 스크립트, 산출물을 생성"
    },
    {
        step: "RESULT",
        title: "결과",
        description: "생성 완료와 산출물 미리보기 확인"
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
    syncPendingButtons(root);
    agentTestLastRenderedPage = page;
}

window.agentTestModernRenderCurrentPage = renderCurrentPage;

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
                        <div class="agent-eyebrow">테스트 오류</div>
                        <h2>테스트 런타임을 불러오지 못했습니다.</h2>
                    </div>
                </div>
                <p class="agent-panel__lead">브라우저에서 실행하는 UI 레이어에서 오류가 발생했습니다. 아래 스택을 확인하고 다시 시도하세요.</p>
                <pre class="agent-code">${escapeHTML(error?.stack || error?.message || String(error))}</pre>
                <div class="agent-actions">
                    <a class="agent-button agent-button--primary" href="/agent-test.html">Hub로 돌아가기</a>
                    <button class="agent-button agent-button--secondary" type="button" onclick="window.location.reload()">다시 불러오기</button>
                </div>
            </section>
        </div>
    `;
}

window.agentTestModernRenderFatalError = renderFatalError;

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
                        <div class="agent-eyebrow">프로젝트 필요</div>
                        <h2>먼저 project를 생성해야 합니다.</h2>
                    </div>
                    <span class="agent-chip is-warning">프로젝트 없음</span>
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

window.agentTestModernRenderMissingProjectPage = renderMissingProjectPage;

function buildHubHeroPanel() {
    const hasProject = Boolean(state.projectId && state.project);
    const nextHref = getProjectContinuationHref();
    return `
        <section class="agent-hub-hero reveal" style="--stagger:${agentTestRenderSequence++};">
            <div class="agent-hub-hero__copy">
                <div class="agent-eyebrow">Creative Strategy Agent</div>
                <h1>레퍼런스 URL 하나로 숏폼 기획을 끝까지 설계합니다.</h1>
                <p>BUKAE는 벤치마크 영상을 분석하고, 고정 입력과 초기 아이디어를 받아 훅, 스토리, 촬영가이드, 스크립트까지 이어주는 인터뷰형 제작 에이전트입니다.</p>
                <div class="agent-actions agent-actions--hero">
                    <a class="agent-button agent-button--primary agent-button--large" href="/agent-test-url.html" data-agent-skip-project-id="true">벤치마크 URL로 시작</a>
                    ${hasProject ? `<a class="agent-button agent-button--secondary agent-button--large" href="${escapeAttribute(nextHref)}">현재 project 이어가기</a>` : ""}
                    <button class="agent-button agent-button--ghost agent-button--large" type="button" data-agent-action="process-open">전체 흐름 보기</button>
                </div>
            </div>
            <div class="agent-hub-hero__visual" aria-hidden="true">
                <div class="agent-orbit-card is-main">
                    <span>01</span>
                    <strong>URL 분석</strong>
                    <small>hook · story · CTA</small>
                </div>
                <div class="agent-orbit-card is-float-a">
                    <span>2.5</span>
                    <strong>Idea Seed</strong>
                    <small>이미 있는 생각을 먼저 수집</small>
                </div>
                <div class="agent-orbit-card is-float-b">
                    <span>AI</span>
                    <strong>기획 인터뷰</strong>
                    <small>필요한 슬롯만 질문</small>
                </div>
            </div>
        </section>
    `;
}

function buildHubProcessPreview(currentStep) {
    const activeIndex = getStepIndex(currentStep);
    const previewSteps = [
        { title: "URL 입력", description: "레퍼런스 영상 연결" },
        { title: "AI 분석", description: "훅, 구조, 편집, CTA 분해" },
        { title: "기획 설정", description: "카테고리, 얼굴, 길이, 환경" },
        { title: "아이디어 seed", description: "이미 있는 이야기 먼저 저장" },
        { title: "AI 기획", description: "질문으로 슬롯 완성" },
        { title: "산출물", description: "촬영가이드와 스크립트" }
    ];
    return buildPanel({
        eyebrow: "BUKAE Flow",
        title: "분석에서 산출물까지 한 흐름으로 이어집니다",
        className: "agent-panel--insight",
        bodyHTML: `
            <div class="agent-flow-preview">
                ${previewSteps.map((item, index) => `
                    <article class="agent-flow-card ${index <= Math.min(activeIndex, previewSteps.length - 1) ? "is-active" : ""}">
                        <span>${escapeHTML(String(index + 1).padStart(2, "0"))}</span>
                        <strong>${escapeHTML(item.title)}</strong>
                        <p>${escapeHTML(item.description)}</p>
                    </article>
                `).join("")}
            </div>
        `
    });
}

function buildHubSessionPanel() {
    const googleLoginHref = buildGoogleLoginHref();
    return buildPanel({
        eyebrow: "Start",
        title: "로그인 후 바로 프로젝트를 시작합니다",
        leadHTML: "구글 로그인에 성공하면 access token이 자동 저장되고, 이후 실제 API 요청에 바로 사용됩니다.",
        className: "agent-panel--session",
        bodyHTML: `
            <div class="agent-fieldset agent-fieldset--quiet">
                <div class="agent-actions">
                    <a class="agent-button agent-button--primary" href="${escapeAttribute(googleLoginHref)}">Google 로그인</a>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="project-start-fresh">프로젝트 만들기</button>
                </div>
            </div>
        `
    });
}

function buildHubStorageAssetPanel() {
    const storageAssets = state.storageAssets || null;
    const assets = Array.isArray(storageAssets?.assets) ? storageAssets.assets : [];
    const hasProject = Boolean(state.projectId);
    const configured = storageAssets?.configured !== false;
    const deletionResult = state.storageAssetDeletionResult || null;
    const totalBytes = assets.reduce((sum, asset) => sum + Number(asset.sizeBytes || 0), 0);

    return buildPanel({
        eyebrow: "Storage Cleanup",
        title: "버킷 전체 파일 정리",
        leadHTML: "현재 인증 세션으로 연결된 Supabase 버킷의 모든 파일을 조회하고, 필요한 항목만 선택해서 삭제합니다.",
        className: "agent-panel--storage-cleanup",
        metaHTML: `
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="storage-assets-refresh" ${hasProject ? "" : "disabled"}>버킷 전체 조회</button>
            <button class="agent-button agent-button--danger" type="button" data-agent-action="storage-assets-delete-selected" ${assets.length ? "" : "disabled"}>선택 삭제</button>
        `,
        bodyHTML: `
            ${!hasProject ? buildEmptyState("열린 project가 있어야 인증 세션 기준으로 버킷 파일을 조회할 수 있습니다.") : ""}
            ${hasProject && !storageAssets ? buildEmptyState("아직 버킷 목록을 불러오지 않았습니다. 버킷 전체 조회를 눌러 Supabase 상태를 확인하세요.") : ""}
            ${storageAssets && !configured ? `
                <div class="agent-empty-state">API 서버의 Supabase Storage 설정이 비어 있습니다. SUPABASE_URL, SUPABASE_KEY, SUPABASE_BUCKET_NAME을 설정하면 조회/삭제가 가능합니다.</div>
            ` : ""}
            ${storageAssets && configured ? `
                ${buildStatGrid([
                    { title: "bucket", value: storageAssets.bucket || "videos" },
                    { title: "scope", value: "bucket 전체" },
                    { title: "asset 수", value: String(assets.length) },
                    { title: "총 용량", value: formatBytes(totalBytes) }
                ])}
                ${assets.length ? `
                    <div class="agent-storage-asset-list">
                        ${assets.map((asset) => renderStorageAssetRow(asset)).join("")}
                    </div>
                ` : buildEmptyState("정리할 bucket 파일이 없습니다.")}
            ` : ""}
            ${deletionResult ? `
                <div class="agent-inline-meta">
                    <span class="agent-chip is-success">${escapeHTML(`${deletionResult.deletedCount || 0}개 삭제됨`)}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(`bucket ${deletionResult.bucket || storageAssets?.bucket || "videos"}`)}</span>
                </div>
            ` : ""}
        `,
        footerHTML: `
            <span class="agent-chip is-warning">삭제 범위: 현재 bucket에서 선택한 파일 전체</span>
        `
    });
}

function renderStorageAssetRow(asset) {
    const isImage = String(asset.assetType || "").includes("thumbnail") || String(asset.assetType || "").includes("scene_capture");
    return `
        <article class="agent-storage-asset-row">
            <label class="agent-storage-asset-row__check">
                <input type="checkbox" data-storage-asset-path="${escapeAttribute(asset.path || "")}">
                <span>선택</span>
            </label>
            <div class="agent-storage-asset-row__preview">
                ${isImage && asset.publicUrl
                    ? `<img src="${escapeAttribute(asset.publicUrl)}" alt="${escapeAttribute(asset.name || "storage asset")}">`
                    : `<span>${escapeHTML(storageAssetTypeLabel(asset.assetType))}</span>`
                }
            </div>
            <div class="agent-storage-asset-row__copy">
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(storageAssetTypeLabel(asset.assetType))}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(formatBytes(asset.sizeBytes))}</span>
                    ${asset.updatedAt ? `<span class="agent-chip is-neutral">${escapeHTML(asset.updatedAt)}</span>` : ""}
                </div>
                <strong>${escapeHTML(asset.name || "asset")}</strong>
                <p>${escapeHTML(asset.path || "")}</p>
                ${asset.publicUrl ? `<a href="${escapeAttribute(asset.publicUrl)}" target="_blank" rel="noreferrer">public URL 열기</a>` : ""}
            </div>
        </article>
    `;
}

function buildHubProjectPanel(currentStep) {
    const project = state.project;
    if (!state.projectId || !project) {
        return buildPanel({
            eyebrow: "Current Project",
            title: "아직 열린 project가 없습니다",
            className: "agent-panel--quiet",
            bodyHTML: `
                <div class="agent-empty-state">벤치마크 URL을 입력하면 project가 생성되고 분석 흐름이 시작됩니다.</div>
            `
        });
    }
    return buildPanel({
        eyebrow: "Current Project",
        title: project.title || `project ${shortId(state.projectId)}`,
        className: "agent-panel--command",
        metaHTML: `<span class="agent-chip is-success">${escapeHTML(humanizeStatus(project.status || "CREATED"))}</span>`,
        bodyHTML: `
            <div class="agent-preview-grid">
                <article class="agent-preview-card">
                    <strong>current step</strong>
                    <span>${escapeHTML(humanizeStep(currentStep))}</span>
                </article>
                <article class="agent-preview-card">
                    <strong>project id</strong>
                    <span>${escapeHTML(shortId(state.projectId))}</span>
                </article>
                <article class="agent-preview-card">
                    <strong>benchmark</strong>
                    <span>${escapeHTML(state.benchmark.analysis?.analysisStatus || state.benchmark.submission?.status || "대기")}</span>
                </article>
            </div>
        `,
        footerHTML: `
            <a class="agent-button agent-button--primary" href="${escapeAttribute(getProjectContinuationHref())}">이어서 진행</a>
            <button class="agent-button agent-button--ghost" type="button" data-agent-action="project-start-fresh">새 project</button>
        `
    });
}

function getProjectContinuationHref() {
    const step = String(state.project?.currentStep || "PROJECT_CREATED");
    if (["PROJECT_CREATED", "BENCHMARK_INPUT"].includes(step)) {
        return pageHref("/agent-test-url.html");
    }
    if (["BENCHMARK_ANALYSIS", "REFERENCE_SELECTION"].includes(step)) {
        return pageHref("/agent-test-analysis.html");
    }
    if (["CATEGORY_SELECTION", "INTAKE_FORM"].includes(step)) {
        return pageHref("/agent-test-intake.html");
    }
    if (["PLANNING", "BRIEF_REVIEW"].includes(step)) {
        return pageHref("/agent-test-chat.html");
    }
    return pageHref("/agent-test-guide.html");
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
            buildHubSessionPanel(),
            buildHubStorageAssetPanel()
        ].join("")
    });

    bindHubPage(initial);
}

window.agentTestModernRenderHubPage = renderHubPage;

function buildGoogleLoginHref() {
    const redirectUrl = new URL(window.location.href);
    redirectUrl.searchParams.delete("accessToken");
    const relativeRedirect =
        `${redirectUrl.pathname}${redirectUrl.search}${redirectUrl.hash}` || "/agent-test.html";
    return `/oauth2/authorization/google?redirect_uri=${encodeURIComponent(relativeRedirect)}`;
}

function buildUrlGuidePanel(projectFlowNote) {
    return buildPanel({
        eyebrow: "Reference Intake",
        title: "먼저 분석할 레퍼런스 영상을 연결합니다",
        leadHTML: "실제 숏폼 URL을 넣으면 BUKAE가 훅, 스토리 구조, 자막 밀도, 컷 리듬, CTA를 분해해 다음 기획 설정 단계로 넘깁니다.",
        className: "agent-panel--insight",
        bodyHTML: `
            <div class="agent-preview-grid">
                <article class="agent-preview-card">
                    <strong>입력 대상</strong>
                    <span>숏폼 / 릴스 / 쇼츠 / 틱톡 URL 또는 fixture:// 테스트 URL</span>
                </article>
                <article class="agent-preview-card">
                    <strong>분석 결과</strong>
                    <span>썸네일, 훅, 영상 구조, 편집 리듬, CTA 전략</span>
                </article>
                <article class="agent-preview-card">
                    <strong>다음 단계</strong>
                    <span>분석 결과를 읽은 뒤 카테고리와 제작 조건을 잠급니다.</span>
                </article>
            </div>
            <p class="agent-copy">${escapeHTML(projectFlowNote)}</p>
        `
    });
}

function renderUrlPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const sourceValue = state.draft.sourceUrl || project?.benchmarkUrl || "";

    root.innerHTML = buildShell("url", {
        hideHeaderCopy: true,
        processStep: project?.currentStep || "PROJECT_CREATED",
        actionsHTML: ``,
        leftHTML: buildPanel({
            eyebrow: "Benchmark URL",
            title: "레퍼런스 URL 제출",
            leadHTML: "URL 하나만 넣고 제출하면 project 생성과 benchmark 분석 요청이 이어집니다.",
            className: "agent-panel--workbench",
            bodyHTML: `
                <form id="agent-url-form" class="agent-workbench-grid">
                    ${buildFieldSet("Benchmark URL", [
                        buildFieldGroup({
                            id: "agent-source-url",
                            label: "벤치마크 URL",
                            value: sourceValue,
                            placeholder: "https://... 또는 fixture://...",
                            span: 2
                        })
                    ])}
                    <div class="agent-actions" style="grid-column: span 2;">
                        <button class="agent-button agent-button--primary agent-button--large" type="submit">AI 분석 시작</button>
                    </div>
                </form>
            `
        })
    });

    bindUrlForm(initial);
}

window.agentTestModernRenderUrlPage = renderUrlPage;

function buildAnalysisDigestPanel(benchmark, processing) {
    const digestItems = [
        { title: "훅", value: benchmark.hookSummary || "분석 대기" },
        { title: "스토리 구조", value: benchmark.persuasionStructureSummary || "분석 대기" },
        { title: "컷 리듬", value: benchmark.editPace || "분석 대기" },
        { title: "자막", value: benchmark.subtitleStyleSummary || "분석 대기" },
        { title: "CTA", value: benchmark.ctaStrategySummary || benchmark.narrationStyleSummary || "분석 대기" }
    ];
    const intakeHref = `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const digestActionHTML = processing
        ? `<button class="agent-button agent-button--primary" type="button" disabled>분석 완료 후 이동</button>`
        : `<a class="agent-button agent-button--primary" href="${escapeAttribute(intakeHref)}">기획 설정으로 이동</a>`;
    return buildPanel({
        eyebrow: "Analysis Digest",
        title: processing ? "AI가 레퍼런스 영상을 분석하는 중입니다" : "먼저 이 5가지만 읽으면 됩니다",
        leadHTML: processing
            ? "분석이 끝나면 훅, 구조, 리듬, 자막, CTA를 요약해 다음 기획 설정으로 넘깁니다."
            : "긴 딥다이브를 읽기 전에, 우리 영상에 영향을 줄 핵심 구조만 빠르게 확인하세요.",
        metaHTML: digestActionHTML,
        className: "agent-panel--digest",
        bodyHTML: `
            <div class="agent-digest-grid">
                ${digestItems.map((item, index) => `
                    <article class="agent-digest-card">
                        <span>${escapeHTML(String(index + 1).padStart(2, "0"))}</span>
                        <strong>${escapeHTML(item.title)}</strong>
                        <p>${escapeHTML(item.value)}</p>
                    </article>
                `).join("")}
            </div>
        `
    });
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
    const processing = !state.benchmark.analysis && (state.project?.status === "BENCHMARK_ANALYZING" || currentStep === "BENCHMARK_ANALYSIS");
    const analysisFailure = resolvePageFailure("analysis");
    const normalizedTabs = getNormalizedAnalysisTabs(benchmark);

    root.innerHTML = buildShell("analysis", {
        hideHeaderCopy: true,
        processStep: currentStep,
        actionsHTML: ``,
        leftHTML: [
            analysisFailure ? buildFailurePanel(analysisFailure, { title: "분석 처리 중 오류가 발생했습니다." }) : "",
            processing
                ? buildPageSkeleton("analysis")
                    : normalizedTabs
                    ? buildBenchmarkAnalysisTabsPanel(benchmark, submission)
                    : buildAnalysisNormalizationPendingPanel(benchmark)
        ].join(""),
        rightHTML: "",
        footerHTML: `
            <div class="agent-footnote">
                <strong>분석 체크포인트</strong>
                <span>분석 화면은 읽기 전용입니다. 훅, 구조, 리듬, CTA 근거를 확인한 뒤 다음 화면에서 카테고리와 제작 조건을 잠급니다.</span>
            </div>
        `
    });

    bindAnalysisForms(initial);
}

window.agentTestModernRenderAnalysisPage = renderAnalysisPage;

function buildAnalysisNormalizationPendingPanel(benchmark = {}) {
    return buildPanel({
        eyebrow: "Analysis Categories",
        title: "분석 결과를 정규화하는 중입니다",
        leadHTML: "레거시 요약 화면을 섞어 보여주지 않고, 썸네일·훅·영상 구조 3개 탭으로 정리된 결과가 준비되면 표시합니다.",
        className: "agent-panel--analysis-tabs",
        bodyHTML: `
            <div class="agent-empty-state">
                <strong>정규화된 분석 탭을 기다리는 중</strong>
                <span>${escapeHTML(benchmark?.hookSummary ? "기초 분석은 도착했고 화면 표시용 카테고리 구조를 확인하고 있습니다." : "AI 분석이 완료되면 이 영역에 Analysis Categories 카드가 표시됩니다.")}</span>
            </div>
        `
    });
}

function renderIntakePage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("intake를 입력하려면 먼저 project와 category 선택이 필요합니다.");
        return;
    }

    const projectCategory = state.project?.category || "";
    const selectedCategory = projectCategory || state.draft.category || DEFAULT_CATEGORY;
    const benchmark = state.benchmark.analysis || {};
    const currentStep = state.project?.currentStep || "INTAKE_FORM";
    const intakeFailure = resolvePageFailure("intake");

    root.innerHTML = buildShell("intake", {
        hideHeaderCopy: true,
        processStep: currentStep,
        actionsHTML: ``,
        leftHTML: [
            intakeFailure
                ? buildFailurePanel(intakeFailure, {
                    title: "기획 설정 처리 중 오류가 발생했습니다.",
                    actionName: intakeFailure.retryable ? "intake-submit" : "",
                    actionLabel: "기획 설정 다시 제출"
                })
                : "",
            renderIntakeWorkspacePanel(selectedCategory, benchmark)
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>입력 체크포인트</strong>
                <span>분석 단계에서는 결과만 확인했고, 여기서 카테고리와 고정 입력을 잠근 뒤 초기 아이디어를 함께 정리해 기획 단계로 넘깁니다.</span>
            </div>
        `
    });

    bindIntakePage(initial);
}

window.agentTestModernRenderIntakePage = renderIntakePage;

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
    const showWorkspace = Boolean(
        state.draft.planningWorkspaceReady
        && state.draft.committedPlanningSessionId
        && String(state.draft.committedPlanningSessionId) === String(planning.planningSessionId || "")
    );
    const processing = !state.planning && (state.project?.status === "PLANNING_IN_PROGRESS" || state.project?.currentStep === "PLANNING");
    const planningFailure = resolvePageFailure("planning");

    root.innerHTML = buildShell("chat", {
        hideHeaderCopy: true,
        processStep: state.project?.currentStep || "PLANNING",
        actionsHTML: ``,
        leftHTML: planningFailure
            ? buildFailurePanel(planningFailure, { title: "기획 생성 중 오류가 발생했습니다.", actionName: "planning-refresh-options", actionLabel: "기획안 다시 받기" })
            : processing
                ? buildPageSkeleton("chat")
                : buildPlanningConversationPanel({
                    planning,
                    angles,
                    selectedIndex,
                    selectedAngle,
                    messages,
                    brief,
                    briefs,
                    showWorkspace,
                })
    });

    bindChatForms(initial);
}

window.agentTestModernRenderChatPage = renderChatPage;

function buildGenerationStatePanel(guide, processing, selectedArtifactType) {
    const status = guide.generationStatus || (processing ? "GENERATION_IN_PROGRESS" : "READY");
    const isCompleted = status === "COMPLETED";
    const artifacts = Array.isArray(guide.artifacts) ? guide.artifacts : [];
    const selectedArtifact = findArtifactByType(artifacts, selectedArtifactType);
    const title = processing
        ? "산출물을 생성하는 중입니다"
        : isCompleted
            ? "생성된 산출물을 검수할 수 있습니다"
            : "승인된 브리프로 산출물을 생성합니다";
    const lead = processing
        ? "생성이 끝나면 촬영가이드, 스크립트, 자막 계획, shot list를 검수할 수 있습니다."
        : isCompleted
            ? "품질 검수 결과와 artifact preview를 확인한 뒤 필요한 산출물을 열어보세요."
            : "생성 실행 버튼을 누르면 현재 승인된 브리프를 기준으로 제작 산출물을 만듭니다.";
    return buildPanel({
        eyebrow: "생성 상태",
        title,
        leadHTML: lead,
        className: `agent-panel--execution ${isCompleted ? "is-complete" : processing ? "is-processing" : ""}`,
        metaHTML: `<span class="agent-chip ${isCompleted ? "is-success" : processing ? "is-warning" : "is-neutral"}">${escapeHTML(humanizeStatus(status))}</span>`,
        bodyHTML: `
            <div class="agent-preview-grid">
                <article class="agent-preview-card">
                    <strong>브리프</strong>
                    <span>${escapeHTML(state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "승인 브리프 필요")}</span>
                </article>
                <article class="agent-preview-card">
                    <strong>변형</strong>
                    <span>${escapeHTML(String(state.draft.variantCount || guide.variantCount || "1"))}</span>
                </article>
                <article class="agent-preview-card">
                    <strong>미리보기</strong>
                    <span>${escapeHTML(formatArtifactTypeLabel(selectedArtifactType || "GUIDE_JSON"))}</span>
                </article>
            </div>
        `,
        footerHTML: buildGenerationPrimaryActions({
            guide,
            processing,
            selectedArtifactType,
            selectedArtifact
        })
    });
}

function buildGenerationPrimaryActions({ guide, processing, selectedArtifactType, selectedArtifact }) {
    const status = guide.generationStatus || (processing ? "GENERATION_IN_PROGRESS" : "READY");
    const isCompleted = status === "COMPLETED";
    if (processing) {
        return `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-refresh">생성 상태 확인</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">기획으로 돌아가기</a>
        `;
    }
    if (isCompleted) {
        return `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="${escapeAttribute(selectedArtifactType || "GUIDE_JSON")}" ${selectedArtifact ? "" : "disabled"}>선택 산출물 미리보기</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-create">다시 생성</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">기획 수정</a>
        `;
    }
    return `
        <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-create">생성 실행</button>
        <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
    `;
}

function findArtifactByType(artifacts, artifactType) {
    return (artifacts || []).find((artifact) => String(artifact?.artifactType || "") === String(artifactType || "")) || null;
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
    const processing = !state.generation?.generationRequestId && (state.project?.status === "GENERATION_IN_PROGRESS" || currentStep === "GENERATION");
    const generationFailure = resolvePageFailure("generation");

    root.innerHTML = buildShell("guide", {
        title: AGENT_TEST_PAGE_META.guide.title,
        processStep: currentStep,
        processFooter: "생성 완료 후에는 필요한 산출물만 골라 내용을 검토하면 됩니다.",
        subtitleHTML: `
            <span>${escapeHTML(AGENT_TEST_PAGE_META.guide.subtitle)}</span>
            <span class="agent-inline-meta">
                <span class="agent-chip ${guide.generationStatus === "COMPLETED" ? "is-success" : "is-neutral"}">${escapeHTML(guide.generationStatus || "READY")}</span>
                <span class="agent-chip" data-agent-role="artifact-chip">${escapeHTML(formatArtifactTypeLabel(selectedArtifactType))}</span>
            </span>
        `,
        actionsHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-create">${guide.generationStatus === "COMPLETED" ? "다시 생성" : "생성 실행"}</button>
            <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
            <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">기획으로 돌아가기</a>
        `,
        summaryItems: [
            { title: "생성 상태", value: humanizeStatus(guide.generationStatus || "READY") },
            { title: "브리프 버전", value: state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "없음" },
            { title: "변형 개수", value: String(state.draft.variantCount || "1") },
            { title: "산출물 종류", value: formatArtifactTypeLabel(selectedArtifactType) }
        ],
        leftHTML: [
            generationFailure ? buildFailurePanel(generationFailure, { title: "생성 단계에서 오류가 발생했습니다.", actionName: "generation-refresh", actionLabel: "상태 다시 확인" }) : "",
            buildGenerationStatePanel(guide, processing, selectedArtifactType),
            processing ? buildPageSkeleton("guide") : "",
            buildGenerationControlPanel(guide, selectedArtifactType),
            buildGuideSummaryPanel(guide, guidePreview),
            buildGenerationReviewCommandPanel(guide, guidePreview, artifacts, selectedArtifactType),
            buildArtifactManifestPanel(artifacts),
            buildGuidePreviewDrawer()
        ].join(""),
        rightHTML: [
            buildPanel({
                eyebrow: "생성 스냅샷",
                title: "현재 상태",
                leadHTML: "생성 요청과 현재 진행 상태만 짧게 확인합니다.",
                bodyHTML: buildStatGrid([
                    { title: "생성 상태", value: humanizeStatus(guide.generationStatus || "READY") },
                    { title: "생성 요청 ID", value: guide.generationRequestId || "없음" },
                    { title: "브리프 버전", value: guide.briefVersionId || state.draft.generationBriefVersionId || "없음" },
                    { title: "변형 개수", value: String(guide.variantCount || state.draft.variantCount || "1") },
                    { title: "산출물 종류", value: formatArtifactTypeLabel(selectedArtifactType) },
                    { title: "현재 단계", value: humanizeStep(currentStep) }
                ]),
                footerHTML: `<span class="agent-chip ${guide.generationStatus === "COMPLETED" ? "is-success" : "is-warning"}">${escapeHTML(guide.generationStatus === "COMPLETED" ? "생성 완료" : "생성 대기")}</span>`
            }),
            buildGenerationRevisionFocusPanel(guide, guidePreview),
            buildQualitySurfacePanel()
        ].join(""),
        footerHTML: `
            <div class="agent-footnote">
                <strong>산출물 미리보기</strong>
                <span>미리보기 버튼을 누르면 JSON·텍스트 산출물이 서랍 패널로 열리고, 경고창 대신 읽기 좋은 패널로 확인할 수 있습니다.</span>
            </div>
        `
    });

    bindGenerationForms(initial);
    bindGuidePreviewDrawer();
}

window.agentTestModernRenderGuidePage = renderGuidePage;

function buildGenerationControlPanel(guide, selectedArtifactType) {
    const isCompleted = guide.generationStatus === "COMPLETED";
    const formHTML = `
        <form id="agent-generation-form" class="agent-workbench-grid">
            ${buildFieldSet("기본 설정", [
                buildFieldGroup({
                    id: "agent-generation-brief-id",
                    label: "브리프 버전 ID",
                    value: state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "",
                    placeholder: "승인된 briefVersionId",
                    span: 2
                }),
                buildFieldGroup({
                    id: "agent-generation-mode",
                    label: "생성 모드",
                    value: state.draft.generationMode || "single",
                    placeholder: "single"
                }),
                buildFieldGroup({
                    id: "agent-generation-variant-count",
                    label: "변형 개수",
                    value: state.draft.variantCount || "1",
                    placeholder: "1",
                    type: "number"
                }),
                buildFieldGroup({
                    id: "agent-generation-artifact-type",
                    label: "산출물 선택",
                    value: selectedArtifactType,
                    type: "select",
                    options: ARTIFACT_TYPES.map((type) => ({ value: type, label: type }))
                })
            ])}
            <div class="agent-actions" style="grid-column: span 2;">
                <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-create">${isCompleted ? "다른 변형 생성" : "생성 실행"}</button>
                <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
            </div>
        </form>
    `;

    if (isCompleted) {
        return buildDisclosurePanel({
            eyebrow: "고급 생성 설정",
            title: "생성 설정 다시 보기",
            leadHTML: "이미 생성이 완료된 상태라 기본 화면에서는 검수와 산출물 확인을 우선합니다.",
            className: "agent-panel--advanced",
            bodyHTML: formHTML
        });
    }

    return buildPanel({
        eyebrow: "생성 제어",
        title: "생성 요청",
        leadHTML: "필수 생성 설정만 노출해서 한 번에 실행할 수 있게 정리했습니다.",
        metaHTML: `<span class="agent-chip ${isCompleted ? "is-success" : "is-neutral"}">${escapeHTML(guide.generationStatus || "READY")}</span>`,
        bodyHTML: formHTML
    });
}

function buildShell(page, options) {
    const meta = AGENT_TEST_PAGE_META[page] || AGENT_TEST_PAGE_META.hub;
    const resolvedLoadingMessage = state.loading?.active
        ? state.loading.message
        : state.runtimeStatus?.pollingActive
            ? state.runtimeStatus.processingLabel
            : "";
    const errorBannerHTML = state.error ? buildErrorBanner(state.error) : "";
    const loadingBannerHTML = resolvedLoadingMessage ? buildLoadingBanner(resolvedLoadingMessage, { polling: !state.loading?.active }) : "";
    const backgroundFailureHTML = state.backgroundFailure ? buildFailurePanel(state.backgroundFailure, { compact: true }) : "";
    const hasHeaderCopy = !options.hideHeaderCopy && Boolean(options.title || meta.title || options.subtitleHTML || meta.subtitle);
    const rightHTML = options.rightHTML || "";
    const hasRightColumn = rightHTML.trim().length > 0;
    return `
        <div class="agent-app" data-agent-shell="${escapeAttribute(page)}">
            ${buildTopbar(page)}
            ${loadingBannerHTML}
            ${backgroundFailureHTML}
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

function buildLoadingBanner(message, { polling = false } = {}) {
    return `
        <section class="agent-loading-banner reveal ${polling ? "is-polling" : ""}" style="--stagger:1;">
            <div class="agent-loading-spinner" aria-hidden="true"></div>
            <div class="agent-loading-copy">
                <strong>${escapeHTML(polling ? "백그라운드에서 상태를 확인하는 중입니다" : "작업을 진행하는 중입니다")}</strong>
                <span>${escapeHTML(String(message || "최신 상태를 불러오는 중입니다."))}</span>
            </div>
        </section>
    `;
}

function buildTopbar(page) {
    const project = state.project;
    const statusLabel = project ? humanizeStatus(project.status) : "새 세션";
    const stepLabel = project ? humanizeStep(project.currentStep || "PROJECT_CREATED") : "프로젝트 없음";
    const tokenLabel = normalizeJwtToken(state.draft.jwtToken) ? "API 연결됨" : "API 미연결";
    const projectLabel = state.projectId ? shortId(state.projectId) : "새 세션";
    const showStatusRow = page !== "hub";

    return `
        <header class="agent-topbar reveal" style="--stagger:0;">
            <div class="agent-brand">
                <div class="agent-brand__copy">
                    <strong>BUKAE Studio</strong>
                    <span>${escapeHTML(AGENT_TEST_PAGE_META[page]?.eyebrow || "Shortform planning workspace")}</span>
                </div>
            </div>
            <div class="agent-topbar__meta">
                ${showStatusRow ? `
                    <div class="agent-status-row">
                        <span class="agent-chip agent-chip--status ${project ? "is-success" : "is-neutral"}" data-agent-role="project-chip"><span>Project</span>${escapeHTML(projectLabel)}</span>
                        <span class="agent-chip agent-chip--status ${project ? "is-success" : "is-neutral"}"><span>Status</span>${escapeHTML(statusLabel)}</span>
                        <span class="agent-chip agent-chip--status"><span>Step</span>${escapeHTML(stepLabel)}</span>
                        <span class="agent-chip agent-chip--status agent-chip--dev ${normalizeJwtToken(state.draft.jwtToken) ? "is-success" : "is-warning"}" data-agent-role="jwt-chip"><span>API</span>${escapeHTML(tokenLabel)}</span>
                    </div>
                ` : ""}
                <div class="agent-action-row">
                    <button class="agent-chip agent-chip--toggle" type="button" data-agent-action="process-open">흐름 보기</button>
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

function buildDisclosurePanel({ eyebrow = "", title = "", leadHTML = "", metaHTML = "", bodyHTML = "", footerHTML = "", className = "", open = false }) {
    return `
        <section class="agent-panel reveal agent-panel--toggle ${className}" style="--stagger:${agentTestRenderSequence++};">
            <details class="agent-disclosure" ${open ? "open" : ""}>
                <summary class="agent-disclosure__summary">
                    <div>
                        ${eyebrow ? `<div class="agent-eyebrow">${escapeHTML(eyebrow)}</div>` : ""}
                        <strong>${escapeHTML(title)}</strong>
                        ${leadHTML ? `<p>${leadHTML}</p>` : ""}
                    </div>
                    <div class="agent-inline-meta">
                        ${metaHTML || ""}
                        <span class="agent-disclosure__chevron" aria-hidden="true"></span>
                    </div>
                </summary>
                <div class="agent-disclosure__body">
                    ${bodyHTML}
                    ${footerHTML ? `<div class="agent-inline-meta">${footerHTML}</div>` : ""}
                </div>
            </details>
        </section>
    `;
}

function buildProcessModal(page, currentStep, footerText = "") {
    const meta = AGENT_TEST_PAGE_META[page] || AGENT_TEST_PAGE_META.hub;
    return `
        <div class="agent-process-modal" data-agent-role="process-modal" aria-hidden="true">
            <button class="agent-process-modal__backdrop" type="button" data-agent-action="process-close" aria-label="프로세스 창 닫기"></button>
            <section class="agent-process-modal__dialog" role="dialog" aria-modal="true" aria-label="흐름" tabindex="-1">
                <div class="agent-process-modal__head">
                    <div>
                        <div class="agent-eyebrow">흐름</div>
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

function normalizeDraftListValue(value) {
    if (Array.isArray(value)) {
        return value.map((item) => String(item || "").trim()).filter(Boolean);
    }
    return String(value || "")
        .split(",")
        .map((item) => item.trim())
        .filter(Boolean);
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
    } else if (type === "choice_chips") {
        controlHTML = `
            <div class="agent-chip-grid" id="${escapeAttribute(id)}" data-input-kind="choice-chips" aria-label="${escapeAttribute(label)}">
                ${options.map((option) => {
                    const active = String(option.value) === String(value);
                    return `
                        <button
                            type="button"
                            class="agent-chip agent-chip--toggle ${active ? "is-active" : ""}"
                            data-chip-value="${escapeAttribute(option.value)}"
                            aria-pressed="${active ? "true" : "false"}"
                            ${disabledAttr}
                        >
                            ${escapeHTML(option.label)}
                        </button>
                    `;
                }).join("")}
            </div>
        `;
    } else if (type === "chip_group") {
        const selectedValues = normalizeDraftListValue(value);
        controlHTML = `
            <div class="agent-chip-grid" id="${escapeAttribute(id)}" data-input-kind="chip-group" data-multiple="true" aria-label="${escapeAttribute(label)}">
                ${options.map((option) => `
                    <button
                        type="button"
                        class="agent-chip agent-chip--toggle ${selectedValues.includes(String(option.value)) ? "is-active" : ""}"
                        data-chip-value="${escapeAttribute(option.value)}"
                        aria-pressed="${selectedValues.includes(String(option.value)) ? "true" : "false"}"
                        ${disabledAttr}
                    >
                        ${escapeHTML(option.label)}
                    </button>
                `).join("")}
            </div>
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
                    <div class="agent-eyebrow">최근 오류</div>
                    <h2>최근 요청에서 오류가 발생했습니다.</h2>
                </div>
                <span class="agent-chip is-danger">오류</span>
            </div>
            <p class="agent-panel__lead">${escapeHTML(String(error || "알 수 없는 오류"))}</p>
        </section>
    `;
}

function buildFailurePanel(failure, options = {}) {
    const title = options.title || "백그라운드 처리 중 오류가 발생했습니다.";
    const actionName = options.actionName || "";
    const actionLabel = options.actionLabel || "다시 시도";
    const retryable = typeof failure?.retryable === "boolean" ? failure.retryable : null;
    const metaBits = [
        failure?.stage ? `단계: ${humanizeFailureStage(failure.stage)}` : "",
        failure?.category ? `분류: ${failure.category}` : "",
        retryable === null ? "" : retryable ? "재시도 가능" : "재시도보다 설정 확인 필요",
        failure?.occurredAt ? formatDateTime(failure.occurredAt) : ""
    ].filter(Boolean);

    return `
        <section class="agent-panel reveal ${options.compact ? "agent-panel--failure-compact" : ""}" style="--stagger:${options.compact ? 1 : agentTestRenderSequence++};">
            <div class="agent-panel__head">
                <div>
                    <div class="agent-eyebrow">실패</div>
                    <h2>${escapeHTML(title)}</h2>
                </div>
                <span class="agent-chip is-danger">실패</span>
            </div>
            <p class="agent-panel__lead">${escapeHTML(failure?.summary || "알 수 없는 오류가 발생했습니다.")}</p>
            ${failure?.suggestedAction ? `<div class="agent-copy">${escapeHTML(failure.suggestedAction)}</div>` : ""}
            ${metaBits.length ? `<div class="agent-inline-meta">${metaBits.map((item) => `<span class="agent-chip is-neutral">${escapeHTML(item)}</span>`).join("")}</div>` : ""}
            ${(failure?.message || failure?.code) ? `
                <details class="agent-failure-details">
                    <summary>운영 상세 보기</summary>
                    <div class="agent-copy">${escapeHTML([failure.code, failure.message].filter(Boolean).join(" · "))}</div>
                </details>
            ` : ""}
            ${actionName ? `
                <div class="agent-actions">
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="${escapeAttribute(actionName)}">${escapeHTML(actionLabel)}</button>
                </div>
            ` : ""}
        </section>
    `;
}

function buildPageSkeleton(page) {
    const labels = {
        analysis: "벤치마크 분석 결과를 준비하고 있습니다.",
        chat: "기획 결과와 브리프를 준비하고 있습니다.",
        guide: "생성 결과와 산출물을 준비하고 있습니다."
    };
    return buildPanel({
        eyebrow: "처리 중",
        title: labels[page] || "데이터를 준비하는 중입니다.",
        leadHTML: "조금만 기다리면 현재 단계의 최신 결과가 자동으로 반영됩니다.",
        bodyHTML: `
            <div class="agent-skeleton-grid">
                <div class="agent-skeleton-card"></div>
                <div class="agent-skeleton-card"></div>
                <div class="agent-skeleton-card"></div>
            </div>
        `
    });
}

function resolvePageFailure(page) {
    const failure = state.backgroundFailure;
    if (!failure) {
        return null;
    }
    if (page === "analysis" && (
        failure.source === "benchmark"
        || failure.stage === "BENCHMARK_ANALYSIS"
        || failure.stage === "REFERENCE_SELECTION"
        || failure.stage === "CATEGORY_SELECTION"
    )) {
        return failure;
    }
    if (page === "intake" && (
        failure.source === "intake"
        || failure.stage === "INTAKE_FORM"
    )) {
        return failure;
    }
    if (page === "chat" && (failure.source === "planning" || failure.stage === "planning" || failure.stage === "PLANNING")) {
        return failure;
    }
    if (page === "guide" && (failure.source === "generation" || failure.stage === "generation" || failure.stage === "GENERATION")) {
        return failure;
    }
    return null;
}

function syncPendingButtons(root) {
    const activeAction = state.loading?.active ? state.loading.action : "";
    if (!root) {
        return;
    }
    root.querySelectorAll("[data-agent-action]").forEach((element) => {
        const actionName = element.getAttribute("data-agent-action") || "";
        const isPending = Boolean(activeAction && actionName === activeAction);
        if (element.tagName === "BUTTON") {
            element.disabled = isPending || element.disabled;
            if (isPending) {
                element.textContent = pendingButtonText(actionName, element.textContent.trim());
            }
        }
        element.classList.toggle("is-pending", isPending);
        if (isPending) {
            element.setAttribute("aria-busy", "true");
        } else {
            element.removeAttribute("aria-busy");
        }
    });
}

function pendingButtonText(actionName, fallback) {
    const map = {
        "analysis-submit-reference": "참고 요소 저장 중",
        "analysis-submit-category": "카테고리 확정 중",
        "intake-submit": "기획 설정 제출 중",
        "analysis-refresh": "분석 새로고침 중",
        "planning-submit-message": "메시지 전송 중",
        "planning-refresh-options": "기획안 다시 받는 중",
        "planning-enter-workspace": "기획안 반영 중",
        "brief-approve": "브리프 승인 중",
        "brief-revise": "수정 요청 전송 중",
        "generation-create": "생성 시작 중",
        "generation-refresh": "생성 상태 확인 중",
        "generation-fetch-artifact": "산출물 불러오는 중"
    };
    return map[actionName] || fallback || "처리 중";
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
            title: "장면 블록",
            value: String(Array.isArray(scenes) ? scenes.length : 0)
        },
        {
            title: "스크립트 블록",
            value: String(Array.isArray(scripts) ? scripts.length : 0)
        },
        {
            title: "체크리스트",
            value: String(Array.isArray(checklist) ? checklist.length : 0)
        }
    ];

    return buildPanel({
        eyebrow: "가이드 미리보기",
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

function buildGenerationRevisionFocusPanel(guide, guidePreview) {
    const revisionFocus = resolveGenerationRevisionFocus(guide, guidePreview);
    const summary = typeof revisionFocus.summary === "string" ? revisionFocus.summary.trim() : "";
    const reopenedSlots = Array.isArray(revisionFocus.reopened_slots) ? revisionFocus.reopened_slots : [];
    const sceneTargets = Array.isArray(revisionFocus.scene_rewrite_targets) ? revisionFocus.scene_rewrite_targets : [];
    const scriptTargets = Array.isArray(revisionFocus.script_rewrite_targets) ? revisionFocus.script_rewrite_targets : [];
    const requestedValues = revisionFocus.requested_values && typeof revisionFocus.requested_values === "object"
        ? revisionFocus.requested_values
        : {};
    const hasRevisionFocus = Boolean(summary || reopenedSlots.length || sceneTargets.length || scriptTargets.length || Object.keys(requestedValues).length);

    return buildPanel({
        eyebrow: "수정 포커스",
        title: "재생성 포인트",
        leadHTML: hasRevisionFocus
            ? "generation이 어떤 슬롯과 장면을 다시 쓰려는지 보고, 바로 브리프 수정 요청으로 이어갈 수 있습니다."
            : "아직 generation 기반 수정 포커스가 없습니다. 브리프를 더 수정하면 여기에 다시 열릴 슬롯이 표시됩니다.",
        bodyHTML: hasRevisionFocus
            ? `
                ${summary ? `<p class="agent-copy">${escapeHTML(summary)}</p>` : ""}
                ${buildGenerationRevisionRequestedValues(requestedValues)}
                ${buildGenerationRevisionSlotButtons(reopenedSlots, requestedValues)}
                ${buildGenerationRewriteTargets("scene", "장면 재작성 타깃", sceneTargets)}
                ${buildGenerationRewriteTargets("script", "스크립트 재작성 타깃", scriptTargets)}
                <div class="agent-field" style="margin-top: 16px;">
                    <label class="agent-label" for="agent-brief-revision-note">브리프 수정 메모</label>
                    <textarea class="agent-textarea" id="agent-brief-revision-note" rows="4" placeholder="CTA를 더 직접적으로 바꿔줘">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
                </div>
            `
            : buildEmptyState("수정 포커스가 생기면 여기서 바로 수정 메모를 준비할 수 있습니다."),
        footerHTML: hasRevisionFocus
            ? `
                <div class="agent-actions">
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise">이 메모로 브리프 수정 요청</button>
                    <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">기획 화면에서 이어서 조정</a>
                </div>
            `
            : `<span class="agent-chip is-neutral">수정 요청이 없으면 기본 생성 결과만 표시됩니다.</span>`
    });
}

function resolveGenerationRevisionFocus(guide, guidePreview) {
    const productionSurface = guide.productionSurface || guide.guidePreview?.productionSurface || {};
    const productionSurfaceLegacy = guidePreview.production_surface || guidePreview.productionSurface || {};
    const focusFromSurface = productionSurface.revision_focus || productionSurfaceLegacy.revision_focus || {};
    const strategyContext = guidePreview.generation_strategy_context || guidePreview.generationStrategyContext || {};
    const revisionHints = strategyContext.revision_hints || {};
    const requestedValues = focusFromSurface.requested_values && typeof focusFromSurface.requested_values === "object"
        ? focusFromSurface.requested_values
        : revisionHints.requested_values && typeof revisionHints.requested_values === "object"
            ? revisionHints.requested_values
            : {};
    return {
        summary: focusFromSurface.summary || revisionHints.revision_summary || "",
        reopened_slots: Array.isArray(focusFromSurface.reopened_slots) ? focusFromSurface.reopened_slots : Array.isArray(revisionHints.reopened_slots) ? revisionHints.reopened_slots : [],
        scene_rewrite_targets: Array.isArray(focusFromSurface.scene_rewrite_targets) ? focusFromSurface.scene_rewrite_targets : Array.isArray(revisionHints.scene_rewrite_targets) ? revisionHints.scene_rewrite_targets : [],
        script_rewrite_targets: Array.isArray(focusFromSurface.script_rewrite_targets) ? focusFromSurface.script_rewrite_targets : Array.isArray(revisionHints.script_rewrite_targets) ? revisionHints.script_rewrite_targets : [],
        requested_values: requestedValues
    };
}

function buildGenerationRevisionRequestedValues(requestedValues) {
    const entries = Object.entries(requestedValues);
    if (!entries.length) {
        return "";
    }
    return `
        <div class="agent-preview-grid" style="margin-top: 12px;">
            ${entries.slice(0, 5).map(([slot, value]) => `
                <article class="agent-preview-card">
                    <strong>${escapeHTML(humanizeCanonicalSlot(slot))}</strong>
                    <span>${escapeHTML(compactValue(value) || "요청값 없음")}</span>
                </article>
            `).join("")}
        </div>
    `;
}

function buildGenerationRevisionSlotButtons(reopenedSlots, requestedValues) {
    if (!reopenedSlots.length) {
        return "";
    }
    return `
        <div class="agent-fieldset" style="margin-top: 16px;">
            <div class="agent-fieldset__title">다시 열린 슬롯</div>
            <div class="agent-actions">
                ${reopenedSlots.map((slot) => `
                    <button
                        class="agent-button agent-button--secondary"
                        type="button"
                        data-agent-action="generation-prepare-brief-revision"
                        data-slot="${escapeAttribute(slot)}"
                        data-requested-value="${escapeAttribute(compactValue(requestedValues[slot]) || "")}">
                        ${escapeHTML(humanizeCanonicalSlot(slot))}
                    </button>
                `).join("")}
            </div>
        </div>
    `;
}

function buildGenerationRewriteTargets(targetType, title, targets) {
    if (!Array.isArray(targets) || !targets.length) {
        return "";
    }
    return `
        <section class="agent-workbench-card" style="margin-top: 16px;">
            <h3>${escapeHTML(title)}</h3>
            <div class="agent-preview-grid">
                ${targets.slice(0, 4).map((target) => {
                    const slot = String(target?.slot || "").trim();
                    const label = generationRewriteTargetLabel(target, targetType);
                    const requestedValue = compactValue(target?.requested_value || target?.requestedValue || "");
                    return `
                        <article class="agent-preview-card">
                            <strong>${escapeHTML(label)}</strong>
                            <span>${escapeHTML(slot ? humanizeCanonicalSlot(slot) : compactValue(target?.reason) || "수정 포인트")}</span>
                            ${requestedValue ? `<pre class="agent-preview-code">${escapeHTML(requestedValue)}</pre>` : ""}
                            <div class="agent-inline-meta">
                                <button
                                    class="agent-button agent-button--ghost"
                                    type="button"
                                    data-agent-action="generation-prepare-brief-revision"
                                    data-slot="${escapeAttribute(slot)}"
                                    data-target-type="${escapeAttribute(targetType)}"
                                    data-target-label="${escapeAttribute(label)}"
                                    data-requested-value="${escapeAttribute(requestedValue)}">
                                    메모에 추가
                                </button>
                            </div>
                        </article>
                    `;
                }).join("")}
            </div>
        </section>
    `;
}

function generationRewriteTargetLabel(target, targetType) {
    return String(
        target?.label
        || target?.scene_label
        || target?.script_label
        || target?.scene_id
        || target?.script_id
        || target?.blueprint_field
        || (targetType === "scene" ? "장면 수정 포인트" : "스크립트 수정 포인트")
    ).trim();
}

function buildGuidePreviewSections(guidePreview) {
    const sceneSource = guidePreview.scenes || guidePreview.scene_cards || [];
    const scriptSource = guidePreview.scripts || guidePreview.script_blocks || [];
    const checklistSource = guidePreview.checklist || guidePreview.checklist_items || [];

    return `
        <div class="agent-workbench-grid" style="margin-top: 16px;">
            ${buildPreviewGroup("장면", normalizeCardItems(sceneSource))}
            ${buildPreviewGroup("스크립트", normalizeCardItems(scriptSource))}
            ${buildPreviewGroup("체크리스트", normalizeCardItems(checklistSource))}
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

function buildPlanningConversationPanel({ planning, angles, selectedIndex, selectedAngle, messages, brief, briefs, showWorkspace }) {
    const assistantSummary = planning.latestSummary || selectedAngle?.summary || "기획 방향을 고르는 단계입니다. 아래 제안들을 비교한 뒤 메시지로 바로 수정 요청을 보낼 수 있습니다.";
    const briefCount = Array.isArray(briefs) ? briefs.length : 0;
    const transcriptMessages = getVisiblePlanningMessages(messages);
    const canEnterWorkspace = Boolean(selectedAngle);

    if (!showWorkspace) {
        return buildPlanningEntryPanel({
            planning,
            angles,
            selectedIndex,
            selectedAngle,
            briefCount,
            canEnterWorkspace,
        });
    }

    return `
        <section class="agent-panel reveal agent-panel--planning" style="--stagger:${agentTestRenderSequence++};">
            <div class="agent-panel__head">
                <div>
                    <div class="agent-eyebrow">기획</div>
                    <h2>기획 대화</h2>
                </div>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(humanizeStatus(planning.planningStatus || "PENDING"))}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(selectedAngle?.title || "기획 조정 중")}</span>
                </div>
            </div>
            ${buildPlanningStageStepper({ showWorkspace, hasBrief: Boolean(brief), isApproved: state.project?.currentStep === "BRIEF_REVIEW" || state.project?.status === "BRIEF_APPROVED" })}
            ${buildPlanningWorkspacePanel({
                planning,
                selectedAngle,
                transcriptMessages,
                brief,
                briefCount,
                assistantSummary,
            })}
        </section>
    `;
}

function buildPlanningStageStepper({ showWorkspace = false, hasBrief = false, isApproved = false } = {}) {
    const items = [
        { title: "기획안 선택", active: !showWorkspace, done: showWorkspace || hasBrief || isApproved },
        { title: "질문 답변", active: showWorkspace && !hasBrief, done: hasBrief || isApproved },
        { title: "브리프 승인", active: hasBrief && !isApproved, done: isApproved }
    ];
    return `
        <div class="agent-mini-stepper" aria-label="기획 진행 단계">
            ${items.map((item, index) => `
                <div class="agent-mini-step ${item.active ? "is-active" : ""} ${item.done ? "is-done" : ""}">
                    <span>${escapeHTML(String(index + 1))}</span>
                    <strong>${escapeHTML(item.title)}</strong>
                </div>
            `).join("")}
        </div>
    `;
}

function buildPlanningEntryPanel({ planning, angles, selectedIndex, selectedAngle, briefCount, canEnterWorkspace }) {
    return `
        <section class="agent-panel reveal agent-panel--planning agent-panel--planning-entry" style="--stagger:${agentTestRenderSequence++};">
            <div class="agent-panel__head">
                <div>
                    <div class="agent-eyebrow">기획 선택</div>
                    <h2>먼저 기획 방향을 골라 주세요</h2>
                </div>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(humanizeStatus(planning.planningStatus || "PENDING"))}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(angles.length ? `기획안 ${angles.length}개` : "기획안 없음")}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(briefCount ? `브리프 ${briefCount}개` : "브리프 없음")}</span>
                </div>
            </div>
            ${buildPlanningStageStepper({ showWorkspace: false, hasBrief: briefCount > 0 })}
            <section class="agent-planning-section">
                <div class="agent-planning-section__head">
                    <strong>추천 기획안</strong>
                    <span>${escapeHTML(angles.length ? `${selectedIndex + 1}번 선택` : "선택 대기")}</span>
                </div>
                ${angles.length ? buildAngleGrid(angles, selectedIndex) : buildEmptyState("아직 기획안이 준비되지 않았습니다. 잠시 후 다시 확인해 주세요.")}
                ${buildPlanningAngleDetail(selectedAngle, selectedIndex)}
                <div class="agent-actions">
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="planning-enter-workspace" ${canEnterWorkspace ? "" : "disabled"}>이 기획안으로 대화 시작</button>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="planning-refresh-options">다른 기획안 다시 받기</button>
                </div>
            </section>
        </section>
    `;
}

function buildPlanningWorkspacePanel({ planning, selectedAngle, transcriptMessages, brief, briefCount, assistantSummary }) {
    return `
        <div class="agent-planning-workspace">
            <section class="agent-planning-chat">
                <div class="agent-chat-thread">
                    <article class="agent-chat-bubble is-assistant is-accent">
                        <div class="agent-chat-bubble__meta">
                            <span>어시스턴트</span>
                            <span>${escapeHTML(selectedAngle?.title || "선택된 기획안")}</span>
                        </div>
                        <p>${escapeHTML(selectedAngle?.summary || "선택한 기획안을 기준으로 조정을 이어가겠습니다.")}</p>
                    </article>
                    ${transcriptMessages.length
                        ? buildTranscriptList(transcriptMessages)
                        : `
                            <article class="agent-chat-bubble is-assistant">
                                <div class="agent-chat-bubble__meta">
                                    <span>어시스턴트</span>
                                    <span>대화 시작</span>
                                </div>
                                <p>아직 대화 메시지가 없습니다. 아래 입력창에서 바로 기획 피드백을 보내 주세요.</p>
                            </article>
                        `}
                    ${buildPlanningBriefBubble(brief, briefCount)}
                </div>
            </section>

            ${buildPlanningQuestionPanel(planning)}

            <section class="agent-planning-section agent-planning-composer">
                <div class="agent-planning-section__head">
                    <strong>기획 대화 보내기</strong>
                    <span>Enter 전송 · Shift+Enter 줄바꿈</span>
                </div>
                <div class="agent-field">
                    <label class="agent-label" for="agent-planning-message">메시지</label>
                    <textarea class="agent-textarea" id="agent-planning-message" rows="6" placeholder="기획 방향을 더 공격적으로 바꿔줘">${escapeHTML(state.draft.planningMessage || "")}</textarea>
                </div>
                <div class="agent-field">
                    <label class="agent-label" for="agent-brief-revision-note">브리프 수정 메모</label>
                    <textarea class="agent-textarea" id="agent-brief-revision-note" rows="3" placeholder="CTA를 더 직접적으로 바꿔줘">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
                </div>
                <div class="agent-actions">
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="planning-submit-message">메시지 보내기</button>
                    ${buildPlanningBriefActionButtons(brief)}
                </div>
            </section>

            ${buildCanonicalSlotStatePanel(planning)}

            <section class="agent-planning-section agent-planning-summary agent-planning-summary--footer">
                <div class="agent-planning-section__head">
                    <strong>현재 기획 요약</strong>
                    <span>${escapeHTML(humanizeStatus(planning.planningStatus || "PENDING"))}</span>
                </div>
                <p>${escapeHTML(assistantSummary)}</p>
            </section>
        </div>
    `;
}

function buildPlanningQuestionPanel(planning) {
    const questions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    if (!questions.length) {
        return "";
    }

    const cards = questions.slice(0, 3).map((question) => {
        const options = Array.isArray(question.options) ? question.options : [];
        return `
            <article class="agent-preview-card">
                <strong>${escapeHTML(question.title || "확인 질문")}</strong>
                <span>${escapeHTML(question.question || "")}</span>
                ${options.length ? `
                    <div class="agent-chip-grid" style="margin-top: 12px;">
                        ${options.map((option) => `
                            <button
                                type="button"
                                class="agent-chip agent-chip--toggle"
                                data-planning-question-id="${escapeAttribute(question.question_id || "")}"
                                data-planning-question-title="${escapeAttribute(question.title || "")}"
                                data-planning-option-label="${escapeAttribute(option.label || "")}"
                            >
                                ${escapeHTML(option.label || "")}
                            </button>
                        `).join("")}
                    </div>
                ` : `<div class="agent-copy" style="margin-top: 10px;">직접 입력으로 답변해 주세요.</div>`}
            </article>
        `;
    }).join("");

    return `
        <section class="agent-planning-section agent-planning-summary agent-planning-questions">
            <div class="agent-planning-section__head">
                <strong>지금 확인할 질문</strong>
                <span>${escapeHTML(`${questions.length}개 대기`)}</span>
            </div>
            <div class="agent-preview-grid">${cards}</div>
            <p class="agent-copy">추천 옵션을 누르면 아래 메시지 입력창에 답변 초안이 들어갑니다. 필요하면 직접 고쳐서 보내면 됩니다.</p>
        </section>
    `;
}

function buildCanonicalSlotStatePanel(planning) {
    const slotState = planning?.canonicalSlotState || {};
    const requiredSlots = Array.isArray(slotState.required_slots) ? slotState.required_slots : [];
    const missingSlots = Array.isArray(slotState.missing_slots) ? slotState.missing_slots : [];
    const filledSlots = slotState.filled_slots && typeof slotState.filled_slots === "object" ? slotState.filled_slots : {};
    const reopenedSlots = Array.isArray(slotState.reopened_slots) ? slotState.reopened_slots : [];
    const requestedValues = slotState.requested_values && typeof slotState.requested_values === "object" ? slotState.requested_values : {};
    const revisionSummary = typeof slotState.revision_summary === "string" ? slotState.revision_summary.trim() : "";
    const completedCount = requiredSlots.filter((slot) => !missingSlots.includes(slot) && !reopenedSlots.includes(slot)).length;

    if (!requiredSlots.length) {
        return "";
    }

    const items = requiredSlots.map((slot) => {
        const isReopened = reopenedSlots.includes(slot);
        const isFilled = !missingSlots.includes(slot) && !isReopened;
        const value = filledSlots[slot];
        return `
            <article class="agent-preview-card">
                <strong>${escapeHTML(humanizeCanonicalSlot(slot))}</strong>
                <span>${escapeHTML(isFilled ? compactValue(value) || "입력됨" : isReopened ? compactValue(value) || "수정 확인 필요" : "추가 확인 필요")}</span>
                <div class="agent-inline-meta">
                    <span class="agent-chip ${isFilled ? "is-success" : "is-warning"}">${escapeHTML(isFilled ? "filled" : isReopened ? "reopened" : "pending")}</span>
                </div>
            </article>
        `;
    }).join("");
    const reopenedSummary = reopenedSlots.length
        ? `<p class="agent-copy">수정 요청으로 다시 확인할 슬롯: ${escapeHTML(reopenedSlots.map(humanizeCanonicalSlot).join(", "))}</p>`
        : "";
    const requestedSummary = Object.keys(requestedValues).length
        ? `
            <div class="agent-preview-grid" style="margin-top: 12px;">
                ${Object.entries(requestedValues).slice(0, 4).map(([slot, value]) => `
                    <article class="agent-preview-card">
                        <strong>${escapeHTML(humanizeCanonicalSlot(slot))}</strong>
                        <span>${escapeHTML(compactValue(value) || "요청값 없음")}</span>
                    </article>
                `).join("")}
            </div>
        `
        : "";

    return `
        <section class="agent-planning-section agent-planning-summary">
            <div class="agent-planning-section__head">
                <strong>표준 기획 슬롯</strong>
                <span>${escapeHTML(`${completedCount}/${requiredSlots.length} 완료`)}</span>
            </div>
            <div class="agent-preview-grid">${items}</div>
            ${revisionSummary ? `<p class="agent-copy">${escapeHTML(`현재 수정 포커스: ${revisionSummary}`)}</p>` : ""}
            ${reopenedSummary}
            ${requestedSummary}
        </section>
    `;
}

function buildPlanningBriefBubble(brief, briefCount) {
    if (!brief) {
        return `
            <article class="agent-chat-bubble is-system">
                <div class="agent-chat-bubble__meta">
                    <span>시스템</span>
                    <span>브리프</span>
                </div>
                <p>아직 브리프가 준비되지 않았습니다. 기획을 조금 더 조정하면 브리프가 갱신됩니다.</p>
            </article>
        `;
    }

    const statusText = humanizeStatus(brief.status || "") || "알 수 없음";
    const summary = brief.planningSummary || brief.summary || "브리프가 생성되었지만 아직 요약이 없습니다.";
    return `
        <article class="agent-chat-bubble is-system">
            <div class="agent-chat-bubble__meta">
                <span>시스템</span>
                <span>${escapeHTML(`브리프 ${briefCount ? `${briefCount}개 중 현재 선택` : "상태"}`)}</span>
            </div>
            <p>${escapeHTML(`${brief.title || "브리프"} · ${statusText}`)}</p>
            <p>${escapeHTML(summary)}</p>
        </article>
    `;
}

function buildPlanningBriefActionButtons(brief) {
    const briefStatus = String(brief?.status || "");
    const canApprove = briefStatus === "REVIEW_READY";
    const isApproved = briefStatus === "APPROVED";

    return `
        <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise" ${brief ? "" : "disabled"}>브리프 수정 요청</button>
        <button class="agent-button agent-button--ghost" type="button" data-agent-action="brief-approve" ${canApprove || isApproved ? "" : "disabled"}>
            ${escapeHTML(isApproved ? "생성 단계로 이동" : "브리프 승인")}
        </button>
    `;
}

function buildPlanningBriefSection(selectedBrief, briefs) {
    const briefStatus = String(selectedBrief?.status || "");
    const canApprove = briefStatus === "REVIEW_READY";
    const isApproved = briefStatus === "APPROVED";
    const actionHint = isApproved
        ? "이미 승인된 브리프입니다. 생성 단계로 바로 이동할 수 있습니다."
        : canApprove
            ? "이 브리프는 바로 승인할 수 있습니다."
            : "아직 승인 가능한 상태가 아닙니다. 채팅으로 기획을 더 보완해 주세요.";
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
                <div class="agent-copy">${escapeHTML(actionHint)}</div>
                <div class="agent-actions">
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="brief-approve" ${canApprove || isApproved ? "" : "disabled"}>
                        ${escapeHTML(isApproved ? "생성 단계로 이동" : "브리프 승인")}
                    </button>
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
    const planningArtifacts = state.planning?.planningArtifacts || {};
    const planningSurface = planningArtifacts.planning_surface || state.planning?.planningSurface || {};
    const planningEvaluation = planningArtifacts.evaluation_trace || state.planning?.evaluationTrace || {};
    const planningLatency = planningArtifacts.latency_trace || planningSurface.latency_trace || planningEvaluation.latencyTrace || {};
    const generationReview = state.generation?.generationQualityReview || {};
    const guidePreview = state.generation?.guidePreview || {};
    const generationQaSurface = guidePreview.qa_surface || state.generation?.qaSurface || {};
    const generationEvaluation = guidePreview.evaluation_trace || state.generation?.evaluationTrace || {};
    const generationLatency = guidePreview.latency_trace || generationQaSurface.latency_trace || generationEvaluation.latencyTrace || {};
    const variantBundle = state.generation?.variantBundle || guidePreview.variant_bundle || {};
    const productionSurface = guidePreview.production_surface || guidePreview.productionSurface || {};
    const auditReport = guidePreview.output_audit_report || guidePreview.outputAuditReport || {};
    const planningSelectionProfile = planningSurface.selection_profile || {};
    const planningQualityGate = planningSurface.quality_gate || {};
    const planningWinningAngle = planningSurface.winning_angle || {};
    const planningEvaluationSummary = planningSurface.evaluation_summary || {};
    const generationQualityGate = generationQaSurface.quality_gate || {};
    const generationScorecardPreview = generationQaSurface.scorecard_preview || {};
    const generationVariantOverview = generationQaSurface.variant_overview || {};
    const generationRevisionFocus = generationQaSurface.revision_focus || {};
    const generationEvaluationSummary = generationQaSurface.evaluation_summary || {};

    return buildPanel({
        eyebrow: "품질 현황",
        title: "품질 체크",
        leadHTML: "QA에 필요한 핵심 항목만 요약합니다.",
        bodyHTML: `
            ${buildQualitySignalSection({
                title: "Planning QA",
                cards: [
                    { title: "우선 차원", value: formatListValue(planningSelectionProfile.priority_dimensions) },
                    { title: "승인 차단", value: `${Number(planningEvaluationSummary.approval_blocker_count || 0)}개` },
                    { title: "점수 축", value: `${Number(planningEvaluationSummary.quality_score_count || 0)}개 평가 / ${Number(planningEvaluationSummary.passing_threshold_count || 0)}개 통과` },
                    { title: "당선 각도", value: formatQualityValue(planningWinningAngle.title, planningWinningAngle.summary) },
                    { title: "Latency", value: formatLatencyTrace(planningLatency) }
                ],
                detailBlocks: [
                    buildQualityListBlock("선호 차원", planningSelectionProfile.preferred_dimensions),
                    buildQualityListBlock("회피 차원", planningSelectionProfile.avoided_dimensions),
                    buildQualityListBlock("승인 blocker", planningQualityGate.approval_blockers)
                ],
                fallbackItems: [
                    { title: "planning_surface", value: summarizeObjectShape(planningSurface) },
                    { title: "evaluation_trace", value: summarizeObjectShape(planningEvaluation) }
                ]
            })}
            ${buildQualitySignalSection({
                title: "Generation QA",
                cards: [
                    { title: "판정", value: formatQualityValue(generationQualityGate.verdict, generationQualityGate.approved ? "승인됨" : "검토 필요") },
                    { title: "수리 횟수", value: `${Number(generationQualityGate.repair_count || 0)}회` },
                    { title: "점수", value: `overall ${formatNumericValue(generationScorecardPreview.overall_score)} / audit ${formatNumericValue(generationScorecardPreview.audit_score)}` },
                    { title: "변형 묶음", value: `${Number(generationVariantOverview.variant_count || 0)}개 / 선택 ${generationVariantOverview.selected_variant_id || "-"}` },
                    { title: "Latency", value: formatLatencyTrace(generationLatency) }
                ],
                detailBlocks: [
                    buildQualityListBlock("강점", generationScorecardPreview.strengths),
                    buildQualityListBlock("보완점", generationScorecardPreview.weaknesses),
                    buildQualityListBlock("수정 포커스", [
                        `reopened slots ${Number(generationRevisionFocus.reopened_slot_count || 0)}개`,
                        `scene targets ${Number(generationRevisionFocus.scene_target_count || 0)}개`,
                        `script targets ${Number(generationRevisionFocus.script_target_count || 0)}개`
                    ]),
                    buildQualityListBlock("평가 축", generationEvaluationSummary.focus)
                ],
                fallbackItems: [
                    { title: "품질 검토", value: summarizeObjectShape(generationReview) },
                    { title: "변형 묶음", value: summarizeVariantBundle(variantBundle) },
                    { title: "제작 표면", value: summarizeObjectShape(productionSurface) },
                    { title: "출력 점검", value: summarizeObjectShape(auditReport) }
                ]
            })}
        `,
        footerHTML: `<span class="agent-chip is-neutral">필요 시 산출물 미리보기에서 원문 확인</span>`
    });
}

function buildQualitySignalSection({ title, cards = [], detailBlocks = [], fallbackItems = [] }) {
    return `
        <section class="agent-fieldset">
            <div class="agent-fieldset__title">${escapeHTML(title)}</div>
            <div class="agent-preview-grid">
                ${cards.map((item) => `
                    <article class="agent-preview-card">
                        <strong>${escapeHTML(item.title)}</strong>
                        <span>${escapeHTML(item.value || "없음")}</span>
                    </article>
                `).join("")}
            </div>
            ${detailBlocks.filter(Boolean).join("")}
            ${fallbackItems.length ? `
                <div class="agent-copy" style="margin-top: 10px;">
                    ${fallbackItems.map((item) => `${item.title}: ${item.value || "없음"}`).join(" / ")}
                </div>
            ` : ""}
        </section>
    `;
}

function buildQualityListBlock(title, items) {
    const normalizedItems = Array.isArray(items)
        ? items.map((item) => String(item || "").trim()).filter(Boolean)
        : [];
    if (!normalizedItems.length) {
        return "";
    }
    return `
        <div class="agent-fieldset agent-fieldset--quiet" style="margin-top: 12px;">
            <div class="agent-fieldset__title">${escapeHTML(title)}</div>
            <div class="agent-chip-row">
                ${normalizedItems.slice(0, 8).map((item) => `<span class="agent-chip is-neutral">${escapeHTML(item)}</span>`).join("")}
            </div>
        </div>
    `;
}

function formatListValue(value) {
    if (!Array.isArray(value) || !value.length) {
        return "없음";
    }
    return value.map((item) => String(item || "").trim()).filter(Boolean).slice(0, 4).join(", ") || "없음";
}

function formatQualityValue(primary, secondary = "") {
    const left = String(primary || "").trim();
    const right = String(secondary || "").trim();
    if (left && right) {
        return `${left} · ${right}`;
    }
    return left || right || "없음";
}

function formatNumericValue(value) {
    const numeric = Number(value);
    if (!Number.isFinite(numeric)) {
        return "-";
    }
    return numeric.toFixed(2);
}

function formatLatencyTrace(trace) {
    if (!trace || typeof trace !== "object") {
        return "없음";
    }
    const totalLatency = Number(trace.total_latency_ms);
    const segmentCount = Number(trace.segment_count || (Array.isArray(trace.segments) ? trace.segments.length : 0));
    if (!Number.isFinite(totalLatency)) {
        return "없음";
    }
    return `${totalLatency.toFixed(2)}ms / ${Number.isFinite(segmentCount) ? segmentCount : 0} segment`;
}

function buildGenerationReviewCommandPanel(guide, guidePreview, artifacts, selectedArtifactType) {
    const generationReview = guide?.generationQualityReview || {};
    const auditReport = guidePreview?.output_audit_report || guidePreview?.outputAuditReport || {};
    const selectedArtifact = findArtifactByType(artifacts, selectedArtifactType);
    const hasArtifacts = Array.isArray(artifacts) && artifacts.length > 0;
    const status = String(guide?.generationStatus || "READY");
    const reviewSummary = summarizeObjectShape(generationReview) !== "없음"
        ? summarizeObjectShape(generationReview)
        : summarizeObjectShape(auditReport);
    const reviewChip = status === "COMPLETED"
        ? `<span class="agent-chip is-success">검수 가능</span>`
        : status === "GENERATION_IN_PROGRESS"
            ? `<span class="agent-chip is-warning">생성 중</span>`
            : `<span class="agent-chip is-neutral">생성 전</span>`;

    return buildPanel({
        eyebrow: "검수 액션",
        title: "검수 후 다음 행동",
        leadHTML: "생성 결과를 본 뒤 바로 할 일을 세 갈래로 정리했습니다. 미리보기, 수정, 재생성 순서로 확인하면 됩니다.",
        className: "agent-panel--review-command",
        metaHTML: reviewChip,
        bodyHTML: `
            <div class="agent-command-grid">
                <article class="agent-command-card is-primary">
                    <span>01</span>
                    <strong>산출물 열기</strong>
                    <p>${escapeHTML(hasArtifacts ? `${formatArtifactTypeLabel(selectedArtifactType || "GUIDE_JSON")}를 먼저 미리봅니다.` : "생성이 완료되면 산출물 목록이 표시됩니다.")}</p>
                    <button class="agent-button agent-button--primary" type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="${escapeAttribute(selectedArtifactType || "GUIDE_JSON")}" ${selectedArtifact ? "" : "disabled"}>선택 산출물 미리보기</button>
                </article>
                <article class="agent-command-card">
                    <span>02</span>
                    <strong>품질 체크</strong>
                    <p>${escapeHTML(reviewSummary || "품질 검수 결과가 준비되면 핵심 항목만 요약됩니다.")}</p>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-refresh">검수 상태 새로고침</button>
                </article>
                <article class="agent-command-card">
                    <span>03</span>
                    <strong>수정 또는 재생성</strong>
                    <p>방향이 다르면 브리프를 수정하고, 같은 브리프로 다른 변형이 필요하면 다시 생성합니다.</p>
                    <div class="agent-actions">
                        <a class="agent-button agent-button--ghost" href="/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}">기획 수정</a>
                        <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-create">다시 생성</button>
                    </div>
                </article>
            </div>
            ${buildGenerationReviewActionItems(generationReview, auditReport)}
        `
    });
}

function buildGenerationReviewActionItems(generationReview, auditReport) {
    const items = collectGenerationReviewActionItems(generationReview, auditReport);
    if (!items.length) {
        return `
            <section class="agent-review-action-strip">
                <div>
                    <span class="agent-chip is-neutral">검수 수정 포인트 없음</span>
                    <p>품질 검수 결과에서 바로 수정 요청으로 넘길 항목이 감지되면 여기에 표시됩니다.</p>
                </div>
            </section>
        `;
    }

    return `
        <section class="agent-review-action-strip">
            <div class="agent-review-action-strip__head">
                <div>
                    <span class="agent-chip is-warning">검수 기반 수정 제안</span>
                    <p>품질 검수에서 잡힌 항목을 브리프 수정 메모로 바로 옮길 수 있습니다.</p>
                </div>
                <button class="agent-button agent-button--secondary" type="button" data-agent-action="brief-revise">이 메모로 브리프 수정 요청</button>
            </div>
            <div class="agent-review-action-grid">
                ${items.map((item) => `
                    <article class="agent-review-action-card">
                        <strong>${escapeHTML(item.title)}</strong>
                        <p>${escapeHTML(item.detail)}</p>
                        <button
                            class="agent-button agent-button--ghost"
                            type="button"
                            data-agent-action="generation-prepare-brief-revision"
                            data-slot="${escapeAttribute(item.slot || "")}"
                            data-target-type="review"
                            data-target-label="${escapeAttribute(item.title)}"
                            data-requested-value="${escapeAttribute(item.detail)}">
                            검수 메모에 추가
                        </button>
                    </article>
                `).join("")}
            </div>
            <div class="agent-field">
                <label class="agent-label" for="agent-generation-review-revision-note">검수 기반 수정 메모</label>
                <textarea class="agent-textarea" id="agent-generation-review-revision-note" rows="3" placeholder="검수 항목을 눌러 수정 메모를 준비하세요">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
            </div>
        </section>
    `;
}

function collectGenerationReviewActionItems(...sources) {
    const actionableKeys = [
        "required_fixes",
        "requiredFixes",
        "revision_requests",
        "revisionRequests",
        "improvement_suggestions",
        "improvementSuggestions",
        "failed_checks",
        "failedChecks",
        "warnings",
        "issues",
        "recommendations",
        "missing_items",
        "missingItems",
        "risks"
    ];
    const items = [];
    const seen = new Set();

    sources.forEach((source) => {
        if (!source || typeof source !== "object") {
            return;
        }
        actionableKeys.forEach((key) => {
            const rawValue = source[key];
            if (!rawValue) {
                return;
            }
            normalizeGenerationReviewItems(rawValue).forEach((rawItem, index) => {
                const item = normalizeGenerationReviewActionItem(rawItem, key, index);
                if (!item.detail) {
                    return;
                }
                const dedupeKey = `${item.title}::${item.detail}`;
                if (seen.has(dedupeKey)) {
                    return;
                }
                seen.add(dedupeKey);
                items.push(item);
            });
        });
    });

    return items.slice(0, 4);
}

function normalizeGenerationReviewItems(value) {
    if (Array.isArray(value)) {
        return value;
    }
    if (value && typeof value === "object") {
        return Object.entries(value).map(([key, item]) => {
            if (item && typeof item === "object" && !Array.isArray(item)) {
                return { title: humanizeKey(key), ...item };
            }
            return { title: humanizeKey(key), message: compactValue(item) };
        });
    }
    return [value];
}

function normalizeGenerationReviewActionItem(rawItem, key, index) {
    if (rawItem && typeof rawItem === "object" && !Array.isArray(rawItem)) {
        const title = rawItem.title
            || rawItem.label
            || rawItem.name
            || rawItem.check
            || rawItem.area
            || rawItem.slot
            || `${humanizeKey(key)} ${index + 1}`;
        const detail = rawItem.message
            || rawItem.summary
            || rawItem.reason
            || rawItem.recommendation
            || rawItem.fix
            || rawItem.requested_value
            || rawItem.requestedValue
            || compactValue(rawItem);
        return {
            title: String(title || humanizeKey(key)),
            detail: compactValue(detail),
            slot: rawItem.slot || rawItem.canonical_slot || rawItem.canonicalSlot || ""
        };
    }
    return {
        title: `${humanizeKey(key)} ${index + 1}`,
        detail: compactValue(rawItem),
        slot: ""
    };
}

function buildArtifactManifestPanel(artifacts) {
    const listHTML = artifacts.length
        ? artifacts.map((artifact) => `
            <article class="agent-selection-card agent-artifact-card">
                <strong>${escapeHTML(formatArtifactTypeLabel(artifact.artifactType || "산출물"))}</strong>
                <p>${escapeHTML(artifact.publicUrl || artifact.storageKey || "—")}</p>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(artifact.contentChecksum || "")}</span>
                    <button class="agent-button agent-button--secondary" type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="${escapeAttribute(artifact.artifactType || "GUIDE_JSON")}">미리보기</button>
                    ${artifact.publicUrl ? `<a class="agent-button agent-button--ghost" href="${escapeAttribute(artifact.publicUrl)}" target="_blank" rel="noreferrer">원문 열기</a>` : ""}
                </div>
            </article>
        `).join("")
        : buildEmptyState("아직 산출물이 없습니다.");

    return buildPanel({
        eyebrow: "산출물",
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
                <strong>${escapeHTML(selectedBrief.title || `브리프 v${selectedBrief.versionNo || ""}`)}</strong>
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
                    <h3>브리프 목록</h3>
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

function getNormalizedAnalysisTabs(benchmark) {
    return benchmark?.analysisRawPayload?.normalized_analysis_tabs
        || benchmark?.analysisRawPayload?.normalizedAnalysisTabs
        || null;
}

function getBenchmarkPairedScenes(benchmark) {
    const scenes = getBenchmarkScenes(benchmark);
    const evidence = getBenchmarkSceneEvidence(benchmark);
    return scenes.map((scene, index) => ({
        scene,
        evidence: evidence[index] || null,
    }));
}

function buildBenchmarkAnalysisTabsPanel(benchmark, submission) {
    const tabs = getNormalizedAnalysisTabs(benchmark) || {};
    const intakeHref = `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    return buildPanel({
        eyebrow: "Analysis Categories",
        title: "벤치마크 분석 4개 카테고리",
        leadHTML: "원본 영상, 썸네일, 훅, 영상 구조, 딥다이브를 한 화면에서 탭으로 검수합니다.",
        metaHTML: `<a class="agent-button agent-button--primary" href="${escapeAttribute(intakeHref)}">기획 설정으로 이동</a>`,
        className: "agent-panel--analysis-tabs",
        bodyHTML: `
            ${buildAnalysisSourceMedia(tabs, submission)}
            <div class="agent-analysis-tabs">
                <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-thumbnail" checked>
                <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-hook">
                <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-structure">
                <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-deep-dive">
                <div class="agent-analysis-tabs__labels">
                    <label for="agent-analysis-tab-thumbnail">썸네일 분석</label>
                    <label for="agent-analysis-tab-hook">훅 분석</label>
                    <label for="agent-analysis-tab-structure">영상 구조 분석</label>
                    <label for="agent-analysis-tab-deep-dive">딥다이브</label>
                </div>
                <div class="agent-analysis-tabs__panels">
                    <section class="agent-analysis-tab-panel" data-analysis-panel="thumbnail">
                        ${buildThumbnailAnalysisTab(tabs.thumbnail || {})}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="hook">
                        ${buildHookAnalysisTab(tabs.hook || {})}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="structure">
                        ${buildStructureAnalysisTab(tabs.structure || {}, benchmark)}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="deep-dive">
                        ${buildDeepDiveAnalysisTab(benchmark, submission)}
                    </section>
                </div>
            </div>
        `
    });
}

function buildAnalysisSourceMedia(tabs, submission) {
    const source = tabs?.source || {};
    const video = source.video || {};
    const metadata = source.metadata || {};
    const videoUrl = video.public_url || video.publicUrl || "";
    const thumbnailUrl = tabs?.thumbnail?.imageUrl || "";
    const title = metadata.title || submission?.normalizedSourceUrl || submission?.sourceUrl || "벤치마크 원본";
    const platform = metadata.platform_type || submission?.platformType || "platform";

    return `
        <section class="agent-analysis-source-card">
            <div class="agent-analysis-source-card__media">
                ${videoUrl
                    ? `<video controls playsinline preload="metadata" poster="${escapeAttribute(thumbnailUrl)}" src="${escapeAttribute(videoUrl)}"></video>`
                    : thumbnailUrl
                        ? `<img src="${escapeAttribute(thumbnailUrl)}" alt="벤치마크 썸네일">`
                        : `<div class="agent-empty-state">원본 영상 공개 URL이 아직 없습니다.</div>`
                }
            </div>
            <div class="agent-analysis-source-card__copy">
                <div class="agent-eyebrow">${escapeHTML(platform)}</div>
                <h3>${escapeHTML(title)}</h3>
                <p>${escapeHTML(metadata.description || "다운로드된 원본 영상과 추출 메타데이터를 기준으로 분석합니다.")}</p>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">video ${escapeHTML(video.status || "unknown")}</span>
                    <span class="agent-chip is-neutral">thumbnail ${escapeHTML(tabs?.thumbnail?.status || "unknown")}</span>
                    ${metadata.duration_sec ? `<span class="agent-chip is-neutral">${escapeHTML(`${Number(metadata.duration_sec).toFixed(1)}s`)}</span>` : ""}
                </div>
            </div>
        </section>
    `;
}

function buildThumbnailAnalysisTab(tab) {
    const evidence = Array.isArray(tab.evidence) ? tab.evidence : [];
    const attemptedSources = Array.isArray(tab.attemptedSources) ? tab.attemptedSources : [];
    const visualElements = Array.isArray(tab.visualElements) ? tab.visualElements : [];
    const imageSize = tab.imageSize && typeof tab.imageSize === "object"
        ? `${tab.imageSize.width || 0}x${tab.imageSize.height || 0}`
        : "";
    return `
        <div class="agent-analysis-tab-grid">
            <div class="agent-analysis-media-frame">
                ${tab.imageUrl
                    ? `<img src="${escapeAttribute(tab.imageUrl)}" alt="썸네일 분석 이미지">`
                    : `<div class="agent-empty-state">썸네일 이미지가 아직 없습니다.</div>`
                }
            </div>
            <div class="agent-analysis-tab-copy">
                ${buildStatGrid([
                    { title: "메인 텍스트", value: tab.mainText || "감지 없음" },
                    { title: "텍스트 비율", value: tab.textRatio !== undefined ? String(tab.textRatio) : "없음" },
                    { title: "레이아웃", value: tab.layoutComposition || "분석 대기" },
                    { title: "CTR 등급", value: tab.ctrGrade || "추정 불가" },
                    { title: "주요 색상", value: Array.isArray(tab.colors) ? tab.colors.join(", ") : "없음" },
                    { title: "얼굴 노출", value: tab.facePresence || "분석 대기" },
                    { title: "숫자 강조", value: tab.numberEmphasis ? "있음" : "없음" },
                    { title: "감정 유발", value: tab.emotionTrigger || "분석 대기" },
                    { title: "이미지 출처", value: tab.source || "unknown" },
                    { title: "Fallback", value: tab.fallbackUsed ? "첫 프레임 사용" : "플랫폼/메타 이미지" },
                    { title: "이미지 크기", value: imageSize || "분석 대기" },
                    { title: "시각 요소", value: visualElements.length ? visualElements.join(", ") : "감지 없음" }
                ])}
                ${buildNarrativeSection("핵심 분석", tab.coreAnalysis || "썸네일 핵심 분석이 아직 없습니다.")}
                ${buildBulletSection("시도한 썸네일 소스", attemptedSources)}
                ${buildBulletSection("근거", evidence)}
            </div>
        </div>
    `;
}

function buildHookAnalysisTab(tab) {
    const core = tab.coreCard || {};
    const insight = tab.insightBox || {};
    return `
        <div class="agent-analysis-tab-copy">
            ${buildStatGrid([
                { title: "훅 구간", value: core.hookRange || "0~3초" },
                { title: "오프닝 유형", value: core.openingType || "분석 대기" },
                { title: "감정 자극", value: core.emotionTrigger || "분석 대기" },
                { title: "페이싱", value: core.pacing || "분석 대기" }
            ])}
            <div class="agent-analysis-insight-box">
                <strong>인사이트 박스</strong>
                ${buildStatGrid([
                    { title: "시청자 포지셔닝", value: insight.viewerPositioning || "분석 대기" },
                    { title: "시각적 훅", value: insight.visualHook || "분석 대기" },
                    { title: "첫 문장", value: insight.firstSentence || "감지 없음" }
                ])}
            </div>
            ${buildNarrativeSection("핵심 분석", tab.coreAnalysis || "훅 핵심 분석이 아직 없습니다.")}
            ${buildBulletSection("근거", tab.evidence || [])}
        </div>
    `;
}

function buildStructureAnalysisTab(tab, benchmark = {}) {
    const scenes = Array.isArray(tab.scenes) ? tab.scenes : [];
    const pairedScenes = getBenchmarkPairedScenes(benchmark);
    const sceneRows = scenes.length
        ? scenes.map((scene, index) => ({
            scene: {
                ...(pairedScenes[index]?.scene || {}),
                ...scene,
                capture: scene?.capture || pairedScenes[index]?.scene?.capture || {},
            },
            evidence: pairedScenes[index]?.evidence || null,
        }))
        : pairedScenes;
    return `
        <div class="agent-analysis-tab-copy">
            ${buildNarrativeSection("영상 개요", tab.overview || "영상 개요가 아직 없습니다.")}
            ${buildNarrativeSection("스토리 전개 구성", tab.storyStructure || "스토리 구조 분석이 아직 없습니다.")}
            ${buildNarrativeSection("편집 및 연출 포인트", tab.editingPoints || "편집 포인트 분석이 아직 없습니다.")}
            ${buildNarrativeSection("핵심 타겟층", tab.targetAudience || "타겟층 분석이 아직 없습니다.")}
            ${buildBulletSection("바이럴 포인트", tab.viralPoints || [])}
            ${buildNarrativeSection("현재 트렌드 맥락", tab.trendContext || "")}
            ${buildNarrativeSection("CTA 전략", tab.ctaStrategy || "")}
            ${sceneRows.length ? `
                <section class="agent-narrative-section">
                    <h3>씬 단위 편집 포인트 / 구조와 캡처</h3>
                    <div class="agent-scene-list">
                        ${sceneRows.map(({ scene, evidence }, index) => renderAnalysisTabSceneCard(scene, evidence, index)).join("")}
                    </div>
                </section>
            ` : ""}
        </div>
    `;
}

function renderAnalysisTabSceneCard(scene, evidence = null, index = 0) {
    const capture = scene?.capture || {};
    const publicUrl = capture.public_url || capture.publicUrl || "";
    const confidence = Number(scene?.confidence || 0);
    const transcriptItems = Array.isArray(evidence?.transcript_segments) ? evidence.transcript_segments : [];
    const ocrItems = Array.isArray(evidence?.ocr_events) ? evidence.ocr_events : [];
    return `
        <article class="agent-analysis-scene-tile">
            <div class="agent-analysis-scene-tile__image">
                ${publicUrl
                    ? `<img src="${escapeAttribute(publicUrl)}" alt="scene ${escapeAttribute(String(scene?.scene_number || index + 1))} capture">`
                    : `<div class="agent-empty-state">캡처 없음</div>`
                }
            </div>
            <div class="agent-analysis-scene-tile__copy">
                <div class="agent-eyebrow">SCENE ${escapeHTML(String(scene?.scene_number || index + 1))} · ${escapeHTML(formatSceneRange(scene))}</div>
                <h3>${escapeHTML(sceneRoleLabel(scene?.scene_role))}</h3>
                <p>${escapeHTML(scene?.visual_summary || scene?.scene_point || "장면 요약 없음")}</p>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(scene?.transition_type || scene?.transition_hint || "transition")}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(capture.status || "capture pending")}</span>
                    ${confidence ? `<span class="agent-chip is-neutral">${escapeHTML(`CONF ${confidence.toFixed(2)}`)}</span>` : ""}
                </div>
                <div class="agent-analysis-scene-tile__details">
                    ${buildNarrativeSection("카메라 문법", scene?.camera_language || "")}
                    ${buildNarrativeSection("전환 추정", scene?.transition_hint || scene?.transition_type || "")}
                    ${buildBulletSection("자막 힌트", arrayOrSingle(scene?.subtitle_texts || scene?.subtitle_summary))}
                    ${buildNarrativeSection("내레이션 / 대사", scene?.narration_summary || scene?.narration_excerpt || "")}
                    ${buildNarrativeSection("이 씬의 포인트", scene?.scene_point || "")}
                    ${buildNarrativeSection("왜 먹히는지", scene?.why_it_works || "")}
                    ${buildNarrativeSection("우리 영상에 가져올 점", scene?.transfer_note || scene?.editing_takeaway || "")}
                    ${buildEvidenceList("대사 근거", transcriptItems, (item) => `- ${item.start}s~${item.end}s · ${item.text}`)}
                    ${buildEvidenceList("OCR 근거", ocrItems, (item) => `- ${item.time_sec}s · ${item.zone || "zone"} · ${item.text}`)}
                </div>
            </div>
        </article>
    `;
}

function buildDeepDiveAnalysisTab(benchmark, submission) {
    return `
        <div class="agent-analysis-tab-copy">
            ${buildAnalysisNarrativePanel(benchmark, submission)}
            ${buildSceneDeepDivePanel(benchmark)}
        </div>
    `;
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

    return buildDisclosurePanel({
        eyebrow: "Analysis Summary",
        title: "영상 분석 결과",
        leadHTML: "상단 digest를 읽은 뒤 더 깊게 보고 싶을 때 펼쳐서 확인합니다.",
        open: true,
        className: "agent-panel--analysis-report",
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
            <span class="agent-chip ${benchmark.readyForReferenceSelection ? "is-success" : "is-warning"}">${escapeHTML(benchmark.readyForReferenceSelection ? "분석 완료" : "분석 진행 중")}</span>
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

    return buildDisclosurePanel({
        eyebrow: "Benchmark Deep Dive",
        title: "벤치마크 딥다이브 : 핵심 요약",
        leadHTML: "트렌드 맥락, 반복 요소, 근거 출처처럼 긴 참고 자료를 한 번 더 깊게 확인합니다.",
        className: "agent-panel--analysis-report",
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
            <h3>근거 출처</h3>
            ${status === "FAILED" ? `<p>${escapeHTML("근거 수집은 실패했고, 지금 화면은 내부 분석 증거 기반 대체 결과를 보여주고 있습니다.")}</p>` : ""}
            ${normalized.length ? `
                <ul class="agent-bullet-list">
                    ${normalized.slice(0, 5).map((source) => `
                        <li>
                            <a href="${escapeAttribute(source.url || "#")}" target="_blank" rel="noreferrer">${escapeHTML(source.title || source.url || "출처")}</a>
                            ${escapeHTML(` · ${source.publisher || "발행처"} · ${source.published_at || "시각 미상"} · ${source.reason_used || "참고 맥락"}`)}
                        </li>
                    `).join("")}
                </ul>
            ` : ""}
            ${normalizedClaims.length ? `
                <h3>근거 기반 주장</h3>
                <ul class="agent-bullet-list">
                    ${normalizedClaims.slice(0, 5).map((claim) => `
                        <li>${escapeHTML(`${claim.claim || ""} (${claim.confidence_note || "근거 확보"})`)}</li>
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

    return buildDisclosurePanel({
        eyebrow: "Scene Evidence",
        title: "씬 단위 편집 포인트",
        leadHTML: "hook, proof, payoff, CTA 흐름이 실제 컷과 자막/대사 근거로 어떻게 잡히는지 보여줍니다.",
        className: "agent-panel--scene-evidence",
        bodyHTML: pairedScenes.length
            ? `<div class="agent-scene-list">${pairedScenes.map(({ scene, evidence }, index) => renderSceneEvidenceCard(scene, evidence, index)).join("")}</div>`
            : buildEmptyState("scene evidence가 아직 없습니다."),
        footerHTML: `
            <span class="agent-chip is-neutral">${escapeHTML(`project ${shortId(state.projectId || "")}`)}</span>
            <span class="agent-chip is-neutral">${escapeHTML(submission?.normalizedSourceUrl || submission?.sourceUrl || humanizeStep(currentStep))}</span>
        `
    });
}

function renderSceneEvidenceCard(scene, evidence, index = 0) {
    const sceneRole = sceneRoleLabel(scene?.scene_role);
    const confidence = Number(scene?.confidence || 0);
    const transcriptItems = Array.isArray(evidence?.transcript_segments) ? evidence.transcript_segments : [];
    const ocrItems = Array.isArray(evidence?.ocr_events) ? evidence.ocr_events : [];

    return `
        <details class="agent-scene-card" open>
            <summary class="agent-scene-card__head">
                <div>
                    <div class="agent-eyebrow">SCENE ${escapeHTML(String(scene?.scene_number || "?"))} · ${escapeHTML(formatSceneRange(scene))}</div>
                    <h3>${escapeHTML(sceneRole)}</h3>
                </div>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(`CONF ${confidence ? confidence.toFixed(2) : "0.00"}`)}</span>
                    <span class="agent-disclosure__chevron" aria-hidden="true"></span>
                </div>
            </summary>
            <div class="agent-scene-card__body">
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
            </div>
        </details>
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
    const source = benchmark?.benchmarkProfile?.source_label || benchmark?.benchmarkProfile?.sourceUrl || submission?.normalizedSourceUrl || submission?.sourceUrl || "출처";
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
                    <strong>${escapeHTML(agentTestArtifactPreview.artifactType || "산출물")}</strong>
                    <span>${escapeHTML(formatDateTime(agentTestArtifactPreview.fetchedAt) || "")}</span>
                </div>
                <div class="agent-actions">
                    <button class="agent-button agent-button--secondary" type="button" id="agent-artifact-preview-copy">복사</button>
                    <button class="agent-button agent-button--secondary" type="button" id="agent-artifact-preview-download">다운로드</button>
                    <button class="agent-button agent-button--ghost" type="button" id="agent-artifact-preview-close">닫기</button>
                </div>
            </div>
            <pre>${escapeHTML(agentTestArtifactPreview.preview || "")}</pre>
        </section>
    `;
}

function buildTranscriptList(messages) {
    return `
        <div class="agent-chat-thread__messages">
            ${messages.map((message) => renderPlanningMessage(message)).join("")}
        </div>
    `;
}

function renderPlanningMessage(message) {
    const role = String(message.role || "assistant").toLowerCase();
    const bubbleClass = role === "user"
        ? "is-user"
        : role === "system"
            ? "is-system"
            : "is-assistant";
    return `
        <article class="agent-chat-bubble ${bubbleClass}">
            <div class="agent-chat-bubble__meta">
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
        angle_selection: "기획안 선택",
        planning_summary: "기획 요약",
        candidate_angles: "기획 각도",
        system_summary: "시스템 요약"
    };
    return map[String(type || "message").toLowerCase()] || humanizeKey(type || "message");
}

function renderReferenceSelectionPanel() {
    const selectedDimensions = Array.isArray(state.draft.selectedDimensions) ? state.draft.selectedDimensions : [];
    const canSubmit = selectedDimensions.length > 0;
    return buildPanel({
        eyebrow: "Reference Selection",
        title: "참고 요소 선택",
        leadHTML: "analysis를 읽고 실제로 가져갈 reference dimension을 직접 잠급니다. 최소 1개는 명시적으로 선택해야 다음 단계 판단이 흔들리지 않습니다.",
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
            <button class="agent-button agent-button--primary" type="button" data-agent-action="analysis-submit-reference" ${canSubmit ? "" : "disabled"}>참고 요소 제출</button>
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
            <div class="agent-copy" style="margin-bottom: 12px;">벤치마킹 영상 카테고리 추정값을 참고해서 제작 category를 선택하세요. 현재 하네스는 전체 category 흐름을 점검하되, 실제 질문 구조는 category별로 조금 다르게 내려옵니다.</div>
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

function getIntakeFixedInputMissingFields(intake) {
    const missing = [];
    const platforms = normalizeDraftListValue(intake.uploadPlatforms);
    if (!String(state.draft.category || "").trim()) {
        missing.push({ label: "카테고리", fieldId: "agent-intake-category" });
    }
    if (!String(intake.faceExposurePlan || "").trim()) {
        missing.push({ label: "얼굴 노출 방식", fieldId: "agent-intake-face-exposure" });
    }
    if (!String(intake.targetDurationSec || "").trim()) {
        missing.push({ label: "목표 길이", fieldId: "agent-intake-duration" });
    }
    if (!platforms.length) {
        missing.push({ label: "업로드 플랫폼", fieldId: "agent-intake-platforms" });
    }
    if (!String(intake.shootEnvironment || "").trim()) {
        missing.push({ label: "촬영 환경", fieldId: "agent-intake-shoot-environment" });
    }
    return missing;
}

function buildAnalysisHandoffPanel(benchmark) {
    const adaptable = arrayOrSingle(benchmark?.adaptableElements || benchmark?.benchmarkDna?.adaptable_elements).filter(Boolean);
    const doNotCopy = arrayOrSingle(benchmark?.doNotCopyElements || benchmark?.riskReport?.do_not_copy_elements).filter(Boolean);
    const evidenceItems = [
        { title: "훅 포인트", value: benchmark?.hookSummary || "아직 훅 요약이 없습니다." },
        { title: "스토리 구조", value: benchmark?.persuasionStructureSummary || "아직 구조 요약이 없습니다." },
        { title: "컷 리듬", value: benchmark?.editPace || "아직 편집 리듬 요약이 없습니다." },
        { title: "자막 스타일", value: benchmark?.subtitleStyleSummary || "아직 자막 요약이 없습니다." },
        { title: "말투 / 나레이션", value: benchmark?.narrationStyleSummary || "아직 나레이션 요약이 없습니다." }
    ];
    return buildPanel({
        eyebrow: "Analysis Handoff",
        title: "분석 근거를 다시 확인하고 잠글 제약조건을 정합니다",
        leadHTML: "planning 전에 다시 묻지 않도록, 먼저 이 benchmark 근거를 읽고 고정 입력을 잠가 주세요.",
        bodyHTML: `
            <div class="agent-preview-grid">
                ${evidenceItems.map((item) => `
                    <article class="agent-preview-card">
                        <strong>${escapeHTML(item.title)}</strong>
                        <span>${escapeHTML(item.value)}</span>
                    </article>
                `).join("")}
            </div>
            ${buildBulletSection("우리 영상에 가져올 점", adaptable.length ? adaptable : ["아직 adaptable 요소가 없습니다."])}
            ${buildBulletSection("그대로 베끼지 말아야 할 점", doNotCopy.length ? doNotCopy : ["아직 do-not-copy 요소가 없습니다."])}
        `
    });
}

function buildIntakeFieldMarkup(intake, selectedCategory) {
    const sections = [
        buildIntakeSection({
            eyebrow: "Step 2",
            title: "필수 설정",
            description: "카테고리, 얼굴 노출, 길이, 플랫폼, 제작 환경은 AI 기획 전에 먼저 잠급니다.",
            open: true,
            required: true,
            bodyHTML: [
            buildFieldGroup({
                id: "agent-intake-category",
                label: "만들고 싶은 영상의 카테고리",
                value: selectedCategory || DEFAULT_CATEGORY,
                type: "choice_chips",
                options: CATEGORY_OPTIONS.map((option) => ({ value: option, label: CATEGORY_LABELS[option] || option })),
                help: "분석 영상의 분류가 아니라, 지금 만들 영상의 목적을 고릅니다.",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-face-exposure",
                label: "얼굴 노출 방식",
                value: intake.faceExposurePlan || "",
                type: "choice_chips",
                options: FACE_EXPOSURE_OPTIONS,
                help: "planning 전에 먼저 잠가 두는 필수 제약입니다.",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-duration",
                label: "목표 영상 길이",
                value: intake.targetDurationSec || "",
                type: "choice_chips",
                options: DURATION_BUCKET_OPTIONS,
                help: "현재 하네스는 구간 선택을 대표 초 값으로 저장합니다.",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-platforms",
                label: "업로드 플랫폼",
                value: intake.uploadPlatforms || "",
                type: "chip_group",
                options: PLATFORM_OPTIONS,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-shoot-environment",
                label: "촬영 / 제작 환경",
                value: intake.shootEnvironment || "",
                placeholder: "예: 집, 사무실, 매장, 야외, 차 안, 학교, 화면 녹화, 기존 사진/자료 위주",
                type: "textarea",
                rows: 3,
                help: "촬영 여부를 따로 묻지 않고, 실제로 쓸 수 있는 환경과 소스를 한 번에 적습니다.",
                span: 2
            })
            ].join("")
        }),
        buildIntakeSection({
            eyebrow: "Step 2.5",
            title: "초기 아이디어 seed",
            description: "이미 떠오른 아이디어가 있다면 최대한 많이 적어두세요. 다음 단계 질문 수를 줄이고 기획 정확도를 높입니다.",
            open: true,
            className: "agent-intake-section--seed",
            bodyHTML: [
            buildFieldGroup({
                id: "agent-intake-one-line",
                label: "이미 생각해둔 아이디어 / 만들고 싶은 이야기",
                value: intake.oneLineIntro || "",
                placeholder: "예: 대학생 때 창업해서 2년 만에 포르쉐를 산 이야기를 하고 싶어요.",
                type: "textarea",
                rows: 4,
                help: "비워도 되지만, 아이디어가 있으면 최대한 적어두면 3단계 AI 기획 질문이 훨씬 정확해집니다.",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-core-problem",
                label: "살리고 싶은 상황 / 문제 제기 / 반전 포인트",
                value: intake.coreProblem || "",
                placeholder: "예: 처음엔 다들 안 된다고 했지만, 실제 결과로 보여주고 싶어요.",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-target-customer",
                label: "보여주고 싶은 대상",
                value: intake.targetCustomer || "",
                placeholder: "예: 창업을 고민하는 대학생, 실용적인 제품을 찾는 1인가구"
            }),
            buildFieldGroup({
                id: "agent-intake-cta-goal",
                label: "원하는 다음 행동",
                value: intake.ctaGoal || "",
                placeholder: "댓글, 팔로우, 구매, 다음 편 유도"
            }),
            buildFieldGroup({
                id: "agent-intake-must-include",
                label: "꼭 넣고 싶은 장면 / 문구",
                value: intake.mustIncludePhrases || "",
                placeholder: "예: 포르쉐 키를 처음 보여주는 장면, 창업 첫 실패 이야기",
                type: "textarea",
                rows: 3,
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-avoid",
                label: "피하고 싶은 방향",
                value: intake.avoidPhrases || "",
                placeholder: "예: 너무 자랑처럼 보이는 톤, 과장 광고 느낌",
                type: "textarea",
                rows: 3,
                span: 2
            })
            ].join("")
        }),
        buildIntakeSection({
            eyebrow: "Optional",
            title: "상품 / 근거 보강",
            description: "상품형·리뷰형이면 URL, 장점, 근거를 추가하세요. 비워도 필수 진행은 가능합니다.",
            bodyHTML: [
            buildFieldGroup({
                id: "agent-intake-product-url",
                label: "상품 URL",
                value: intake.productUrl || "",
                placeholder: "https://...",
                span: 2
            }),
            buildFieldGroup({
                id: "agent-intake-product-name",
                label: "상품명 / 소재명",
                value: intake.productName || "",
                placeholder: "상품명 또는 영상 소재명"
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
                id: "agent-intake-proof-points",
                label: "신뢰 근거",
                value: intake.proofPoints || "",
                placeholder: "숫자, 후기, 인증, 비교 포인트",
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
                id: "agent-intake-narration",
                label: "나레이션 방식",
                value: intake.narrationStyle || "",
                type: "select",
                options: [
                    { value: "", label: "선택 안 함" },
                    { value: "voiceover", label: "목소리만" },
                    { value: "human_voice", label: "사람 보이스" },
                    { value: "mixed", label: "혼합" },
                    { value: "no_narration", label: "나레이션 없음" },
                    { value: "tts", label: "TTS" }
                ]
            }),
            ].join("")
        })
    ];

    return `<div class="agent-intake-stack">${sections.join("")}</div>`;
}

function buildIntakeSection({ eyebrow, title, description, bodyHTML, open = false, required = false, className = "" }) {
    return `
        <details class="agent-fieldset agent-intake-section ${className}" ${open ? "open" : ""}>
            <summary class="agent-fieldset__summary">
                <div>
                    <div class="agent-fieldset__title">${escapeHTML(eyebrow || "")}</div>
                    <strong>${escapeHTML(title)}</strong>
                    <p>${escapeHTML(description || "")}</p>
                </div>
                <div class="agent-inline-meta">
                    ${required ? `<span class="agent-chip is-warning">필수</span>` : `<span class="agent-chip is-neutral">선택</span>`}
                    <span class="agent-disclosure__chevron" aria-hidden="true"></span>
                </div>
            </summary>
            <div class="agent-field-grid">
                ${bodyHTML}
            </div>
        </details>
    `;
}

function renderIntakeWorkspacePanel(selectedCategory, benchmark) {
    const missingFixedInputs = getIntakeFixedInputMissingFields(state.draft.intake);
    const readyToSubmit = missingFixedInputs.length === 0;
    return buildPanel({
        eyebrow: "Fixed Inputs",
        title: "고정 입력을 먼저 잠급니다",
        leadHTML: `${escapeHTML(CATEGORY_LABELS[selectedCategory] || selectedCategory || DEFAULT_CATEGORY)} 제작 기준으로 planning 전에 다시 묻지 않을 제약을 먼저 확정합니다.`,
        bodyHTML: `
            ${missingFixedInputs.length ? `
                <div class="agent-missing-strip">
                    <span>먼저 잠가야 할 항목</span>
                    <div class="agent-chip-grid">
                        ${missingFixedInputs.map((item) => `
                            <button class="agent-chip agent-chip--toggle is-warning" type="button" data-agent-focus-field="${escapeAttribute(item.fieldId)}">
                                ${escapeHTML(item.label)}
                            </button>
                        `).join("")}
                    </div>
                </div>
            ` : `
                <div class="agent-missing-strip is-complete">
                    <span>필수 고정 입력 완료</span>
                    <p>아래 보조 정보는 planning 품질을 더 올릴 때만 추가로 적으면 됩니다.</p>
                </div>
            `}
            ${buildIntakeFieldMarkup(state.draft.intake, selectedCategory)}
        `,
        footerHTML: `
            <button class="agent-button agent-button--primary" type="button" data-agent-action="intake-submit" ${readyToSubmit ? "" : "disabled"}>고정 입력 잠그고 planning으로 이동</button>
        `
    });
}

function bindHubPage(initial = false) {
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
            setLoadingState(true, "벤치마크 URL을 제출하고 분석을 준비하는 중입니다.");
            renderCurrentPage();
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
            } finally {
                setLoadingState(false);
                if (!document.body.classList.contains("is-leaving")) {
                    renderCurrentPage();
                }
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
    bindIntakeMissingFieldChips();
}

function bindChatForms(initial = false) {
    const input = document.querySelector("#agent-planning-message");
    const revisionNote = document.querySelector("#agent-brief-revision-note");
    bindDraftInput(input, "planningMessage");
    bindDraftInput(revisionNote, "briefRevisionNote");

    if (input && !input.dataset.agentModernBound) {
        input.dataset.agentModernBound = "1";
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

    const planningOptionButtons = Array.from(document.querySelectorAll("[data-planning-option-label]"));
    planningOptionButtons.forEach((button) => {
        if (button.dataset.agentModernBound) {
            return;
        }
        button.dataset.agentModernBound = "1";
        button.addEventListener("click", () => {
            const questionTitle = button.getAttribute("data-planning-question-title") || "";
            const optionLabel = button.getAttribute("data-planning-option-label") || "";
            updateState((draft) => {
                draft.draft.planningMessage = buildPlanningOptionDraft(questionTitle, optionLabel);
            });
            renderCurrentPage();
            const nextInput = document.querySelector("#agent-planning-message");
            const composer = nextInput?.closest(".agent-planning-composer");
            if (composer) {
                composer.classList.add("is-composer-highlighted");
                window.setTimeout(() => composer.classList.remove("is-composer-highlighted"), 1000);
            }
            if (nextInput && typeof nextInput.focus === "function") {
                nextInput.focus();
            }
        });
    });
}

function bindGenerationForms(initial = false) {
    bindDraftInput(document.querySelector("#agent-generation-brief-id"), "generationBriefVersionId");
    bindDraftInput(document.querySelector("#agent-generation-mode"), "generationMode");
    bindDraftInput(document.querySelector("#agent-generation-variant-count"), "variantCount");
    bindDraftInput(document.querySelector("#agent-brief-revision-note"), "briefRevisionNote");
    bindDraftInput(document.querySelector("#agent-generation-review-revision-note"), "briefRevisionNote");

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
            closeArtifactPreviewDrawer();
        });
    }
    const copyButton = document.querySelector("#agent-artifact-preview-copy");
    if (copyButton && !copyButton.dataset.agentModernBound) {
        copyButton.dataset.agentModernBound = "1";
        copyButton.addEventListener("click", async () => {
            const ok = await copyArtifactPreviewToClipboard();
            copyButton.textContent = ok ? "복사됨" : "복사 실패";
            window.setTimeout(() => {
                copyButton.textContent = "복사";
            }, 1300);
        });
    }
    const downloadButton = document.querySelector("#agent-artifact-preview-download");
    if (downloadButton && !downloadButton.dataset.agentModernBound) {
        downloadButton.dataset.agentModernBound = "1";
        downloadButton.addEventListener("click", () => {
            downloadArtifactPreview();
        });
    }
}

function closeArtifactPreviewDrawer() {
    if (!agentTestArtifactPreview) {
        return false;
    }
    agentTestArtifactPreview = null;
    renderCurrentPage();
    return true;
}

window.agentTestModernCloseArtifactPreview = closeArtifactPreviewDrawer;

async function copyArtifactPreviewToClipboard() {
    const text = String(agentTestArtifactPreview?.preview || "");
    if (!text) {
        return false;
    }
    try {
        if (navigator.clipboard?.writeText) {
            await navigator.clipboard.writeText(text);
            return true;
        }
    } catch (error) {
        // Fall back to execCommand below.
    }
    const textarea = document.createElement("textarea");
    textarea.value = text;
    textarea.setAttribute("readonly", "readonly");
    textarea.style.position = "fixed";
    textarea.style.opacity = "0";
    document.body.appendChild(textarea);
    textarea.select();
    let copied = false;
    try {
        copied = document.execCommand("copy");
    } catch (error) {
        copied = false;
    }
    textarea.remove();
    return copied;
}

function downloadArtifactPreview() {
    const text = String(agentTestArtifactPreview?.preview || "");
    if (!text) {
        return;
    }
    const artifactType = String(agentTestArtifactPreview?.artifactType || "artifact").toLowerCase();
    const extension = artifactType.includes("json") ? "json" : artifactType.includes("md") ? "md" : "txt";
    const safeName = artifactType.replace(/[^a-z0-9_-]+/gi, "-").replace(/^-+|-+$/g, "") || "artifact";
    const blob = new Blob([text], { type: extension === "json" ? "application/json" : "text/plain" });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = `${safeName}.${extension}`;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    URL.revokeObjectURL(url);
}

function showArtifactPreviewDrawer(preview) {
    agentTestArtifactPreview = {
        artifactType: preview?.artifactType || "산출물",
        preview: preview?.preview || "",
        generationRequestId: preview?.generationRequestId || "",
        fetchedAt: preview?.fetchedAt || new Date().toISOString()
    };
    renderCurrentPage();
}

window.agentTestModernShowArtifactPreview = showArtifactPreviewDrawer;

function fetchArtifact(artifactType) {
    return (async () => {
        if (!state.projectId) {
            throw new Error("project가 없습니다.");
        }

        const generationRequestId = state.generation?.generationRequestId || state.project?.activeRunId || state.draft.generationRequestId;
        if (!generationRequestId) {
            throw new Error("산출물을 불러올 generationRequestId가 없습니다.");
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
        INTAKE_READY: "추가 정보 준비됨",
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
        REFERENCE_SELECTION: "분석 근거 확인",
        CATEGORY_SELECTION: "카테고리 선택",
        INTAKE_FORM: "기획 설정",
        PLANNING: "기획",
        BRIEF_REVIEW: "브리프 검토",
        GENERATION: "생성",
        RESULT: "결과"
    };

    return map[value] || String(value).toLowerCase().replaceAll("_", " ");
}

function formatArtifactTypeLabel(value) {
    const normalized = String(value || "").trim().toUpperCase();
    const map = {
        GUIDE_JSON: "촬영가이드",
        SCRIPT_MARKDOWN: "스크립트",
        CAPTION_PLAN: "자막 계획",
        SHOT_LIST: "샷 리스트"
    };
    return map[normalized] || String(value || "산출물").replaceAll("_", " ");
}

function storageAssetTypeLabel(value) {
    const normalized = String(value || "").trim();
    const map = {
        scene_capture: "씬 캡처",
        thumbnail: "썸네일",
        source_video: "원본 영상",
        source_metadata: "메타데이터",
        source_asset: "소스 asset"
    };
    return map[normalized] || humanizeKey(normalized || "asset");
}

function formatBytes(value) {
    const bytes = Number(value || 0);
    if (!Number.isFinite(bytes) || bytes <= 0) {
        return "0 B";
    }
    const units = ["B", "KB", "MB", "GB"];
    let size = bytes;
    let index = 0;
    while (size >= 1024 && index < units.length - 1) {
        size /= 1024;
        index += 1;
    }
    return `${size.toFixed(index === 0 ? 0 : 1)} ${units[index]}`;
}

function humanizeFailureStage(value) {
    if (!value) {
        return "알 수 없음";
    }
    const normalized = String(value).trim().toUpperCase();
    const map = {
        BENCHMARK: "벤치마크",
        BENCHMARK_ANALYSIS: "벤치마크 분석",
        PLANNING: "기획",
        GENERATION: "생성",
        PERSISTENCE: "영속화",
        CHAT: "기획",
        GUIDE: "생성",
        ANALYSIS: "분석"
    };
    return map[normalized] || humanizeStep(normalized) || String(value);
}

function humanizeKey(key) {
    return String(key)
        .replaceAll("_", " ")
        .replace(/([a-z])([A-Z])/g, "$1 $2")
        .replace(/\s+/g, " ")
        .trim();
}

function humanizeCanonicalSlot(slot) {
    const map = {
        hook_point: "후킹 방향",
        story_direction: "스토리 방향",
        core_message: "핵심 메시지",
        target_reaction: "유도 반응",
        cta_goal: "CTA 목표",
        target_audience: "타겟 시청자",
        target_duration_sec: "목표 길이",
        face_plan: "얼굴 노출 방식",
        upload_platforms: "업로드 플랫폼",
        product_name: "상품 이름",
        shoot_environment: "촬영 환경",
    };
    return map[String(slot || "")] || humanizeKey(slot);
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
        return `${value.length}개 변형`;
    }

    if (typeof value === "object") {
        const count = Array.isArray(value.variants) ? value.variants.length : Array.isArray(value.items) ? value.items.length : 0;
        const selected = value.selectedVariant || value.selected_variant || value.primaryVariant || value.primary_variant;
        const parts = [];
        if (count) {
            parts.push(`${count}개 변형`);
        }
        if (selected) {
            parts.push(`선택 ${compactValue(selected)}`);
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

function buildPlanningOptionDraft(questionTitle, optionLabel) {
    const title = String(questionTitle || "").trim();
    const option = String(optionLabel || "").trim();
    if (!option) {
        return "";
    }

    const slotKey = {
        "후킹 방향": "후킹 방향",
        "스토리 방향": "스토리 방향",
        "핵심 메시지": "핵심 메시지",
        "유도 반응": "원하는 시청자 반응",
        "CTA 목표": "CTA 방향",
        "마지막 행동 유도": "CTA 방향",
        "타겟 시청자": "타겟 시청자",
        "목표 길이": "목표 길이",
        "업로드 플랫폼": "업로드 플랫폼",
        "얼굴 노출 방식": "얼굴 노출 방식",
        "촬영 환경": "촬영 환경",
    };
    const prefix = slotKey[title] || title || "답변";
    return `${prefix}: ${option}`;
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
        "agent-intake-narration": "narrationStyle",
        "agent-intake-shoot-environment": "shootEnvironment",
        "agent-intake-must-include": "mustIncludePhrases",
        "agent-intake-avoid": "avoidPhrases"
    };

    Object.entries(mapping).forEach(([id, key]) => {
        const element = document.querySelector(`#${id}`);
        bindDraftInput(element, ["intake", key]);
    });

    const platformGroup = document.querySelector("#agent-intake-platforms[data-input-kind='chip-group']");
    if (platformGroup && !platformGroup.dataset.bound) {
        platformGroup.dataset.bound = "1";
        const syncPlatforms = () => {
            const selected = Array.from(platformGroup.querySelectorAll("[data-chip-value].is-active"))
                .map((button) => button.getAttribute("data-chip-value"))
                .filter(Boolean);
            updateDraftValue(["intake", "uploadPlatforms"], selected.join(", "));
            renderCurrentPage();
        };
        platformGroup.querySelectorAll("[data-chip-value]").forEach((button) => {
            button.addEventListener("click", () => {
                button.classList.toggle("is-active");
                const isActive = button.classList.contains("is-active");
                button.setAttribute("aria-pressed", isActive ? "true" : "false");
                syncPlatforms();
            });
        });
    }

    bindChoiceChipGroup("#agent-intake-face-exposure", "faceExposurePlan");
    bindChoiceChipGroup("#agent-intake-duration", "targetDurationSec");
    bindChoiceChipGroup("#agent-intake-category", "category", null, { root: "draft" });
}

function bindIntakeMissingFieldChips() {
    const chips = Array.from(document.querySelectorAll("[data-agent-focus-field]"));
    chips.forEach((chip) => {
        if (chip.dataset.agentModernBound) {
            return;
        }
        chip.dataset.agentModernBound = "1";
        chip.addEventListener("click", () => {
            const fieldId = chip.getAttribute("data-agent-focus-field") || "";
            const target = document.getElementById(fieldId);
            if (!target) {
                return;
            }

            const disclosure = target.closest("details");
            if (disclosure) {
                disclosure.open = true;
            }

            const focusTarget = target.matches("input, textarea, select, button")
                ? target
                : target.querySelector("button, input, textarea, select");
            target.classList.add("is-field-highlighted");
            window.setTimeout(() => target.classList.remove("is-field-highlighted"), 900);
            focusTarget?.focus({ preventScroll: true });
            target.scrollIntoView({ behavior: "smooth", block: "center" });
        });
    });
}

function bindChoiceChipGroup(selector, draftKey, afterUpdate, options = {}) {
    const group = document.querySelector(`${selector}[data-input-kind='choice-chips']`);
    if (!group || group.dataset.bound) {
        return;
    }
    group.dataset.bound = "1";
    group.querySelectorAll("[data-chip-value]").forEach((button) => {
        button.addEventListener("click", () => {
            const nextValue = button.getAttribute("data-chip-value") || "";
            updateDraftValue(options.root === "draft" ? draftKey : ["intake", draftKey], nextValue);
            if (typeof afterUpdate === "function") {
                afterUpdate(nextValue);
            }
            renderCurrentPage();
        });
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
    element.addEventListener("change", () => {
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
})();
