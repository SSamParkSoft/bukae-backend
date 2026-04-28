(() => {
let agentTestArtifactPreview = null;
let agentTestLastRenderedPage = null;
let agentTestRenderSequence = 0;
const agentTestPlanningAutoSubmitTimers = new Map();
const agentTestPlanningAutoSubmitQueue = new Map();
const agentTestPlanningPendingSubmits = new Map();
const AGENT_TEST_PLANNING_AUTO_SUBMIT_DELAY_MS = 850;

const {
    AGENT_TEST_PAGE_FLOW,
    AGENT_TEST_SPACE_BACKGROUND_IMAGE,
    URL_HERO_BACKGROUND_IMAGE,
    ANALYSIS_PAGE_BACKGROUND_IMAGE,
    AGENT_TEST_LOGO_IMAGE,
    AGENT_TEST_ICON_IMAGES,
    AGENT_TEST_PAGE_META,
    REFERENCE_DIMENSION_LABELS,
    CATEGORY_LABELS,
    CATEGORY_OPTIONS,
    SUPPORTED_INTAKE_CATEGORIES,
    FACE_EXPOSURE_OPTIONS,
    DURATION_BUCKET_OPTIONS,
    PLATFORM_OPTIONS,
    AGENT_TEST_STEP_SEQUENCE
} = window.AgentTestConfig || {};

const {
    buildAgentIcon,
    buildAgentBrand,
    buildAgentProfile,
    buildPresetChoiceIcon,
    buildGuardExperiencePage,
    buildExperienceHeader,
    buildExperienceSidebarSections,
    buildExperienceRailNav,
    buildExperienceSidebar,
    buildExperienceNextLink,
    buildExperienceNextButton
} = window.AgentTestViewCommon || {};

window.agentTestModernPageHref = pageHref;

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
    root.innerHTML = buildGuardExperiencePage({
        eyebrow: "테스트 오류",
        title: "테스트 런타임을 불러오지 못했습니다.",
        message: "브라우저에서 실행하는 UI 레이어에서 오류가 발생했습니다. 아래 내용을 확인한 뒤 다시 시도해 주세요.",
        detailHTML: `<pre class="agent-code">${escapeHTML(error?.stack || error?.message || String(error))}</pre>`,
        primaryActionHTML: `<a class="agent-guard-page__button is-primary" href="${escapeAttribute(pageHref("/agent-test.html"))}" data-agent-skip-project-id="true">Hub로 돌아가기</a>`,
        secondaryActionHTML: `<button class="agent-guard-page__button is-secondary" type="button" onclick="window.location.reload()">다시 불러오기</button>`
    });
}

window.agentTestModernRenderFatalError = renderFatalError;

function renderMissingProjectPage(message) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const page = currentPageName();
    document.body.dataset.agentPage = page;
    document.title = "BUKAE AGENT";
    root.innerHTML = buildGuardExperiencePage({
        eyebrow: "프로젝트 필요",
        title: "먼저 프로젝트를 생성해야 합니다.",
        message,
        statusLabel: "프로젝트 없음",
        primaryActionHTML: `<a class="agent-guard-page__button is-primary" href="${escapeAttribute(pageHref("/agent-test.html"))}" data-agent-skip-project-id="true">프로젝트 생성하러 가기</a>`,
        secondaryActionHTML: `<a class="agent-guard-page__button is-secondary" href="${escapeAttribute(pageHref("/agent-test-url.html"))}" data-agent-skip-project-id="true">URL 입력 화면 보기</a>`
    });
}

window.agentTestModernRenderMissingProjectPage = renderMissingProjectPage;

function getProjectContinuationHref() {
    const step = String(state.project?.currentStep || "PROJECT_CREATED");
    if (["PROJECT_CREATED", "BENCHMARK_INPUT"].includes(step)) {
        return pageHref("/agent-test-url.html");
    }
    if (["BENCHMARK_ANALYSIS"].includes(step)) {
        return pageHref("/agent-test-analysis.html");
    }
    if (["INTAKE_FORM"].includes(step)) {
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

    root.innerHTML = buildHubExperiencePage(currentStep);

    bindHubPage(initial);
}

window.agentTestModernRenderHubPage = renderHubPage;

function buildHubExperiencePage(currentStep) {
    const googleLoginHref = buildGoogleLoginHref();
    const hasProject = Boolean(state.projectId && state.project);
    const hasJwtToken = Boolean(state.draft.jwtToken);
    const nextHref = getProjectContinuationHref();
    const projectStatus = hasProject
        ? `${state.project?.title || shortId(state.projectId)} · ${humanizeStep(currentStep)}`
        : "new project seed";
    const odysseyLines = [
        state.draft.jwtToken ? "authenticated creative session" : "login required",
        projectStatus,
        hasProject ? state.projectId : "project will start after creation",
        "reference URL input",
        "hook alignment",
        "structure trace",
        "planning preset",
        "AI planning interview",
        "shooting guide",
        "caption script",
        "audio script",
        "final generation"
    ];

    return window.AgentTestStartPages.buildHubExperiencePage({
        currentStep,
        googleLoginHref,
        hasProject,
        hasJwtToken,
        nextHref,
        odysseyLines,
        loadingBannerHTML: state.loading?.active ? `<div class="agent-url-hero-main__banner">${buildLoadingBanner(state.loading.message, { polling: false })}</div>` : "",
        errorBannerHTML: state.error ? `<div class="agent-url-hero-main__banner">${buildErrorBanner(state.error)}</div>` : "",
        backgroundFailureBannerHTML: state.backgroundFailure ? `<div class="agent-url-hero-main__banner">${buildFailurePanel(state.backgroundFailure, { compact: true })}</div>` : "",
        processModalHTML: buildProcessModal("hub", currentStep, AGENT_TEST_PAGE_META.hub.footer)
    });
}

function buildGoogleLoginHref() {
    const redirectUrl = new URL(window.location.href);
    redirectUrl.searchParams.delete("accessToken");
    const relativeRedirect =
        `${redirectUrl.pathname}${redirectUrl.search}${redirectUrl.hash}` || "/agent-test.html";
    return `/oauth2/authorization/google?redirect_uri=${encodeURIComponent(relativeRedirect)}`;
}

function renderUrlPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const sourceValue = state.draft.sourceUrl || project?.benchmarkUrl || "";
    const resolvedLoadingMessage = state.loading?.active
        ? state.loading.message
        : state.runtimeStatus?.pollingActive
            ? state.runtimeStatus.processingLabel
            : "";
    const odysseyLines = [
        project?.title || "reference log",
        sourceValue || "YouTube, Instagram, TikTok",
        state.projectId || "project seed",
        project?.status || "PROJECT_CREATED",
        state.benchmark?.submission?.benchmarkSubmissionId || "benchmark queue",
        state.benchmark?.analysis?.analysisStatus || "analysis standby",
        "hook alignment",
        "structure trace",
        "subtitle rhythm",
        "proof capture",
        "narration tone",
        "cta direction"
    ];

    root.innerHTML = window.AgentTestStartPages.buildUrlExperiencePage({
        sourceValue,
        odysseyLines,
        loadingBannerHTML: resolvedLoadingMessage ? `<div class="agent-url-hero-main__banner">${buildLoadingBanner(resolvedLoadingMessage, { polling: !state.loading?.active })}</div>` : "",
        errorBannerHTML: state.error ? `<div class="agent-url-hero-main__banner">${buildErrorBanner(state.error)}</div>` : "",
        backgroundFailureBannerHTML: state.backgroundFailure ? `<div class="agent-url-hero-main__banner">${buildFailurePanel(state.backgroundFailure, { compact: true })}</div>` : ""
    });

    bindUrlForm(initial);
}

window.agentTestModernRenderUrlPage = renderUrlPage;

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

    if (!processing && normalizedTabs) {
        root.innerHTML = buildAnalysisExperiencePage({
            benchmark,
            submission,
            analysisFailure,
            currentStep
        });
        bindAnalysisForms(initial);
        return;
    }

    root.innerHTML = buildAnalysisLoadingExperiencePage({
        benchmark,
        submission,
        analysisFailure,
        currentStep,
        processing
    });

    bindAnalysisForms(initial);
}

window.agentTestModernRenderAnalysisPage = renderAnalysisPage;

function buildAnalysisExperiencePage({ benchmark, submission, analysisFailure, currentStep }) {
    const tabs = getNormalizedAnalysisTabs(benchmark) || {};
    const source = tabs.source || {};
    const metadata = source.metadata || {};
    const intakeHref = `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const urlHref = `/agent-test-url.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const previewImage = tabs.thumbnail?.imageUrl
        || source.video?.poster_url
        || source.video?.posterUrl
        || "";
    const referenceUrl = submission?.normalizedSourceUrl || submission?.sourceUrl || metadata.title || "레퍼런스 URL 준비 중";

    return window.AgentTestAnalysisPage.buildAnalysisExperiencePage({
        intakeHref,
        urlHref,
        previewImage,
        referenceUrl,
        analysisFailureHTML: analysisFailure ? `<div class="agent-analysis-experience-banner">${buildFailurePanel(analysisFailure, { title: "분석 처리 중 오류가 발생했습니다." })}</div>` : "",
        tabsHTML: buildAnalysisExperienceTabs(benchmark, submission, currentStep)
    });
}

function buildAnalysisLoadingExperiencePage({ benchmark, submission, analysisFailure, currentStep, processing }) {
    const urlHref = `/agent-test-url.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const referenceUrl = submission?.normalizedSourceUrl
        || submission?.sourceUrl
        || state.draft.sourceUrl
        || state.project?.benchmarkUrl
        || "레퍼런스 URL 분석 대기 중";
    const statusLabel = processing
        ? "AI가 레퍼런스 영상을 분석하는 중입니다"
        : "분석 결과 화면을 정리하는 중입니다";
    const timing = buildBenchmarkAnalysisTiming(submission, benchmark, processing);

    return window.AgentTestAnalysisPage.buildAnalysisLoadingExperiencePage({
        urlHref,
        referenceUrl,
        statusLabel,
        currentStepLabel: humanizeStep(currentStep || "BENCHMARK_ANALYSIS"),
        etaLabel: timing.etaLabel,
        elapsedLabel: timing.elapsedLabel,
        stageDetailLabel: timing.stageDetailLabel,
        queueHintLabel: timing.queueHintLabel,
        analysisFailureHTML: analysisFailure ? `<div class="agent-analysis-experience-banner">${buildFailurePanel(analysisFailure, { title: "분석 처리 중 오류가 발생했습니다." })}</div>` : "",
        loadingSkeletonHTML: buildAnalysisLoadingSkeleton()
    });
}

function buildBenchmarkAnalysisTiming(submission = {}, benchmark = {}, processing = false) {
    const submittedAt = parseDateMillis(submission?.submittedAt)
        || parseDateMillis(benchmark?.submittedAt)
        || parseDateMillis(state.loading?.startedAt);
    const elapsedSec = submittedAt ? Math.max(0, Math.floor((Date.now() - submittedAt) / 1000)) : 0;
    const elapsedLabel = elapsedSec > 0 ? formatDurationLabel(elapsedSec) : "방금 시작됨";
    const estimateRange = estimateBenchmarkDurationRange(submission, benchmark);
    const etaLabel = elapsedSec > 0
        ? `${estimateRange.label} · ${formatEtaRemainder(elapsedSec, estimateRange.highSec)}`
        : estimateRange.label;
    const stageDetailLabel = resolveBenchmarkStageDetail(elapsedSec, processing, benchmark);
    const queueHintLabel = elapsedSec >= estimateRange.highSec
        ? "예상보다 오래 걸리고 있습니다. 긴 영상, 다운로드 지연, 분석 큐 대기가 있으면 몇 분 더 걸릴 수 있습니다."
        : "정확한 카운트다운보다 단계 기준으로 안내합니다. 완료되면 자동으로 결과 화면으로 전환됩니다.";
    return {
        etaLabel,
        elapsedLabel,
        stageDetailLabel,
        queueHintLabel
    };
}

function estimateBenchmarkDurationRange(submission = {}, benchmark = {}) {
    const sourceUrl = String(submission?.normalizedSourceUrl || submission?.sourceUrl || state.draft?.sourceUrl || "");
    const platform = String(submission?.platformType || benchmark?.platformType || "").toUpperCase();
    if (sourceUrl.startsWith("fixture://") || platform === "FIXTURE") {
        return { lowSec: 10, highSec: 30, label: "보통 10~30초" };
    }
    return { lowSec: 60, highSec: 180, label: "보통 1~3분" };
}

function resolveBenchmarkStageDetail(elapsedSec, processing, benchmark = {}) {
    const status = String(benchmark?.analysisStatus || "").toUpperCase();
    if (!processing && status && status !== "PENDING") {
        return "분석 결과 화면을 구성하는 중";
    }
    if (elapsedSec < 20) {
        return "영상 URL과 원본 메타데이터를 확인하는 중";
    }
    if (elapsedSec < 70) {
        return "프레임, 장면 전환, 화면 구성을 추출하는 중";
    }
    if (elapsedSec < 140) {
        return "훅, 스토리 구조, 편집 리듬을 분석하는 중";
    }
    return "분석 근거를 정리하고 화면용 리포트로 변환하는 중";
}

function formatEtaRemainder(elapsedSec, highSec) {
    const remainingSec = Math.max(0, highSec - elapsedSec);
    if (remainingSec <= 0) {
        return "마무리 단계일 수 있음";
    }
    return `대략 ${formatDurationLabel(remainingSec)} 이내`;
}

function formatDurationLabel(totalSec) {
    const seconds = Math.max(0, Math.floor(Number(totalSec) || 0));
    const minutes = Math.floor(seconds / 60);
    const remainder = seconds % 60;
    if (minutes <= 0) {
        return `${remainder}초`;
    }
    if (remainder === 0) {
        return `${minutes}분`;
    }
    return `${minutes}분 ${remainder}초`;
}

function parseDateMillis(value) {
    if (!value) {
        return 0;
    }
    const millis = Date.parse(value);
    return Number.isFinite(millis) ? millis : 0;
}

function buildAnalysisLoadingSkeleton() {
    return window.AgentTestAnalysisPage.buildAnalysisLoadingSkeleton();
}

function buildAnalysisExperienceTabs(benchmark, submission, currentStep) {
    const tabs = getNormalizedAnalysisTabs(benchmark) || {};
    const sourceMetadata = tabs.source?.metadata || {};
    return window.AgentTestAnalysisTabs.buildAnalysisExperienceTabs({
        tabs,
        benchmark,
        submission,
        currentStep,
        sourceMetadata,
        sceneCount: getBenchmarkScenes(benchmark).length,
        sceneRows: getStructureAnalysisSceneRows(benchmark)
    });
}

function resolveIntakePresetKey(selectedCategory) {
    return state.draft?.intake?.categoryPreset
        || CATEGORY_PRESET_BY_BACKEND[selectedCategory]
        || "PRODUCT_PROMOTION";
}

function isIntakePresetReady(intake, selectedCategory) {
    if (!selectedCategory) {
        return false;
    }
    if (!String(intake.faceExposurePlan || "").trim()) {
        return false;
    }
    if (String(intake.faceExposurePlan || "").trim() === "custom" && !String(intake.faceExposureCustom || "").trim()) {
        return false;
    }
    if (!String(intake.targetDurationSec || "").trim()) {
        return false;
    }
    if (intake.shootPlanned && !String(intake.shootEnvironment || "").trim()) {
        return false;
    }
    if (!String(intake.coreMaterial || "").trim()) {
        return false;
    }
    if (String(intake.categoryPreset || "").trim() === "CUSTOM" && !String(intake.categoryCustom || "").trim()) {
        return false;
    }
    return true;
}

function renderIntakePage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    if (!state.projectId) {
        renderMissingProjectPage("기획 프리세팅을 입력하려면 먼저 project를 생성해야 합니다.");
        return;
    }

    const currentStep = state.project?.currentStep || "INTAKE_FORM";
    const selectedCategory = state.project?.category || state.draft.category || DEFAULT_CATEGORY;
    const intake = state.draft.intake || {};
    const selectedPresetKey = intake.categoryPreset || "";
    const intakeFailure = resolvePageFailure("intake");
    const readyToSubmit = isIntakePresetReady({ ...intake, categoryPreset: selectedPresetKey }, selectedCategory);
    const resolvedLoadingMessage = state.loading?.active
        ? state.loading.message
        : state.runtimeStatus?.pollingActive
            ? state.runtimeStatus.processingLabel
            : "";

    const sidebarSections = [
        {
            label: "Layer I",
            steps: [
                { number: 1, title: "AI 분석", active: false },
                { number: 2, title: "기획 프리세팅", active: true }
            ]
        },
        {
            label: "Layer II",
            steps: [
                { number: 3, title: "AI 기획", active: false },
                { number: 4, title: "촬영가이드 & 스크립트", active: false }
            ]
        }
    ];

    root.innerHTML = `
        <div class="agent-intake-preset-page">
            <div class="agent-intake-preset-page__image" aria-hidden="true">
                <img src="${escapeAttribute(ANALYSIS_PAGE_BACKGROUND_IMAGE)}" alt="">
            </div>
            <div class="agent-intake-preset-page__veil" aria-hidden="true"></div>
            ${buildExperienceHeader("agent-intake-preset")}
            ${buildExperienceSidebar("agent-intake-preset", sidebarSections.map((section) => ({
                label: section.label,
                steps: section.steps
            })), pageHref("/agent-test-analysis.html"))}
            <main class="agent-intake-preset-main">
                <div class="agent-intake-preset-main__head">
                    <h1>기획 프리세팅</h1>
                    <p>영상을 기획하기 전에 사전 설정하면, AI가 더 정확한 기획안을 제안해드릴 수 있어요.</p>
                </div>
                <div class="agent-intake-preset-main__divider"></div>
                ${resolvedLoadingMessage ? `<div class="agent-intake-preset-main__banner">${buildLoadingBanner(resolvedLoadingMessage, { polling: !state.loading?.active })}</div>` : ""}
                ${state.error ? `<div class="agent-intake-preset-main__banner">${buildErrorBanner(state.error)}</div>` : ""}
                ${state.backgroundFailure ? `<div class="agent-intake-preset-main__banner">${buildFailurePanel(state.backgroundFailure, { compact: true })}</div>` : ""}
                ${intakeFailure ? `
                    <div class="agent-intake-preset-main__banner">
                        ${buildFailurePanel(intakeFailure, {
                            title: "기획 프리세팅 처리 중 오류가 발생했습니다.",
                            actionName: intakeFailure.retryable ? "intake-submit" : "",
                            actionLabel: "다시 제출"
                        })}
                    </div>
                ` : ""}
                <div class="agent-intake-preset-grid">
                    <section class="agent-intake-preset-card">
                        <div class="agent-intake-preset-card__heading">
                            <span class="agent-intake-preset-card__icon">${buildAgentIcon("source", "agent-intake-preset-card__asset-icon")}</span>
                            <div>
                                <h2>카테고리 설정</h2>
                                <p>어떤 카테고리의 영상을 만들고 싶으신가요?</p>
                            </div>
                        </div>
                        <div class="agent-intake-preset-choice-grid">
                            ${INTAKE_CATEGORY_PRESETS.map((preset) => `
                                <button
                                    type="button"
                                    class="agent-intake-preset-choice ${preset.key === selectedPresetKey ? "is-active" : ""}"
                                    data-intake-category-key="${escapeAttribute(preset.key)}"
                                    aria-pressed="${preset.key === selectedPresetKey ? "true" : "false"}"
                                >
                                    <span class="agent-intake-preset-choice__icon">${buildPresetChoiceIcon(preset.iconName)}</span>
                                    <span class="agent-intake-preset-choice__label">${escapeHTML(preset.label)}</span>
                                </button>
                            `).join("")}
                        </div>
                        ${selectedPresetKey === "CUSTOM" ? `
                            <div class="agent-intake-preset-inline-input">
                                <label for="agent-intake-category-custom">직접 입력</label>
                                <input id="agent-intake-category-custom" class="agent-intake-preset-input" type="text" value="${escapeAttribute(intake.categoryCustom || "")}" placeholder="예: 인터뷰/토크형, 공간 소개형" />
                            </div>
                        ` : ""}
                        <div class="agent-intake-preset-card__divider"></div>
                        <div class="agent-intake-preset-card__heading">
                            <span class="agent-intake-preset-card__icon">${buildAgentIcon("timer", "agent-intake-preset-card__asset-icon")}</span>
                            <div>
                                <h2>목표 영상 길이</h2>
                                <p>최종 영상의 길이를 선택하세요.</p>
                            </div>
                        </div>
                        <label class="agent-intake-preset-select-wrap" for="agent-intake-duration">
                            <select id="agent-intake-duration" class="agent-intake-preset-select">
                                <option value="">길이를 선택하세요</option>
                                ${DURATION_BUCKET_OPTIONS.map((option) => `
                                    <option value="${escapeAttribute(option.value)}" ${String(option.value) === String(intake.targetDurationSec || "") ? "selected" : ""}>
                                        ${escapeHTML(option.value === "15" ? "15초 이내 (릴스 최적)" : option.label)}
                                    </option>
                                `).join("")}
                            </select>
                        </label>
                    </section>
                    <section class="agent-intake-preset-card">
                        <div class="agent-intake-preset-card__heading">
                            <span class="agent-intake-preset-card__icon">${buildAgentIcon("face", "agent-intake-preset-card__asset-icon")}</span>
                            <div>
                                <h2>영상 노출 범위 설정</h2>
                                <p>영상에 노출 범위는 어느정도 되시나요?</p>
                            </div>
                        </div>
                        <div class="agent-intake-preset-choice-grid">
                            ${INTAKE_FACE_EXPOSURE_PRESETS.map((preset) => `
                                <button
                                    type="button"
                                    class="agent-intake-preset-choice ${preset.value === (intake.faceExposurePlan || "") ? "is-active" : ""}"
                                    data-intake-face-value="${escapeAttribute(preset.value)}"
                                    aria-pressed="${preset.value === (intake.faceExposurePlan || "") ? "true" : "false"}"
                                >
                                    <span class="agent-intake-preset-choice__icon">${buildPresetChoiceIcon(preset.iconName)}</span>
                                    <span class="agent-intake-preset-choice__label">${escapeHTML(preset.label)}</span>
                                </button>
                            `).join("")}
                        </div>
                        ${(intake.faceExposurePlan || "") === "custom" ? `
                            <div class="agent-intake-preset-inline-input">
                                <label for="agent-intake-face-exposure-custom">직접 입력</label>
                                <input id="agent-intake-face-exposure-custom" class="agent-intake-preset-input" type="text" value="${escapeAttribute(intake.faceExposureCustom || "")}" placeholder="예: 얼굴은 거의 안 나오고 손 위주로 촬영" />
                            </div>
                        ` : ""}
                        <div class="agent-intake-preset-card__divider"></div>
                        <div class="agent-intake-preset-toggle-row">
                            <div class="agent-intake-preset-card__heading is-compact">
                                <span class="agent-intake-preset-card__icon">${buildAgentIcon("guide", "agent-intake-preset-card__asset-icon")}</span>
                                <div>
                                    <h2>촬영 방식</h2>
                                    <p>직접 콘텐츠 촬영을 하실 예정인가요?</p>
                                </div>
                            </div>
                            <label class="agent-intake-preset-switch">
                                <input id="agent-intake-shoot-planned" type="checkbox" ${intake.shootPlanned ? "checked" : ""} />
                                <span class="agent-intake-preset-switch__track"><span class="agent-intake-preset-switch__thumb"></span></span>
                            </label>
                        </div>
                        ${intake.shootPlanned ? `
                            <div class="agent-intake-preset-conditional">
                                <div class="agent-intake-preset-card__heading is-subordinate">
                                    <span class="agent-intake-preset-card__icon is-ghost">${buildAgentIcon("refresh", "agent-intake-preset-card__asset-icon")}</span>
                                    <div>
                                        <h2>촬영 환경 설정</h2>
                                        <p>어느 환경에서 촬영을 하실 원하시나요?</p>
                                    </div>
                                </div>
                                <label for="agent-intake-shoot-environment" class="agent-intake-preset-textarea-wrap agent-intake-preset-textarea-wrap--compact">
                                    <textarea id="agent-intake-shoot-environment" class="agent-intake-preset-textarea agent-intake-preset-textarea--environment" rows="3" placeholder="예: 매장 내부에서 제품을 들고 촬영, 사무실 책상 위 탑뷰 촬영, 집 거실 셀프캠, 야외 거리 브이로그 톤">${escapeHTML(intake.shootEnvironment || "")}</textarea>
                                </label>
                            </div>
                            <div class="agent-intake-preset-card__divider"></div>
                        ` : `
                        <div class="agent-intake-preset-card__divider"></div>
                        `}
                        <div class="agent-intake-preset-card__heading">
                            <span class="agent-intake-preset-card__icon">${buildAgentIcon("computer", "agent-intake-preset-card__asset-icon")}</span>
                            <div>
                                <h2>영상 소스</h2>
                                <p>영상에 쓰일 핵심 소재는 무엇인가요?</p>
                            </div>
                        </div>
                        <label for="agent-intake-core-material" class="agent-intake-preset-textarea-wrap">
                            <textarea id="agent-intake-core-material" class="agent-intake-preset-textarea" rows="5" placeholder="예: 앱 화면 녹화, 실제 사용 장면, 보유한 사진/영상, 인터뷰 클립, 제품 패키지 컷">${escapeHTML(intake.coreMaterial || "")}</textarea>
                        </label>
                    </section>
                </div>
            </main>
            <aside class="agent-intake-preset-next">
                ${buildExperienceNextButton("agent-intake-preset", "intake-submit", "다음 단계", "", readyToSubmit ? "" : " disabled")}
            </aside>
        </div>
    `;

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
    const workspaceEntered = typeof hasPlanningWorkspaceEntered === "function"
        ? hasPlanningWorkspaceEntered(planning, planning.planningSessionId)
        : false;
    const localWorkspaceTransitionPending = Boolean(
        state.draft.planningWorkspacePending
        && state.draft.committedPlanningSessionId
        && String(state.draft.committedPlanningSessionId) === String(planning.planningSessionId || "")
    );
    const shouldReturnToPt1 = Boolean(
        workspaceEntered
        && hasPlanningPt1QuestionsReady(planning)
        && !localWorkspaceTransitionPending
    );
    const serverWorkspaceReady = Boolean(
        (typeof hasPlanningChatStarted === "function" && hasPlanningChatStarted(planning, planning.planningSessionId))
        || (workspaceEntered && !shouldReturnToPt1 && hasPlanningPt2SurfaceReady(planning))
    );
    const planningMode = String(planning?.planningMode || "").toLowerCase();
    const planningStatus = String(planning?.planningStatus || "").toUpperCase();
    const finalizePending = Boolean(
        planningMode === "finalize"
        && planning?.readyForApproval !== true
        && !["READY_FOR_APPROVAL", "APPROVED", "FAILED", "CANCELLED"].includes(planningStatus)
    );
    const workspacePending = Boolean(
        !shouldReturnToPt1
        &&
        !serverWorkspaceReady
        && (
            workspaceEntered
            || localWorkspaceTransitionPending
        )
    );
    const showWorkspace = Boolean(
        serverWorkspaceReady
        || (
            state.draft.planningWorkspaceReady
            && state.draft.committedPlanningSessionId
            && String(state.draft.committedPlanningSessionId) === String(planning.planningSessionId || "")
        )
    );
    const processing = finalizePending || workspacePending || (!state.planning && (state.project?.status === "PLANNING_IN_PROGRESS" || state.project?.currentStep === "PLANNING"));
    const planningFailure = resolvePageFailure("planning");

    root.innerHTML = window.AgentTestChatPage.buildPlanningExperiencePage({
        planning,
        angles,
        selectedIndex,
        selectedAngle,
        messages,
        brief,
        briefs,
        showWorkspace,
        processing: processing || state.loading?.action === "planning-enter-workspace",
        processingTitle: resolvePlanningProcessingTitle({ workspacePending, planning }),
        processingDescription: resolvePlanningProcessingDescription({ workspacePending, planning }),
        loadingActive: Boolean(state.loading?.active),
        loadingAction: state.loading?.action || "",
        planningFailureHTML: planningFailure ? `<div class="agent-planning-experience-banner">${buildFailurePanel(planningFailure, { title: "기획 생성 중 오류가 발생했습니다.", actionName: "planning-refresh-options", actionLabel: "기획안 다시 받기" })}</div>` : "",
        intakeHref: `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`,
        guideHref: `/agent-test-guide.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`,
        project: state.project || {},
        draft: state.draft || {},
    });

    bindChatForms(initial);
    scrollPlanningChatToBottom();
}

window.agentTestModernRenderChatPage = renderChatPage;

function resolvePlanningProcessingTitle({ workspacePending = false, planning = {} } = {}) {
    if (state.loading?.action === "planning-finalize" || planning?.planningMode === "finalize") {
        return "최종 기획안 생성 중...";
    }
    if (workspacePending) {
        return "AI 기획 pt.2 준비 중...";
    }
    return state.runtimeStatus?.processingLabel || "AI 기획 상태 확인 중...";
}

function resolvePlanningProcessingDescription({ workspacePending = false, planning = {} } = {}) {
    if (state.loading?.action === "planning-finalize" || planning?.planningMode === "finalize") {
        return "수집된 답변을 바탕으로 최종 기획안과 촬영가이드 생성 준비 정보를 정리하고 있습니다.";
    }
    if (workspacePending) {
        return "PT1 답변을 정리하고 다음 질문 화면을 준비하고 있습니다. 준비되면 자동으로 전환됩니다.";
    }
    return "서버에서 기획 상태를 확인하는 중입니다. 완료되면 화면이 자동으로 갱신됩니다.";
}

function hasPlanningPt2SurfaceReady(planning = {}) {
    if (hasPlanningPt1QuestionsReady(planning)) {
        return false;
    }
    const clarifyingQuestions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    if (clarifyingQuestions.length > 0) {
        return true;
    }
    const surface = planning?.planningSurface || {};
    const artifacts = planning?.planningArtifacts || {};
    const detailGapState = artifacts.detail_gap_state || artifacts.detailGapState || surface.detail_gap_state || surface.detailGapState || {};
    if (detailGapState?.next_question || detailGapState?.nextQuestion) {
        return true;
    }
    return false;
}

function hasPlanningPt1QuestionsReady(planning = {}) {
    const questions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    if (!questions.length) {
        return false;
    }
    const mode = String(planning?.planningMode || "").toLowerCase();
    const artifacts = planning?.planningArtifacts || {};
    const pt1Context = artifacts.pt1_question_context || artifacts.pt1QuestionContext || {};
    return mode === "pt1_fast"
        || String(pt1Context.status || "").toUpperCase() === "WAITING_FOR_USER"
        || String(pt1Context.mode || "").toLowerCase() === "pt1_fast";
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
    const generationStatus = String(guide.generationStatus || "");
    const knownGenerationRequestId = typeof window.agentTestResolveKnownGenerationRequestId === "function"
        ? window.agentTestResolveKnownGenerationRequestId()
        : (state.generation?.generationRequestId || state.project?.activeGenerationRequestId || state.draft?.generationRequestId || null);
    const processingStatuses = new Set(["QUEUED", "PREPARING", "GENERATING_GUIDE", "GENERATING_SCRIPT", "REVIEWING"]);
    const processing = processingStatuses.has(generationStatus)
        || (!knownGenerationRequestId && (state.project?.status === "GENERATION_IN_PROGRESS" || currentStep === "GENERATION"));
    const generationFailure = resolvePageFailure("generation");

    root.innerHTML = window.AgentTestGuidePage.buildGuideExperiencePage({
        guide,
        guidePreview,
        selectedArtifactType,
        artifacts,
        processing,
        generationFailureHTML: generationFailure ? `<div class="agent-guide-experience-banner">${buildFailurePanel(generationFailure, { title: "생성 단계에서 오류가 발생했습니다.", actionName: "generation-refresh", actionLabel: "상태 다시 확인" })}</div>` : "",
        chatHref: `/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`,
        artifactPreview: agentTestArtifactPreview,
        projectId: state.projectId,
    });

    bindGenerationForms(initial);
    bindGuidePreviewDrawer();
    if (typeof window.agentTestEnsureGuideGenerationStarted === "function") {
        window.agentTestEnsureGuideGenerationStarted();
    }
}

window.agentTestModernRenderGuidePage = renderGuidePage;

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
        "analysis-open-intake": "기획 프리세팅으로 이동 중",
        "intake-submit": "기획 설정 제출 중",
        "analysis-refresh": "분석 새로고침 중",
        "planning-submit-message": "메시지 전송 중",
        "planning-refresh-options": "기획안 다시 받는 중",
        "planning-enter-workspace": "기획안 반영 중",
        "planning-open-guide": "촬영가이드로 이동 중",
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
        title: "최종 기획안",
        leadHTML: "planning 결과로 만들어진 최종 기획안을 확인합니다. MVP에서는 별도 사용자 승인 없이 내부 승인됩니다.",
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
            <button class="agent-button agent-button--primary" type="button" data-agent-action="planning-open-guide">촬영가이드로 이동</button>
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

function getStructureAnalysisSceneRows(benchmark) {
    const tabs = getNormalizedAnalysisTabs(benchmark) || {};
    const normalizedScenes = Array.isArray(tabs?.structure?.scenes) ? tabs.structure.scenes : [];
    const pairedScenes = getBenchmarkPairedScenes(benchmark);
    if (!normalizedScenes.length) {
        return pairedScenes;
    }
    return normalizedScenes.map((scene, index) => ({
        scene: {
            ...(pairedScenes[index]?.scene || {}),
            ...scene,
            capture: scene?.capture || pairedScenes[index]?.scene?.capture || {},
        },
        evidence: pairedScenes[index]?.evidence || null,
    }));
}

function buildBenchmarkAnalysisTabsPanel(benchmark, submission) {
    return buildAnalysisExperienceTabs(benchmark, submission, state.project?.currentStep || "BENCHMARK_ANALYSIS");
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
            <span class="agent-chip ${benchmark.readyForIntake ? "is-success" : "is-warning"}">${escapeHTML(benchmark.readyForIntake ? "프리세팅 입력 가능" : "분석 진행 중")}</span>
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
    const hiddenTypes = new Set(["planning_summary", "candidate_angles", "system_summary", "refresh_request", "planning_workspace_entered", "slot_answer"]);
    const filtered = source
        .filter((message) => !hiddenTypes.has(String(message?.messageType || message?.message_type || "").toLowerCase()))
        .sort(comparePlanningMessageCreatedAt);
    return filtered;
}

function comparePlanningMessageCreatedAt(left, right) {
    const leftTime = Date.parse(left?.createdAt || left?.created_at || "");
    const rightTime = Date.parse(right?.createdAt || right?.created_at || "");
    if (Number.isNaN(leftTime) && Number.isNaN(rightTime)) {
        return 0;
    }
    if (Number.isNaN(leftTime)) {
        return 1;
    }
    if (Number.isNaN(rightTime)) {
        return -1;
    }
    return leftTime - rightTime;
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
        planning_workspace_entered: "PT.2 진입",
        planning_summary: "기획 요약",
        candidate_angles: "기획 각도",
        system_summary: "시스템 요약"
    };
    return map[String(type || "message").toLowerCase()] || humanizeKey(type || "message");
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
            <button class="agent-button agent-button--primary" type="button" data-agent-action="analysis-open-intake">기획 프리세팅 입력으로 이동</button>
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
                        sourceUrl
                    }
                });

                updateState((draft) => {
                    draft.draft.projectTitle = project.projectId;
                    draft.benchmark.submission = benchmark;
                });
                await refreshProjectBundle();
                await refreshBenchmarkBundle();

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
            const questionId = card.getAttribute("data-planning-question-id") || "fallback_angle";
            const optionLabel = card.getAttribute("data-planning-option-label") || "";
            updateState((draft) => {
                draft.draft.selectedAngleIndex = index;
                draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
                draft.draft.planningPt1CustomAnswers = draft.draft.planningPt1CustomAnswers || {};
                draft.draft.planningPt1FieldValues = draft.draft.planningPt1FieldValues || {};
                draft.draft.planningPt1Answers[questionId] = optionLabel;
                delete draft.draft.planningPt1CustomAnswers[questionId];
                delete draft.draft.planningPt1FieldValues[questionId];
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
        button.addEventListener("click", async () => {
            const questionId = button.getAttribute("data-planning-question-id") || "";
            const slotKey = button.getAttribute("data-planning-slot-key") || questionId;
            const questionTitle = button.getAttribute("data-planning-question-title") || "";
            const optionId = button.getAttribute("data-planning-option-id") || "";
            const optionLabel = button.getAttribute("data-planning-option-label") || "";
            const optionValue = button.getAttribute("data-planning-option-value") || optionLabel;
            updateState((draft) => {
                draft.draft.planningMessage = buildPlanningOptionDraft(questionTitle, optionLabel);
                draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
                draft.draft.planningPt1CustomAnswers = draft.draft.planningPt1CustomAnswers || {};
                draft.draft.planningPt1FieldValues = draft.draft.planningPt1FieldValues || {};
                if (questionId) {
                    draft.draft.planningPt1Answers[questionId] = optionLabel;
                    delete draft.draft.planningPt1CustomAnswers[questionId];
                    delete draft.draft.planningPt1FieldValues[questionId];
                }
            });
            renderCurrentPage();
            try {
                if (typeof submitPlanningQuestionAnswer === "function") {
                    await submitPlanningQuestionAnswer({
                        questionId,
                        slotKey,
                        questionTitle,
                        optionId,
                        optionLabel,
                        optionValue,
                    });
                }
            } catch (error) {
                console.error(error);
                updateState((draft) => {
                    draft.error = error.message || String(error);
                });
                renderCurrentPage();
            }
        });
    });

    const planningCustomInputs = Array.from(document.querySelectorAll("[data-planning-custom-input]"));
    planningCustomInputs.forEach((input) => {
        if (input.dataset.agentModernBound) {
            return;
        }
        input.dataset.agentModernBound = "1";
        input.addEventListener("input", () => {
            handlePlanningCustomInputChanged(input, { immediate: false });
        });
        input.addEventListener("blur", () => {
            handlePlanningCustomInputChanged(input, { immediate: true });
        });
        input.addEventListener("keydown", (event) => {
            if (event.key !== "Enter") {
                return;
            }
            event.preventDefault();
            handlePlanningCustomInputChanged(input, { immediate: true });
        });
    });

    const planningFormInputs = Array.from(document.querySelectorAll("[data-planning-form-input]"));
    planningFormInputs.forEach((input) => {
        if (input.dataset.agentModernBound) {
            return;
        }
        input.dataset.agentModernBound = "1";
        input.addEventListener("input", () => {
            handlePlanningFormInputChanged(input, { immediate: false });
        });
        input.addEventListener("change", () => {
            handlePlanningFormInputChanged(input, { immediate: false });
        });
        input.addEventListener("blur", () => {
            handlePlanningFormInputChanged(input, { immediate: true });
        });
        input.addEventListener("keydown", (event) => {
            if (event.key !== "Enter" || input.tagName.toLowerCase() === "textarea") {
                return;
            }
            event.preventDefault();
            handlePlanningFormInputChanged(input, { immediate: true });
        });
    });
    refreshPlanningEnterWorkspaceButtonState();
}

function scrollPlanningChatToBottom() {
    const thread = document.querySelector(".agent-planning-chat-thread");
    if (!thread) {
        return;
    }
    window.requestAnimationFrame(() => {
        thread.scrollTop = thread.scrollHeight;
    });
}

function handlePlanningCustomInputChanged(input, { immediate = false } = {}) {
    const questionId = input.getAttribute("data-planning-question-id") || input.getAttribute("data-planning-custom-input") || "";
    const slotKey = input.getAttribute("data-planning-slot-key") || questionId;
    const questionTitle = input.getAttribute("data-planning-question-title") || "";
    const customValue = String(input.value || "").trim();
    applyPlanningPt1DraftAnswer(questionId, questionTitle, customValue, {
        customValue,
        fieldValues: null
    });
    if (!customValue) {
        clearPlanningAutoSubmitTimer(`custom:${questionId}`);
        return;
    }
    schedulePlanningAutoSubmit(`custom:${questionId}`, {
        questionId,
        slotKey,
        questionTitle,
        optionId: "custom",
        optionLabel: customValue,
        optionValue: customValue,
        customValue,
    }, immediate);
}

function handlePlanningFormInputChanged(input, { immediate = false } = {}) {
    const container = input.closest(".agent-planning-bridge-form");
    if (!container) {
        return;
    }
    const questionId = container.getAttribute("data-planning-question-id") || "";
    const slotKey = container.getAttribute("data-planning-slot-key") || questionId;
    const questionTitle = container.getAttribute("data-planning-question-title") || "";
    const inputs = Array.from(container.querySelectorAll("[data-planning-form-input]"));
    const fieldValues = {};
    let hasMissingRequired = false;
    inputs.forEach((fieldInput) => {
        const fieldKey = fieldInput.getAttribute("data-planning-field-key") || "";
        const value = String(fieldInput.value || "").trim();
        if (fieldKey) {
            fieldValues[fieldKey] = value;
        }
        if (!value && fieldInput.getAttribute("data-planning-field-required") === "true") {
            hasMissingRequired = true;
        }
    });
    const customValue = buildPlanningFormAnswerSummary(inputs, fieldValues);
    applyPlanningPt1DraftAnswer(questionId, questionTitle, customValue, {
        customValue: "",
        fieldValues
    });
    if (!customValue || hasMissingRequired) {
        clearPlanningAutoSubmitTimer(`form:${questionId}`);
        return;
    }
    schedulePlanningAutoSubmit(`form:${questionId}`, {
        questionId,
        slotKey,
        questionTitle,
        answerType: "form",
        fieldValues,
        customValue,
    }, immediate);
}

function applyPlanningPt1DraftAnswer(questionId, questionTitle, answerText, { customValue = null, fieldValues = undefined } = {}) {
    updateState((draft) => {
        draft.draft.planningMessage = answerText ? buildPlanningOptionDraft(questionTitle, answerText) : "";
        draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
        draft.draft.planningPt1CustomAnswers = draft.draft.planningPt1CustomAnswers || {};
        draft.draft.planningPt1FieldValues = draft.draft.planningPt1FieldValues || {};
        if (questionId) {
            if (answerText) {
                draft.draft.planningPt1Answers[questionId] = answerText;
            } else {
                delete draft.draft.planningPt1Answers[questionId];
            }
            if (customValue !== null) {
                if (customValue) {
                    draft.draft.planningPt1CustomAnswers[questionId] = customValue;
                } else {
                    delete draft.draft.planningPt1CustomAnswers[questionId];
                }
            }
            if (fieldValues !== undefined) {
                const normalizedFieldValues = Object.fromEntries(
                    Object.entries(fieldValues || {}).map(([key, value]) => [key, String(value || "")])
                );
                if (Object.values(normalizedFieldValues).some((value) => value.trim())) {
                    draft.draft.planningPt1FieldValues[questionId] = normalizedFieldValues;
                } else {
                    delete draft.draft.planningPt1FieldValues[questionId];
                }
            }
        }
    });
    refreshPlanningEnterWorkspaceButtonState();
}

function refreshPlanningEnterWorkspaceButtonState() {
    const button = document.querySelector("[data-agent-action=\"planning-enter-workspace\"]");
    const finalizeButton = document.querySelector("[data-agent-action=\"planning-finalize\"]");
    const chatPage = window.AgentTestChatPage || {};
    if (finalizeButton) {
        finalizeButton.disabled = Boolean(state.loading?.active) || hasPendingPlanningStepWork();
    }
    if (!button || typeof chatPage.buildPlanningBridgeQuestions !== "function" || typeof chatPage.getPlanningPt1CanProceed !== "function") {
        return;
    }
    const questions = chatPage.buildPlanningBridgeQuestions(state.planning || {}, state.draft || {});
    const canProceed = chatPage.getPlanningPt1CanProceed(state.planning || {}, questions, state.draft || {});
    button.disabled = !canProceed || Boolean(state.loading?.active) || hasPendingPlanningStepWork();
}

function schedulePlanningAutoSubmit(key, answer, immediate = false) {
    const normalizedKey = String(key || answer?.questionId || "planning-answer");
    const signature = JSON.stringify({
        questionId: answer?.questionId || "",
        slotKey: answer?.slotKey || "",
        optionId: answer?.optionId || "",
        optionLabel: answer?.optionLabel || "",
        optionValue: answer?.optionValue || "",
        customValue: answer?.customValue || "",
        answerType: answer?.answerType || "",
        fieldValues: answer?.fieldValues || null,
    });
    if (agentTestPlanningAutoSubmitTimers.get(`${normalizedKey}:last`) === signature) {
        clearPlanningAutoSubmitTimer(normalizedKey);
        return;
    }
    clearPlanningAutoSubmitTimer(normalizedKey);
    agentTestPlanningAutoSubmitQueue.set(normalizedKey, { answer, signature });
    refreshPlanningEnterWorkspaceButtonState();
    if (immediate) {
        runPlanningAutoSubmit(normalizedKey, answer, signature).catch(() => null);
        return;
    }
    agentTestPlanningAutoSubmitTimers.set(
        normalizedKey,
        window.setTimeout(() => {
            runPlanningAutoSubmit(normalizedKey, answer, signature).catch(() => null);
        }, AGENT_TEST_PLANNING_AUTO_SUBMIT_DELAY_MS)
    );
}

function clearPlanningAutoSubmitTimer(key) {
    const normalizedKey = String(key || "");
    const timer = agentTestPlanningAutoSubmitTimers.get(normalizedKey);
    if (timer) {
        window.clearTimeout(timer);
        agentTestPlanningAutoSubmitTimers.delete(normalizedKey);
    }
    agentTestPlanningAutoSubmitQueue.delete(normalizedKey);
}

function runPlanningAutoSubmit(key, answer, signature) {
    const normalizedKey = String(key || answer?.questionId || "planning-answer");
    const queued = agentTestPlanningAutoSubmitQueue.get(normalizedKey);
    if (queued && queued.signature !== signature) {
        return Promise.resolve();
    }
    agentTestPlanningAutoSubmitTimers.delete(normalizedKey);
    agentTestPlanningAutoSubmitQueue.delete(normalizedKey);
    if (agentTestPlanningAutoSubmitTimers.get(`${normalizedKey}:last`) === signature) {
        refreshPlanningEnterWorkspaceButtonState();
        return Promise.resolve();
    }
    agentTestPlanningAutoSubmitTimers.set(`${normalizedKey}:last`, signature);
    const pending = (async () => {
        try {
            if (typeof submitPlanningQuestionAnswer === "function") {
                await submitPlanningQuestionAnswer(answer);
            }
        } catch (error) {
            console.error(error);
            agentTestPlanningAutoSubmitTimers.delete(`${normalizedKey}:last`);
            updateState((draft) => {
                draft.error = error.message || String(error);
            });
            renderCurrentPage();
            throw error;
        } finally {
            agentTestPlanningPendingSubmits.delete(normalizedKey);
            refreshPlanningEnterWorkspaceButtonState();
        }
    })();
    agentTestPlanningPendingSubmits.set(normalizedKey, pending);
    refreshPlanningEnterWorkspaceButtonState();
    return pending;
}

function hasPendingPlanningStepWork() {
    return agentTestPlanningAutoSubmitQueue.size > 0 || agentTestPlanningPendingSubmits.size > 0;
}

async function flushPlanningAutoSubmits() {
    const queued = Array.from(agentTestPlanningAutoSubmitQueue.entries());
    queued.forEach(([key, item]) => {
        const timer = agentTestPlanningAutoSubmitTimers.get(key);
        if (timer) {
            window.clearTimeout(timer);
            agentTestPlanningAutoSubmitTimers.delete(key);
        }
        runPlanningAutoSubmit(key, item.answer, item.signature);
    });
    if (agentTestPlanningPendingSubmits.size) {
        await Promise.all(Array.from(agentTestPlanningPendingSubmits.values()));
    }
}

window.agentTestFlushPlanningAutoSubmits = flushPlanningAutoSubmits;
window.agentTestHasPendingPlanningStepWork = hasPendingPlanningStepWork;

function buildPlanningFormAnswerSummary(inputs, fieldValues) {
    const labelsByKey = {};
    (Array.isArray(inputs) ? inputs : []).forEach((input) => {
        const key = input.getAttribute("data-planning-field-key") || "";
        const label = input.getAttribute("data-planning-field-label") || key;
        if (key) {
            labelsByKey[key] = label;
        }
    });
    return Object.entries(fieldValues || {})
        .map(([key, value]) => {
            const text = String(value || "").trim();
            return text ? `${labelsByKey[key] || key}: ${text}` : "";
        })
        .filter(Boolean)
        .join(" / ");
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

        const generationRequestId = typeof window.agentTestResolveKnownGenerationRequestId === "function"
            ? window.agentTestResolveKnownGenerationRequestId()
            : (state.generation?.generationRequestId || state.project?.activeGenerationRequestId || state.draft?.generationRequestId || null);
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

function compactNumber(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) {
        return "분석 대기";
    }
    if (Math.abs(number) >= 1_000_000) {
        return `${(number / 1_000_000).toFixed(1).replace(/\.0$/, "")}M`;
    }
    if (Math.abs(number) >= 1_000) {
        return `${(number / 1_000).toFixed(1).replace(/\.0$/, "")}K`;
    }
    return String(number);
}

function pageHref(path) {
    const url = new URL(path, window.location.origin);
    if (url.pathname === "/agent-test.html") {
        url.pathname = "/";
    }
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
        INTAKE_READY: "추가 정보 준비됨",
        PLANNING_READY: "기획 준비됨",
        PLANNING_IN_PROGRESS: "기획 중",
        BRIEF_REVIEW_READY: "최종 기획안 준비됨",
        BRIEF_APPROVED: "최종 기획안 확정됨",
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
        INTAKE_FORM: "기획 설정",
        PLANNING: "기획",
        BRIEF_REVIEW: "내부 기획 확정",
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
    bindIntakeDraftInput("#agent-intake-category-custom", ["intake", "categoryCustom"]);
    bindIntakeDraftInput("#agent-intake-face-exposure-custom", ["intake", "faceExposureCustom"]);
    bindIntakeDraftInput("#agent-intake-duration", ["intake", "targetDurationSec"]);
    bindIntakeDraftInput("#agent-intake-shoot-environment", ["intake", "shootEnvironment"]);
    bindIntakeDraftInput("#agent-intake-core-material", ["intake", "coreMaterial"]);

    const shootPlannedToggle = document.querySelector("#agent-intake-shoot-planned");
    if (shootPlannedToggle && !shootPlannedToggle.dataset.bound) {
        shootPlannedToggle.dataset.bound = "1";
        shootPlannedToggle.checked = !!state.draft?.intake?.shootPlanned;
        shootPlannedToggle.addEventListener("change", () => {
            updateState((draft) => {
                draft.draft.intake.shootPlanned = !!shootPlannedToggle.checked;
                if (!shootPlannedToggle.checked) {
                    draft.draft.intake.shootEnvironment = "";
                }
            });
            renderCurrentPage();
        });
    }

    document.querySelectorAll("[data-intake-category-key]").forEach((button) => {
        if (button.dataset.bound) {
            return;
        }
        button.dataset.bound = "1";
        button.addEventListener("click", () => {
            const presetKey = button.getAttribute("data-intake-category-key") || "PRODUCT_PROMOTION";
            const preset = INTAKE_CATEGORY_PRESET_MAP[presetKey] || INTAKE_CATEGORY_PRESET_MAP.PRODUCT_PROMOTION;
            updateState((draft) => {
                draft.draft.category = preset.backendCategory;
                draft.draft.intake.categoryPreset = preset.key;
                if (preset.key !== "CUSTOM") {
                    draft.draft.intake.categoryCustom = "";
                }
            });
            renderCurrentPage();
        });
    });

    document.querySelectorAll("[data-intake-face-value]").forEach((button) => {
        if (button.dataset.bound) {
            return;
        }
        button.dataset.bound = "1";
        button.addEventListener("click", () => {
            const value = button.getAttribute("data-intake-face-value") || "";
            updateState((draft) => {
                draft.draft.intake.faceExposurePlan = value;
                if (value !== "custom") {
                    draft.draft.intake.faceExposureCustom = "";
                }
            });
            renderCurrentPage();
        });
    });
}

function bindIntakeDraftInput(selector, path) {
    const element = document.querySelector(selector);
    bindDraftInput(element, path);
    if (!element || element.dataset.intakeReadinessBound) {
        return;
    }
    element.dataset.intakeReadinessBound = "1";
    const refresh = () => {
        window.requestAnimationFrame(refreshIntakePresetNextState);
    };
    element.addEventListener("input", refresh);
    element.addEventListener("change", refresh);
}

function refreshIntakePresetNextState() {
    const intake = state.draft?.intake || {};
    const selectedCategory = state.project?.category || state.draft.category || DEFAULT_CATEGORY;
    const selectedPresetKey = intake.categoryPreset || "";
    const readyToSubmit = isIntakePresetReady({ ...intake, categoryPreset: selectedPresetKey }, selectedCategory);
    document.querySelectorAll("[data-agent-action='intake-submit']").forEach((button) => {
        button.disabled = !readyToSubmit;
        button.toggleAttribute("disabled", !readyToSubmit);
        button.setAttribute("aria-disabled", readyToSubmit ? "false" : "true");
    });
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
