document.documentElement.classList.add("js");

const API_PREFIX = "/api/v1";
const STORAGE_KEY = "bukae.agent-test.runtime.v1";
const DEFAULT_CATEGORY = "PRODUCT_PROMOTION";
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
    "ENTERTAINMENT",
];
const INTAKE_CATEGORY_PRESETS = [
    { key: "PRODUCT_PROMOTION", backendCategory: "PRODUCT_PROMOTION", label: "상품 홍보형", iconName: "audio" },
    { key: "INFORMATION", backendCategory: "INFORMATION_TUTORIAL", label: "정보 전달형", iconName: "report" },
    { key: "REVIEW", backendCategory: "REVIEW", label: "후기/리뷰형", iconName: "subtitle" },
    { key: "VLOG", backendCategory: "DAILY_VLOG", label: "브이로그형", iconName: "visual" },
    { key: "SELF_NARRATIVE", backendCategory: "PERSONAL_BRANDING", label: "자기서사형", iconName: "nearMe" },
    { key: "CHALLENGE_MEME", backendCategory: "ENTERTAINMENT", label: "챌린지/밈 활용형", iconName: "smiley" },
    { key: "INTERVIEW_TALK", backendCategory: "PERSONAL_BRANDING", label: "인터뷰/토크형", iconName: "planning" },
    { key: "TUTORIAL", backendCategory: "INFORMATION_TUTORIAL", label: "튜토리얼형", iconName: "education" },
    { key: "CUSTOM", backendCategory: "PERSONAL_BRANDING", label: "직접 입력", iconName: "preset" }
];
const INTAKE_CATEGORY_PRESET_MAP = Object.fromEntries(
    INTAKE_CATEGORY_PRESETS.map((preset) => [preset.key, preset])
);
const CATEGORY_PRESET_BY_BACKEND = {
    PRODUCT_PROMOTION: "PRODUCT_PROMOTION",
    INFORMATION_TUTORIAL: "INFORMATION",
    REVIEW: "REVIEW",
    DAILY_VLOG: "VLOG",
    PERSONAL_BRANDING: "SELF_NARRATIVE",
    EVENT_PROMOTION: "PRODUCT_PROMOTION",
    ENTERTAINMENT: "CHALLENGE_MEME"
};
const FACE_EXPOSURE_OPTIONS = [
    { value: "face-cam", label: "얼굴 포함 직접 출연" },
    { value: "part-shot", label: "손/신체 일부만 등장" },
    { value: "voiceover", label: "목소리만" },
    { value: "no-face", label: "화면 녹화/자료 위주" }
];
const INTAKE_FACE_EXPOSURE_PRESETS = [
    { value: "face-cam", label: "얼굴 포함 직접 출연", iconName: "confirm" },
    { value: "part-shot", label: "손/신체 일부 출연", iconName: "hand" },
    { value: "voiceover", label: "보이스만", iconName: "preset" },
    { value: "custom", label: "직접 입력", iconName: "preset" }
];
const DURATION_BUCKET_OPTIONS = [
    { value: "15", label: "15초 이내" },
    { value: "30", label: "15~30초" },
    { value: "45", label: "30~45초" },
    { value: "60", label: "45~60초" }
];
const PLATFORM_OPTIONS = [
    { value: "YOUTUBE", label: "유튜브" },
    { value: "INSTAGRAM", label: "인스타" },
    { value: "TIKTOK", label: "틱톡" }
];
const PAGE_POLL_INTERVAL_MS = 6000;
const ANALYSIS_PROJECT_SYNC_EVERY_POLLS = 3;
const ARTIFACT_TYPES = [
    "GUIDE_JSON",
    "SCRIPT_MD",
    "SUBTITLE_PLAN_JSON",
    "SHOTLIST_JSON",
    "VARIANT_BUNDLE_JSON"
];

const DEFAULT_STATE = {
    projectId: null,
    project: null,
    timeline: [],
    benchmark: {
        submission: null,
        analysis: null
    },
    planning: null,
    briefs: [],
    briefDetail: null,
    generation: null,
    storageAssets: null,
    storageAssetDeletionResult: null,
    draft: {
        projectTitle: "",
        projectMemo: "",
        jwtToken: "",
        sourceUrl: "",
        category: DEFAULT_CATEGORY,
        intake: defaultIntakeDraft(),
        planningMessage: "",
        planningMessageType: "free_text",
        planningRefreshMode: "more_options",
        planningPt1Answers: {},
        planningPt1CustomAnswers: {},
        planningPt1FieldValues: {},
        selectedAngleIndex: 0,
        planningWorkspacePending: false,
        planningWorkspaceReady: false,
        committedPlanningAngleId: "",
        committedPlanningSessionId: "",
        briefRevisionNote: "",
        generationMode: "single",
        variantCount: "1",
        generationBriefVersionId: ""
    },
    loading: defaultLoadingState(),
    runtimeStatus: defaultRuntimeStatus(),
    backgroundFailure: null,
    error: null
};

let state = loadState();
let activePoller = null;
let activePollTick = 0;
let processModalLastFocus = null;
let lastAgentFlowTraceSignature = "";
let guideAutoGenerationStarted = false;
let planningAutoFinalizeSessionId = "";

window.addEventListener("DOMContentLoaded", () => {
    boot().catch((error) => {
        console.error(error);
        renderRuntimeFatalError(error);
    });
});

window.addEventListener("beforeunload", () => {
    saveState(state);
});

async function boot() {
    wireNavigation();
    hydrateProjectIdFromLocation();
    hydrateAuthFromLocation();
    document.body.classList.add("is-ready");

    if (state.projectId) {
        await refreshHubBundle();
    }

    renderRuntimePage(true);
    startPagePolling();
}

function currentPageName() {
    const declaredPage = document.body?.dataset?.agentPage || document.getElementById("agent-test-root")?.dataset?.agentPage;
    if (declaredPage) {
        return declaredPage;
    }
    const path = window.location.pathname;
    if (path === "/" || path.endsWith("/index.html")) return "hub";
    if (path.endsWith("agent-test.html")) return "hub";
    if (path.endsWith("agent-test-url.html")) return "url";
    if (path.endsWith("agent-test-analysis.html")) return "analysis";
    if (path.endsWith("agent-test-intake.html")) return "intake";
    if (path.endsWith("agent-test-chat.html")) return "chat";
    if (path.endsWith("agent-test-guide.html")) return "guide";
    return "unknown";
}

function isPage(name) {
    return currentPageName() === name;
}

function loadState() {
    try {
        const raw = window.sessionStorage.getItem(STORAGE_KEY);
        if (!raw) {
            return cloneState(DEFAULT_STATE);
        }
        const parsed = JSON.parse(raw);
        return normalizeState(parsed);
    } catch (error) {
        return cloneState(DEFAULT_STATE);
    }
}

function saveState(nextState) {
    state = normalizeState(nextState);
    try {
        window.sessionStorage.setItem(STORAGE_KEY, JSON.stringify(state));
    } catch (error) {
        // Session storage may be unavailable in preview contexts.
    }
}

function updateState(updater) {
    const draft = cloneState(state);
    updater(draft);
    saveState(draft);
    return state;
}

function setLoadingState(isLoading, message = "", options = {}) {
    updateState((draft) => {
        if (!isLoading) {
            draft.loading = defaultLoadingState();
            return;
        }
        draft.loading = {
            active: true,
            action: typeof options.action === "string" ? options.action : "",
            scope: typeof options.scope === "string" ? options.scope : currentPageName(),
            message: String(message || "요청을 처리하는 중입니다."),
            startedAt: new Date().toISOString()
        };
    });
    traceAgentFlow(isLoading ? "loading:start" : "loading:stop", {
        action: state.loading?.action || "",
        scope: state.loading?.scope || currentPageName(),
        message: state.loading?.message || message || ""
    });
}

function traceAgentFlow(eventName, details = {}, options = {}) {
    if (!isAgentFlowTraceEnabled()) {
        return;
    }
    const snapshot = buildAgentFlowTraceSnapshot(details);
    const signature = JSON.stringify({
        eventName,
        snapshot
    });
    if (options.dedupe !== false && signature === lastAgentFlowTraceSignature) {
        return;
    }
    lastAgentFlowTraceSignature = signature;
    console.info(`[AgentTestFlow] ${eventName}`, snapshot);
}
window.agentTestTraceFlow = traceAgentFlow;

function isAgentFlowTraceEnabled() {
    if (window.AGENT_TEST_TRACE === false) {
        return false;
    }
    try {
        return window.localStorage.getItem("bukae.agent-test.trace") !== "off";
    } catch (error) {
        return true;
    }
}

function buildAgentFlowTraceSnapshot(details = {}) {
    const planning = state.planning || {};
    const project = state.project || {};
    const currentQuestion = getCurrentPlanningChatQuestion(planning);
    const planningSurface = planning.planningSurface || {};
    const planningArtifacts = planning.planningArtifacts || {};
    const detailGapState = planningArtifacts.detail_gap_state
        || planningArtifacts.detailGapState
        || planningSurface.detail_gap_state
        || planningSurface.detailGapState
        || {};
    const briefs = Array.isArray(state.briefs) ? state.briefs : [];
    const latestBrief = state.briefDetail || briefs[0] || null;

    return {
        page: currentPageName(),
        projectId: state.projectId || null,
        projectStatus: project.status || null,
        currentStep: project.currentStep || null,
        activeBriefVersionId: project.activeBriefVersionId || null,
        planning: {
            sessionId: planning.planningSessionId || null,
            mode: planning.planningMode || null,
            status: planning.planningStatus || null,
            readyForApproval: Boolean(planning.readyForApproval),
            readyToFinalize: Boolean(
                planningSurface.ready_to_finalize
                || planningSurface.readyToFinalize
                || planningArtifacts.ready_to_finalize
                || planningArtifacts.readyToFinalize
                || detailGapState.is_sufficient
                || detailGapState.isSufficient
            ),
            questionCount: Array.isArray(planning.clarifyingQuestions) ? planning.clarifyingQuestions.length : 0,
            currentQuestion: summarizePlanningQuestion(currentQuestion),
            detailGap: {
                isSufficient: Boolean(detailGapState.is_sufficient || detailGapState.isSufficient),
                nextSlot: detailGapState.next_slot || detailGapState.nextSlot || currentQuestion?.slotKey || currentQuestion?.slot_key || null,
                answeredTurns: detailGapState.answer_turns || detailGapState.answerTurns || null
            },
            messageCount: Array.isArray(planning.messages) ? planning.messages.length : 0
        },
        draft: {
            pt1AnswerCount: Object.keys(state.draft?.planningPt1Answers || {}).length,
            workspacePending: Boolean(state.draft?.planningWorkspacePending),
            workspaceReady: Boolean(state.draft?.planningWorkspaceReady),
            committedSessionId: state.draft?.committedPlanningSessionId || null,
            selectedAngleIndex: Number(state.draft?.selectedAngleIndex || 0),
            planningMessageType: state.draft?.planningMessageType || null,
            planningMessageLength: String(state.draft?.planningMessage || "").trim().length,
            generationBriefVersionId: state.draft?.generationBriefVersionId || null
        },
        brief: latestBrief ? {
            id: latestBrief.briefVersionId || null,
            status: latestBrief.status || null,
            versionNo: latestBrief.versionNo || null
        } : null,
        generation: state.generation ? {
            id: state.generation.generationRequestId || null,
            status: state.generation.generationStatus || null,
            briefVersionId: state.generation.briefVersionId || null,
            artifactCount: Array.isArray(state.generation.artifacts) ? state.generation.artifacts.length : 0
        } : null,
        loading: state.loading?.active ? {
            action: state.loading.action || null,
            scope: state.loading.scope || null,
            message: state.loading.message || null
        } : null,
        details: sanitizeTraceDetails(details)
    };
}

function summarizePlanningQuestion(question) {
    if (!question || typeof question !== "object") {
        return null;
    }
    return {
        id: question.questionId || question.question_id || null,
        slot: question.slotKey || question.slot_key || question.slot || null,
        title: question.title || null,
        question: truncateTraceText(question.question || "", 160),
        optionCount: Array.isArray(question.options) ? question.options.length : 0
    };
}

function sanitizeTraceDetails(details = {}) {
    if (!details || typeof details !== "object" || Array.isArray(details)) {
        return {};
    }
    return Object.fromEntries(
        Object.entries(details).map(([key, value]) => {
            if (typeof value === "string") {
                return [key, truncateTraceText(value, 220)];
            }
            if (Array.isArray(value)) {
                return [key, value.slice(0, 12).map((item) => (
                    typeof item === "string" ? truncateTraceText(item, 120) : item
                ))];
            }
            if (value && typeof value === "object") {
                return [key, sanitizeTraceDetails(value)];
            }
            return [key, value];
        })
    );
}

function truncateTraceText(text, maxLength) {
    const value = String(text || "");
    return value.length > maxLength ? `${value.slice(0, maxLength)}...` : value;
}

function cloneState(source) {
    return JSON.parse(JSON.stringify(source));
}

function normalizeState(candidate) {
    const draft = candidate && typeof candidate === "object" ? candidate : {};
    const normalizedLoading = normalizeLoadingState(draft.loading, draft.loadingMessage);
    return {
        ...cloneState(DEFAULT_STATE),
        ...draft,
        project: draft.project ?? null,
        timeline: Array.isArray(draft.timeline) ? draft.timeline : [],
        benchmark: {
            ...cloneState(DEFAULT_STATE.benchmark),
            ...(draft.benchmark ?? {}),
            submission: draft.benchmark?.submission ?? null,
            analysis: draft.benchmark?.analysis ?? null,
        },
        planning: draft.planning ?? null,
        briefs: Array.isArray(draft.briefs) ? draft.briefs : [],
        briefDetail: draft.briefDetail ?? null,
        generation: draft.generation ?? null,
        storageAssets: draft.storageAssets ?? null,
        storageAssetDeletionResult: draft.storageAssetDeletionResult ?? null,
        loading: normalizedLoading,
        runtimeStatus: normalizeRuntimeStatus(draft.runtimeStatus),
        backgroundFailure: normalizeFailureSurface(draft.backgroundFailure),
        draft: {
            ...cloneState(DEFAULT_STATE.draft),
            ...(draft.draft ?? {}),
            intake: {
                ...defaultIntakeDraft(),
                ...(draft.draft?.intake ?? {})
            }
        }
    };
}

function defaultLoadingState() {
    return {
        active: false,
        action: "",
        scope: "",
        message: "",
        startedAt: null
    };
}

function defaultRuntimeStatus() {
    return {
        pollingActive: false,
        pollingPage: "",
        lastSuccessfulPollAt: null,
        pollingErrorCount: 0,
        lastPollingError: "",
        processingLabel: ""
    };
}

function normalizeLoadingState(rawLoading, legacyMessage = "") {
    if (rawLoading && typeof rawLoading === "object" && !Array.isArray(rawLoading)) {
        return {
            ...defaultLoadingState(),
            active: Boolean(rawLoading.active),
            action: typeof rawLoading.action === "string" ? rawLoading.action : "",
            scope: typeof rawLoading.scope === "string" ? rawLoading.scope : "",
            message: typeof rawLoading.message === "string"
                ? rawLoading.message
                : typeof legacyMessage === "string"
                    ? legacyMessage
                    : "",
            startedAt: typeof rawLoading.startedAt === "string" ? rawLoading.startedAt : null
        };
    }
    if (rawLoading) {
        return {
            ...defaultLoadingState(),
            active: true,
            message: typeof legacyMessage === "string" ? legacyMessage : "요청을 처리하는 중입니다.",
            scope: currentPageName(),
            startedAt: new Date().toISOString()
        };
    }
    return defaultLoadingState();
}

function normalizeRuntimeStatus(rawRuntimeStatus) {
    if (!rawRuntimeStatus || typeof rawRuntimeStatus !== "object" || Array.isArray(rawRuntimeStatus)) {
        return defaultRuntimeStatus();
    }
    return {
        ...defaultRuntimeStatus(),
        pollingActive: Boolean(rawRuntimeStatus.pollingActive),
        pollingPage: typeof rawRuntimeStatus.pollingPage === "string" ? rawRuntimeStatus.pollingPage : "",
        lastSuccessfulPollAt: typeof rawRuntimeStatus.lastSuccessfulPollAt === "string"
            ? rawRuntimeStatus.lastSuccessfulPollAt
            : null,
        pollingErrorCount: Number.isFinite(Number(rawRuntimeStatus.pollingErrorCount))
            ? Number(rawRuntimeStatus.pollingErrorCount)
            : 0,
        lastPollingError: typeof rawRuntimeStatus.lastPollingError === "string"
            ? rawRuntimeStatus.lastPollingError
            : "",
        processingLabel: typeof rawRuntimeStatus.processingLabel === "string"
            ? rawRuntimeStatus.processingLabel
            : ""
    };
}

function normalizeFailureSurface(rawFailure) {
    if (!rawFailure || typeof rawFailure !== "object" || Array.isArray(rawFailure)) {
        return null;
    }
    const summary = typeof rawFailure.summary === "string" ? rawFailure.summary.trim() : "";
    if (!summary) {
        return null;
    }
    return {
        stage: typeof rawFailure.stage === "string" ? rawFailure.stage : "",
        category: typeof rawFailure.category === "string" ? rawFailure.category : "",
        summary,
        retryable: typeof rawFailure.retryable === "boolean" ? rawFailure.retryable : null,
        suggestedAction: typeof rawFailure.suggestedAction === "string" ? rawFailure.suggestedAction : "",
        source: typeof rawFailure.source === "string" ? rawFailure.source : "",
        occurredAt: typeof rawFailure.occurredAt === "string" ? rawFailure.occurredAt : null,
        code: typeof rawFailure.code === "string" ? rawFailure.code : "",
        message: typeof rawFailure.message === "string" ? rawFailure.message : ""
    };
}

function defaultIntakeDraft() {
    return {
        categoryPreset: "",
        categoryCustom: "",
        faceExposurePlan: "",
        faceExposureCustom: "",
        targetDurationSec: "",
        shootPlanned: false,
        shootEnvironment: "",
        coreMaterial: ""
    };
}

function resetProjectScopedState(nextProjectId) {
    const preservedJwtToken = state.draft?.jwtToken || "";
    const nextState = cloneState(DEFAULT_STATE);
    nextState.projectId = nextProjectId;
    nextState.draft.jwtToken = preservedJwtToken;
    saveState(nextState);
}

function hydrateProjectIdFromLocation() {
    const params = new URLSearchParams(window.location.search);
    const projectId = params.get("projectId");
    if (projectId && projectId !== state.projectId) {
        resetProjectScopedState(projectId);
    }
}

function hydrateAuthFromLocation() {
    const params = new URLSearchParams(window.location.search);
    const accessToken = normalizeJwtToken(params.get("accessToken"));
    if (!accessToken) {
        return;
    }

    updateState((draft) => {
        draft.draft.jwtToken = accessToken;
        draft.error = null;
    });

    const nextUrl = new URL(window.location.href);
    nextUrl.searchParams.delete("accessToken");
    window.history.replaceState({}, "", nextUrl.toString());
}

function rememberProjectId(projectId) {
    if (projectId !== state.projectId) {
        resetProjectScopedState(projectId);
    } else {
        updateState((draft) => {
            draft.projectId = projectId;
        });
    }
    const nextUrl = new URL(window.location.href);
    nextUrl.searchParams.set("projectId", projectId);
    window.history.replaceState({}, "", nextUrl.toString());
}

function clearProjectContext({ preserveDraft = true } = {}) {
    const nextState = cloneState(DEFAULT_STATE);
    if (preserveDraft) {
        nextState.draft = cloneState(state.draft);
    } else {
        nextState.draft.jwtToken = state.draft?.jwtToken || "";
    }
    saveState(nextState);

    const nextUrl = new URL(window.location.href);
    nextUrl.searchParams.delete("projectId");
    window.history.replaceState({}, "", nextUrl.toString());
}

function updateRuntimeStatus(patch) {
    updateState((draft) => {
        draft.runtimeStatus = {
            ...defaultRuntimeStatus(),
            ...(draft.runtimeStatus || {}),
            ...(patch || {})
        };
    });
}

function setBackgroundFailure(failure) {
    updateState((draft) => {
        draft.backgroundFailure = normalizeFailureSurface(failure);
    });
}

function clearBackgroundFailure() {
    updateState((draft) => {
        draft.backgroundFailure = null;
    });
}

function buildFailureSurfaceCandidate() {
    const project = state.project || {};
    const planning = state.planning || {};
    const generation = state.generation || {};

    if (planning.failure && planning.failure.summary) {
        return {
            ...planning.failure,
            stage: planning.failure.stage || "planning",
            source: planning.failure.source || "planning",
            code: planning.failure.code || project.lastErrorCode || "",
            message: planning.failure.message || project.lastErrorMessage || ""
        };
    }

    if (generation.failure && generation.failure.summary) {
        return {
            ...generation.failure,
            stage: generation.failure.stage || "generation",
            source: generation.failure.source || "generation",
            code: generation.failure.code || project.lastErrorCode || generation.lastErrorCode || "",
            message: generation.failure.message || project.lastErrorMessage || generation.lastErrorMessage || ""
        };
    }

    if (project.failure && project.failure.summary) {
        return {
            ...project.failure,
            code: project.failure.code || project.lastErrorCode || "",
            message: project.failure.message || project.lastErrorMessage || ""
        };
    }

    if (project.status === "FAILED" && (project.lastErrorMessage || project.lastSummary)) {
        return {
            stage: project.currentStep || "",
            category: project.lastErrorCode || "PROJECT_FAILED",
            summary: project.lastSummary || project.lastErrorMessage || "프로젝트 처리 중 오류가 발생했습니다.",
            retryable: null,
            suggestedAction: "타임라인과 최근 단계 로그를 확인한 뒤 다시 시도해 주세요.",
            source: project.currentStep || "project",
            occurredAt: project.updatedAt || null,
            code: project.lastErrorCode || "",
            message: project.lastErrorMessage || ""
        };
    }

    return null;
}

function refreshDerivedRuntimeSurface() {
    const failure = buildFailureSurfaceCandidate();
    updateState((draft) => {
        draft.backgroundFailure = normalizeFailureSurface(failure);
    });
}

function isTerminalProjectStatus(status) {
    return ["COMPLETED", "FAILED", "CANCELLED"].includes(status || "");
}

function canCancelCurrentProject() {
    return Boolean(state.projectId && state.project && !isTerminalProjectStatus(state.project.status));
}

function shouldReuseCurrentProject() {
    if (!state.projectId || !state.project) {
        return false;
    }

    const hasBenchmarkInput = Boolean(
        state.project.benchmarkUrl
        || state.benchmark?.submission?.benchmarkSubmissionId
        || state.benchmark?.analysis?.benchmarkSubmissionId
    );

    return state.project.status === "CREATED" && !hasBenchmarkInput;
}

async function apiRequest(path, options = {}) {
    const {
        method = "GET",
        body = undefined,
        headers = {},
        responseType = "auto"
    } = options;

    const init = {
        method,
        credentials: "same-origin",
        headers: {
            ...headers
        }
    };

    if (body !== undefined) {
        init.body = typeof body === "string" ? body : JSON.stringify(body);
        if (!init.headers["Content-Type"]) {
            init.headers["Content-Type"] = "application/json";
        }
    }

    const jwtToken = normalizeJwtToken(state.draft?.jwtToken);
    if (jwtToken && !init.headers.Authorization) {
        init.headers.Authorization = `Bearer ${jwtToken}`;
    }

    const response = await fetch(`${API_PREFIX}${path}`, init);
    const rawText = await response.text();
    const contentType = response.headers.get("content-type") || "";

    if (!response.ok) {
        throw new Error(extractErrorMessage(rawText, response.status));
    }

    if (response.status === 204) {
        return null;
    }

    if (responseType === "text") {
        return rawText;
    }

    if (contentType.includes("application/json")) {
        return rawText ? JSON.parse(rawText) : null;
    }

    if (responseType === "json") {
        return rawText ? JSON.parse(rawText) : null;
    }

    return rawText;
}

function extractErrorMessage(rawText, status) {
    try {
        const payload = rawText ? JSON.parse(rawText) : null;
        if (payload && typeof payload === "object") {
            return payload.message || payload.error || payload.detail || `요청 실패 (${status})`;
        }
    } catch (error) {
        // ignore parse error
    }
    return rawText && rawText.trim() ? rawText.trim() : `요청 실패 (${status})`;
}

function isMissingBenchmarkError(error) {
    const message = error?.message || String(error || "");
    return message.includes("아직 제출된 벤치마크가 없습니다.");
}

function clearBenchmarkState() {
    updateState((draft) => {
        draft.benchmark.submission = null;
        draft.benchmark.analysis = null;
    });
}

async function refreshProjectBundle() {
    if (!state.projectId) {
        return null;
    }

    const [project, timeline] = await Promise.all([
        apiRequest(`/projects/${state.projectId}`),
        apiRequest(`/projects/${state.projectId}/timeline`)
    ]);

    updateState((draft) => {
        draft.project = project;
        draft.timeline = Array.isArray(timeline) ? timeline : [];
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();

    return state.project;
}

async function refreshProjectOnly() {
    if (!state.projectId) {
        return null;
    }

    const project = await apiRequest(`/projects/${state.projectId}`);
    updateState((draft) => {
        draft.project = project;
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();

    return state.project;
}

async function refreshHubBundle() {
    if (!state.projectId) {
        return null;
    }

    const project = await refreshProjectBundle();
    try {
        await refreshBenchmarkBundle();
    } catch (error) {
        if (isMissingBenchmarkError(error)) {
            clearBenchmarkState();
        } else {
            throw error;
        }
    }
    return project;
}

async function refreshBenchmarkBundle() {
    if (!state.projectId) {
        return null;
    }

    const benchmark = await apiRequest(`/projects/${state.projectId}/benchmark-analysis`);
    updateState((draft) => {
        draft.benchmark.analysis = benchmark;
        if (!draft.benchmark.submission && benchmark?.benchmarkSubmissionId) {
            draft.benchmark.submission = {
                projectId: benchmark.projectId,
                benchmarkSubmissionId: benchmark.benchmarkSubmissionId,
                sourceUrl: state.draft.sourceUrl || state.project?.benchmarkUrl || "",
                normalizedSourceUrl: state.project?.benchmarkUrl || state.draft.sourceUrl || "",
                platformType: null,
                submissionStatus: benchmark.submissionStatus || "ANALYZING",
                projectStatus: benchmark.projectStatus || state.project?.status || "",
                currentStep: benchmark.currentStep || state.project?.currentStep || "",
                submittedAt: state.loading?.startedAt || new Date().toISOString()
            };
        }
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();
    return benchmark;
}

async function refreshPlanningBundle() {
    if (!state.projectId) {
        return null;
    }

    const planning = await apiRequest(`/projects/${state.projectId}/planning`);
    let planningSessionReset = false;
    updateState((draft) => {
        draft.planning = planning;
        const activePlanningSessionId = String(planning?.planningSessionId || "");
        if (
            draft.draft.committedPlanningSessionId
            && String(draft.draft.committedPlanningSessionId) !== activePlanningSessionId
        ) {
            planningSessionReset = true;
            draft.draft.planningWorkspacePending = false;
            draft.draft.planningWorkspaceReady = false;
            draft.draft.planningPt1Answers = {};
            draft.draft.planningPt1CustomAnswers = {};
            draft.draft.planningPt1FieldValues = {};
            draft.draft.selectedAngleIndex = 0;
            draft.draft.committedPlanningAngleId = "";
            draft.draft.committedPlanningSessionId = "";
            draft.briefs = [];
            draft.briefDetail = null;
            draft.draft.generationBriefVersionId = "";
        }
        if (draft.draft.committedPlanningSessionId && draft.draft.committedPlanningSessionId === activePlanningSessionId) {
            const chatStarted = hasPlanningChatStarted(planning, activePlanningSessionId);
            draft.draft.planningWorkspaceReady = chatStarted;
            draft.draft.planningWorkspacePending = Boolean(hasPlanningWorkspaceEntered(planning, activePlanningSessionId) && !chatStarted);
        }
        draft.error = null;
    });
    if (!state.draft.generationBriefVersionId && state.project?.activeBriefVersionId) {
        updateState((draft) => {
            draft.draft.generationBriefVersionId = state.project.activeBriefVersionId;
        });
    }
    refreshDerivedRuntimeSurface();
    traceAgentFlow("planning:bundle-refreshed", {
        sessionReset: planningSessionReset,
        readyToFinalize: getPlanningReadyToFinalize(planning),
        briefCount: Array.isArray(state.briefs) ? state.briefs.length : 0
    });
    return planning;
}

async function refreshBriefsBundle() {
    if (!state.projectId) {
        return [];
    }

    const briefs = await apiRequest(`/projects/${state.projectId}/briefs`);
    updateState((draft) => {
        draft.briefs = Array.isArray(briefs) ? briefs : [];
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();
    return state.briefs;
}

async function refreshBriefDetail(briefVersionId) {
    if (!state.projectId || !briefVersionId) {
        return null;
    }

    const briefDetail = await apiRequest(`/projects/${state.projectId}/briefs/${briefVersionId}`);
    updateState((draft) => {
        draft.briefDetail = briefDetail;
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();
    return briefDetail;
}

async function refreshGenerationBundle(generationRequestId) {
    if (!state.projectId || !generationRequestId) {
        return null;
    }

    const generation = await apiRequest(`/projects/${state.projectId}/generations/${generationRequestId}`);
    updateState((draft) => {
        draft.generation = generation;
        draft.error = null;
    });
    refreshDerivedRuntimeSurface();
    traceAgentFlow("generation:bundle-refreshed", {
        generationRequestId,
        generationStatus: generation?.generationStatus || null,
        artifactCount: Array.isArray(generation?.artifacts) ? generation.artifacts.length : 0
    });
    return generation;
}

function resolveKnownGenerationRequestId() {
    return state.generation?.generationRequestId
        || state.project?.activeGenerationRequestId
        || state.project?.generationRequestId
        || state.draft?.generationRequestId
        || null;
}

window.agentTestResolveKnownGenerationRequestId = resolveKnownGenerationRequestId;

async function refreshStorageAssets() {
    if (!state.projectId) {
        throw new Error("storage asset을 조회하려면 먼저 project가 필요합니다.");
    }

    const storageAssets = await apiRequest(`/projects/${state.projectId}/storage-assets`);
    updateState((draft) => {
        draft.storageAssets = storageAssets;
        draft.error = null;
    });
    return state.storageAssets;
}

async function deleteSelectedStorageAssets() {
    if (!state.projectId) {
        throw new Error("storage asset을 삭제하려면 먼저 project가 필요합니다.");
    }
    const selectedPaths = Array.from(document.querySelectorAll("[data-storage-asset-path]:checked"))
            .map((input) => input.getAttribute("data-storage-asset-path"))
            .filter(Boolean);
    if (!selectedPaths.length) {
        throw new Error("삭제할 storage asset을 먼저 선택해 주세요.");
    }
    const confirmed = window.confirm(`${selectedPaths.length}개 storage asset을 Supabase에서 삭제합니다. 삭제 후에는 복구할 수 없습니다. 계속할까요?`);
    if (!confirmed) {
        return;
    }

    const deletionResult = await apiRequest(`/projects/${state.projectId}/storage-assets`, {
        method: "DELETE",
        body: { paths: selectedPaths }
    });
    updateState((draft) => {
        draft.storageAssetDeletionResult = deletionResult;
        draft.error = null;
    });
    await refreshStorageAssets();
}

function wireNavigation() {
    document.addEventListener("click", (event) => {
        const anchor = event.target.closest("a[href]");
        if (anchor && anchor.origin === window.location.origin && !anchor.hasAttribute("download") && anchor.target !== "_blank") {
            const url = new URL(anchor.href);
            const shouldCarryProject = anchor.getAttribute("data-agent-skip-project-id") !== "true";
            if (shouldCarryProject && state.projectId && !url.searchParams.has("projectId")) {
                url.searchParams.set("projectId", state.projectId);
            }
            saveState(state);
            event.preventDefault();
            document.body.classList.add("is-leaving");
            window.setTimeout(() => {
                window.location.href = url.toString();
            }, 140);
            return;
        }

        const action = event.target.closest("[data-agent-action]");
        if (action) {
            const name = action.getAttribute("data-agent-action");
            handleActionClick(name, action);
        }
    });

    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape") {
            if (typeof window.agentTestModernCloseArtifactPreview === "function" && window.agentTestModernCloseArtifactPreview()) {
                return;
            }
            closeProcessModal();
            return;
        }
        if (event.key === "Tab" && document.body.classList.contains("agent-process-open")) {
            trapProcessModalFocus(event);
        }
    });
}

async function handleActionClick(name, element) {
    const loadingMessage = actionLoadingMessage(name);
    try {
        if (loadingMessage) {
            setLoadingState(true, loadingMessage, { action: name, scope: currentPageName() });
            clearBackgroundFailure();
            renderRuntimePage();
        }
        switch (name) {
            case "process-open":
                openProcessModal();
                break;
            case "process-close":
                closeProcessModal();
                break;
            case "hub-refresh":
                await refreshHubBundle();
                renderRuntimePage();
                break;
            case "storage-assets-refresh":
                await refreshStorageAssets();
                renderRuntimePage();
                break;
            case "storage-assets-delete-selected":
                await deleteSelectedStorageAssets();
                renderRuntimePage();
                break;
            case "hub-clear":
                clearSession();
                break;
            case "hub-clear-token":
                updateState((draft) => {
                    draft.draft.jwtToken = "";
                });
                renderRuntimePage();
                break;
            case "hub-start":
                window.location.href = "/agent-test-url.html";
                break;
            case "project-start-fresh":
                if (state.projectId && state.project && !isTerminalProjectStatus(state.project.status)) {
                    const confirmed = window.confirm("현재 project와 분리해서 새 project를 시작합니다. 기존 project는 취소되지 않고 그대로 남습니다. 계속할까요?");
                    if (!confirmed) {
                        return;
                    }
                }
                clearProjectContext({ preserveDraft: true });
                window.location.href = "/agent-test-url.html";
                break;
            case "project-cancel":
                await cancelCurrentProject();
                break;
            case "project-cancel-and-start-fresh":
                await cancelCurrentProject({ redirectToFreshStart: true });
                break;
            case "analysis-open-intake":
                await openIntakePreset();
                break;
            case "intake-submit":
                await submitIntake();
                break;
            case "analysis-refresh":
                await refreshBenchmarkBundle();
                renderRuntimePage();
                break;
            case "planning-submit-message":
                await submitPlanningMessage();
                break;
            case "planning-refresh-options":
                await refreshPlanningOptions();
                break;
            case "planning-refresh":
                await refreshPlanningBundle();
                renderRuntimePage();
                break;
            case "planning-enter-workspace":
                await submitPlanningAngleSelection();
                break;
            case "planning-finalize":
                await finalizePlanning();
                break;
            case "planning-open-guide":
                await openGenerationGuide();
                break;
            case "brief-approve":
                await approveBrief();
                break;
            case "brief-revise":
                await requestBriefRevision();
                break;
            case "generation-prepare-brief-revision":
                prepareBriefRevisionFromGeneration(element);
                renderRuntimePage();
                break;
            case "generation-create":
                await createGeneration();
                break;
            case "generation-refresh":
                {
                    const generationRequestId = resolveKnownGenerationRequestId();
                    if (generationRequestId) {
                        await refreshGenerationBundle(generationRequestId);
                    }
                }
                renderRuntimePage();
                break;
            case "generation-fetch-artifact":
                await fetchArtifact(element.getAttribute("data-artifact-type"));
                break;
            default:
                break;
        }
    } catch (error) {
        console.error(error);
        updateState((draft) => {
            draft.error = error.message || String(error);
        });
        renderRuntimePage();
    } finally {
        if (loadingMessage) {
            setLoadingState(false);
            if (!document.body.classList.contains("is-leaving")) {
                renderRuntimePage();
            }
        }
    }
}

function actionLoadingMessage(name) {
    const map = {
        "hub-refresh": "프로젝트 상태를 불러오는 중입니다.",
        "storage-assets-refresh": "Supabase 버킷 전체 파일 목록을 불러오는 중입니다.",
        "storage-assets-delete-selected": "선택한 Supabase 파일을 삭제하는 중입니다.",
        "project-cancel": "프로젝트를 취소하는 중입니다.",
        "project-cancel-and-start-fresh": "현재 프로젝트를 정리하는 중입니다.",
        "analysis-open-intake": "기획 프리세팅 화면으로 이동하는 중입니다.",
        "intake-submit": "기획 설정을 제출하는 중입니다.",
        "analysis-refresh": "분석 결과를 새로 불러오는 중입니다.",
        "planning-submit-message": "기획 메시지를 전달하는 중입니다.",
        "planning-refresh-options": "새 기획안을 다시 요청하는 중입니다.",
        "planning-refresh": "기획 결과를 새로 불러오는 중입니다.",
        "planning-enter-workspace": "선택한 기획안을 작업 흐름에 반영하는 중입니다.",
        "planning-finalize": "최종 기획안을 생성하는 중입니다.",
        "planning-open-guide": "촬영가이드 화면으로 이동하는 중입니다.",
        "brief-approve": "최종 기획안을 확정하는 중입니다.",
        "brief-revise": "최종 기획안 수정 요청을 전달하는 중입니다.",
        "generation-create": "생성 요청을 시작하는 중입니다.",
        "generation-auto-create": "촬영가이드와 스크립트를 자동 생성하는 중입니다.",
        "generation-refresh": "생성 결과를 새로 불러오는 중입니다.",
        "generation-fetch-artifact": "산출물 미리보기를 불러오는 중입니다.",
    };
    return map[name] || "";
}

function openProcessModal() {
    processModalLastFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    document.body.classList.add("agent-process-open");
    window.requestAnimationFrame(() => {
        const dialog = document.querySelector("[data-agent-role='process-modal'] .agent-process-modal__dialog");
        const closeButton = dialog?.querySelector("[data-agent-action='process-close']");
        if (closeButton && typeof closeButton.focus === "function") {
            closeButton.focus({ preventScroll: true });
        }
    });
}

function closeProcessModal() {
    if (!document.body.classList.contains("agent-process-open")) {
        return;
    }
    document.body.classList.remove("agent-process-open");
    if (processModalLastFocus && typeof processModalLastFocus.focus === "function") {
        processModalLastFocus.focus({ preventScroll: true });
    }
    processModalLastFocus = null;
}

function trapProcessModalFocus(event) {
    const dialog = document.querySelector("[data-agent-role='process-modal'] .agent-process-modal__dialog");
    if (!dialog) {
        return;
    }

    const focusable = Array.from(dialog.querySelectorAll([
        "a[href]",
        "button:not([disabled])",
        "input:not([disabled])",
        "textarea:not([disabled])",
        "select:not([disabled])",
        "[tabindex]:not([tabindex='-1'])"
    ].join(","))).filter((element) => element.offsetParent !== null || element === document.activeElement);

    if (!focusable.length) {
        event.preventDefault();
        dialog.focus();
        return;
    }

    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
    }
}

function clearSession() {
    try {
        window.sessionStorage.removeItem(STORAGE_KEY);
    } catch (error) {
        // ignore
    }
    window.location.href = "/agent-test.html";
}

async function cancelCurrentProject({ redirectToFreshStart = false } = {}) {
    if (!state.projectId) {
        throw new Error("취소할 project가 없습니다.");
    }

    if (state.project?.status === "CANCELLED") {
        if (redirectToFreshStart) {
            clearProjectContext({ preserveDraft: true });
            window.location.href = "/agent-test-url.html";
        } else {
            renderRuntimePage();
        }
        return;
    }

    if (isTerminalProjectStatus(state.project?.status) && state.project?.status !== "CANCELLED") {
        throw new Error("이미 종료된 project는 취소할 수 없습니다.");
    }

    const confirmed = window.confirm("현재 project를 취소할까요? 진행 중 benchmark / planning / generation은 더 이상 이어지지 않습니다.");
    if (!confirmed) {
        return;
    }

    const project = await apiRequest(`/projects/${state.projectId}/cancel`, {
        method: "POST"
    });

    stopPagePolling();

    updateState((draft) => {
        draft.project = project;
        draft.error = null;
    });
    await refreshProjectBundle();

    if (redirectToFreshStart) {
        clearProjectContext({ preserveDraft: true });
        window.location.href = "/agent-test-url.html";
        return;
    }

    if (!isPage("hub") && !isPage("url")) {
        document.body.classList.add("is-leaving");
        window.setTimeout(() => {
            window.location.href = `/agent-test.html?projectId=${encodeURIComponent(project.projectId)}`;
        }, 140);
        return;
    }

    renderRuntimePage();
}

function startPagePolling() {
    stopPagePolling();
    activePollTick = 0;

    const shouldPoll = isPage("hub") || isPage("analysis") || isPage("chat") || isPage("guide");
    if (!shouldPoll) {
        updateRuntimeStatus({
            pollingActive: false,
            pollingPage: "",
            processingLabel: ""
        });
        return;
    }

    updateRuntimeStatus({
        pollingActive: true,
        pollingPage: currentPageName(),
        processingLabel: pollProcessingLabel(currentPageName()),
        pollingErrorCount: 0,
        lastPollingError: ""
    });

    activePoller = window.setInterval(async () => {
        try {
            if (!state.projectId) {
                stopPagePolling();
                return;
            }
            activePollTick += 1;

            const previousSignature = buildPollRenderSignature();

            if (isPage("hub")) {
                await refreshProjectOnly();
                if (isTerminalProjectStatus(state.project?.status)) {
                    stopPagePolling();
                }
                if (previousSignature !== buildPollRenderSignature()) {
                    renderRuntimePage();
                }
            } else if (isPage("analysis")) {
                if (activePollTick % ANALYSIS_PROJECT_SYNC_EVERY_POLLS === 1) {
                    await refreshProjectOnly();
                    if (isTerminalProjectStatus(state.project?.status)) {
                        stopPagePolling();
                        if (previousSignature !== buildPollRenderSignature()) {
                            renderRuntimePage();
                        }
                        return;
                    }
                }
                await refreshBenchmarkBundle();
                if (previousSignature !== buildPollRenderSignature()) {
                    renderRuntimePage();
                }
            } else if (isPage("chat")) {
                await refreshProjectOnly();
                if (state.project?.currentStep === "GENERATION" || state.project?.status === "BRIEF_APPROVED" || state.project?.status === "GENERATION_IN_PROGRESS") {
                    stopPagePolling();
                    document.body.classList.add("is-leaving");
                    window.setTimeout(() => {
                        window.location.href = `/agent-test-guide.html?projectId=${encodeURIComponent(state.projectId)}`;
                    }, 140);
                    return;
                }
                if (isTerminalProjectStatus(state.project?.status)) {
                    stopPagePolling();
                    if (previousSignature !== buildPollRenderSignature()) {
                        renderRuntimePage();
                    }
                    return;
                }
                await refreshPlanningBundle();
                if (await maybeAutoFinalizePlanning()) {
                    return;
                }
                if (previousSignature !== buildPollRenderSignature()) {
                    renderRuntimePage();
                }
            } else if (isPage("guide")) {
                await refreshProjectOnly();
                const generationRequestId = resolveKnownGenerationRequestId();
                if (generationRequestId) {
                    const generation = await refreshGenerationBundle(generationRequestId);
                    if (generation && generation.generationStatus === "COMPLETED") {
                        stopPagePolling();
                    }
                }
                if (isTerminalProjectStatus(state.project?.status)) {
                    stopPagePolling();
                    if (previousSignature !== buildPollRenderSignature()) {
                        renderRuntimePage();
                    }
                    return;
                }
                if (previousSignature !== buildPollRenderSignature()) {
                    renderRuntimePage();
                }
            }
            updateRuntimeStatus({
                pollingActive: true,
                pollingPage: currentPageName(),
                processingLabel: pollProcessingLabel(currentPageName()),
                pollingErrorCount: 0,
                lastPollingError: "",
                lastSuccessfulPollAt: new Date().toISOString()
            });
            refreshDerivedRuntimeSurface();
        } catch (error) {
            console.warn("Polling error", error);
            const nextCount = Number(state.runtimeStatus?.pollingErrorCount || 0) + 1;
            updateRuntimeStatus({
                pollingActive: true,
                pollingPage: currentPageName(),
                processingLabel: pollProcessingLabel(currentPageName()),
                pollingErrorCount: nextCount,
                lastPollingError: error.message || String(error)
            });
            if (nextCount >= 2) {
                setBackgroundFailure({
                    stage: currentPageName(),
                    category: "POLLING_ERROR",
                    summary: "백그라운드 상태 동기화 중 오류가 발생했습니다.",
                    retryable: true,
                    suggestedAction: "잠시 후 다시 새로고침하거나 같은 화면에서 재시도해 주세요.",
                    source: "polling",
                    occurredAt: new Date().toISOString(),
                    code: "POLLING_ERROR",
                    message: error.message || String(error)
                });
                renderRuntimePage();
            }
        }
    }, PAGE_POLL_INTERVAL_MS);
}

function buildPollRenderSignature() {
    const project = state.project || null;
    const benchmark = state.benchmark?.analysis || null;
    const planning = state.planning || null;
    const generation = state.generation || null;
    const lastTimelineItem = Array.isArray(state.timeline) && state.timeline.length
        ? state.timeline[0]
        : null;

    return JSON.stringify({
        page: currentPageName(),
        projectId: state.projectId || null,
        projectStatus: project?.status || null,
        currentStep: project?.currentStep || null,
        projectSummary: project?.lastSummary || null,
        benchmarkAnalysisId: benchmark?.benchmarkAnalysisId || null,
        benchmarkStatus: benchmark?.analysisStatus || null,
        benchmarkCompletedAt: benchmark?.completedAt || null,
        benchmarkVersion: benchmark?.analysisVersion || null,
        planningStatus: planning?.planningStatus || null,
        planningSummary: planning?.latestSummary || null,
        planningMessageCount: Array.isArray(planning?.messages) ? planning.messages.length : 0,
        briefCount: Array.isArray(state.briefs) ? state.briefs.length : 0,
        activeBriefVersionId: project?.activeBriefVersionId || null,
        generationStatus: generation?.generationStatus || null,
        generationRequestId: generation?.generationRequestId || null,
        generationCompletedAt: generation?.completedAt || null,
        loadingAction: state.loading?.active ? state.loading.action : null,
        pollingActive: state.runtimeStatus?.pollingActive || false,
        pollingErrorCount: state.runtimeStatus?.pollingErrorCount || 0,
        backgroundFailureSummary: state.backgroundFailure?.summary || null,
        lastTimelineEventType: lastTimelineItem?.eventType || null,
        lastTimelineCreatedAt: lastTimelineItem?.createdAt || null,
        planningQuestionSignature: buildPlanningQuestionSignature(planning),
    });
}

function buildPlanningQuestionSignature(planning) {
    const questions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    return questions.map((question) => ({
        id: question.questionId || question.question_id || null,
        slot: question.slotKey || question.slot_key || null,
        title: question.title || null,
        question: question.question || null,
        options: Array.isArray(question.options)
            ? question.options.slice(0, 6).map((option) => [
                option.optionId || option.option_id || option.id || null,
                option.label || option.title || null,
                option.value || null
            ])
            : []
    }));
}

function stopPagePolling() {
    if (activePoller) {
        window.clearInterval(activePoller);
        activePoller = null;
    }
    updateRuntimeStatus({
        pollingActive: false,
        pollingPage: "",
        processingLabel: ""
    });
}

function pollProcessingLabel(page) {
    const map = {
        hub: "프로젝트 상태를 백그라운드에서 확인하는 중입니다.",
        analysis: "벤치마크 분석 결과를 기다리는 중입니다.",
        chat: "기획 결과를 계속 확인하는 중입니다.",
        guide: "생성 결과를 계속 확인하는 중입니다."
    };
    return map[page] || "";
}

function renderRuntimePage(initial = false) {
    // modern-ui가 로드되어 있으면 실제 렌더링은 그쪽이 최종 소유한다.
    if (
        typeof window.agentTestModernRenderCurrentPage === "function"
        && window.agentTestModernRenderCurrentPage !== renderRuntimePage
    ) {
        window.agentTestModernRenderCurrentPage(initial);
        return;
    }
    const page = currentPageName();
    if (page === "hub") {
        renderRuntimeHubPage(initial);
        return;
    }
    if (page === "url") {
        renderRuntimeUrlPage(initial);
        return;
    }
    if (page === "analysis") {
        renderRuntimeAnalysisPage(initial);
        return;
    }
    if (page === "intake") {
        renderRuntimeIntakePage(initial);
        return;
    }
    if (page === "chat") {
        renderRuntimeChatPage(initial);
        return;
    }
    if (page === "guide") {
        renderRuntimeGuidePage(initial);
    }
}

window.agentTestRuntimeRenderCurrentPage = renderRuntimePage;

function renderRuntimeFatalError(error) {
    if (
        typeof window.agentTestModernRenderFatalError === "function"
        && window.agentTestModernRenderFatalError !== renderRuntimeFatalError
    ) {
        window.agentTestModernRenderFatalError(error);
        return;
    }
    document.body.innerHTML = `
        <main class="page-shell">
            <section class="glass-card">
                <div class="section-head">
                    <div>
                        <div class="eyebrow">Agent Test Error</div>
                        <h2>테스트 런타임을 불러오지 못했습니다.</h2>
                        <p>실제 API 호출 전 단계에서 오류가 발생했습니다.</p>
                    </div>
                </div>
                <pre class="code-block">${escapeHTML(error?.stack || error?.message || String(error))}</pre>
            </section>
        </main>
    `;
}

function renderRuntimeFallbackPage({
    eyebrow,
    title,
    description,
    status = "",
    items = [],
    message = ""
}) {
    const root = document.querySelector("#agent-test-root") || document.body;
    root.innerHTML = `
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">${escapeHTML(eyebrow || "Runtime Fallback")}</div>
                    <h2>${escapeHTML(title || "Fallback View")}</h2>
                    <p>${escapeHTML(description || "modern-ui 렌더러가 없어서 runtime fallback 화면을 표시합니다.")}</p>
                </div>
                ${status ? `<span class="status-chip is-warning">${escapeHTML(status)}</span>` : ""}
            </div>
            ${message ? `<p class="summary-note">${escapeHTML(message)}</p>` : ""}
            <div class="grid-2">
                ${items.map((item) => `
                    <div class="mini-card">
                        <strong>${escapeHTML(item.title || "")}</strong>
                        <span>${escapeHTML(item.value || "없음")}</span>
                    </div>
                `).join("")}
            </div>
        </section>
    `;
}

function renderRuntimeHubPage(initial = false) {
    if (
        typeof window.agentTestModernRenderHubPage === "function"
        && window.agentTestModernRenderHubPage !== renderRuntimeHubPage
    ) {
        window.agentTestModernRenderHubPage(initial);
        return;
    }
    const project = state.project;
    const benchmark = state.benchmark.analysis;
    renderRuntimeFallbackPage({
        eyebrow: "Hub Fallback",
        title: "runtime fallback 허브 화면",
        description: "modern-ui 허브 렌더러가 없어서 최소 상태 정보만 표시합니다.",
        status: project ? humanizeStatus(project.status) : "fallback",
        message: "실제 작업 화면은 agent-test-modern-ui.js가 담당합니다.",
        items: [
            { title: "project id", value: state.projectId || "없음" },
            { title: "project", value: project?.title || "없음" },
            { title: "current step", value: humanizeStep(project?.currentStep || "PROJECT_CREATED") },
            { title: "jwt token", value: normalizeJwtToken(state.draft.jwtToken) ? "설정됨" : "미설정" },
            { title: "benchmark status", value: benchmark?.analysisStatus || "EMPTY" },
            { title: "last summary", value: project?.lastSummary || "없음" }
        ]
    });
}

function bindRuntimeHubFallback() {
    const buttons = document.querySelectorAll("[data-agent-action]");
    buttons.forEach((button) => {
        if (button.dataset.bound) {
            return;
        }
        button.dataset.bound = "1";
        button.addEventListener("click", () => {
            const action = button.getAttribute("data-agent-action");
            handleActionClick(action, button);
        });
    });

}

function renderRuntimeUrlPage(initial = false) {
    if (
        typeof window.agentTestModernRenderUrlPage === "function"
        && window.agentTestModernRenderUrlPage !== renderRuntimeUrlPage
    ) {
        window.agentTestModernRenderUrlPage(initial);
        return;
    }
    renderRuntimeFallbackPage({
        eyebrow: "URL Fallback",
        title: "benchmark 입력 fallback 화면",
        description: "modern-ui URL 렌더러가 없어서 draft 상태만 표시합니다.",
        status: shouldReuseCurrentProject() ? "reuse" : "new project",
        message: "실제 benchmark 제출 폼은 modern-ui가 담당합니다.",
        items: [
            { title: "source url", value: state.draft.sourceUrl || "없음" },
            { title: "project title", value: state.draft.projectTitle || "없음" },
            { title: "project memo", value: state.draft.projectMemo || "없음" }
        ]
    });
}

function bindRuntimeProjectMetaFallbackInputs() {
    const title = document.querySelector("#agent-project-title");
    const memo = document.querySelector("#agent-project-memo");

    bindDraftInput(title, "projectTitle");
    bindDraftInput(memo, "projectMemo");
}

function bindRuntimeUrlFallbackForm(form, input) {
    if (form.dataset.bound) {
        return;
    }
    form.dataset.bound = "1";

    input.addEventListener("input", () => {
        updateState((draft) => {
            draft.draft.sourceUrl = input.value.trim();
            if (!draft.draft.projectTitle) {
                draft.draft.projectTitle = guessTitleFromSource(input.value.trim());
            }
        });
        renderUrlSidebar();
    });

    form.addEventListener("submit", async (event) => {
        event.preventDefault();
        saveState(state);
        try {
            const sourceUrl = input.value.trim();
            if (!sourceUrl) {
                input.setCustomValidity("벤치마크 URL은 필수입니다.");
                input.reportValidity();
                return;
            }
            input.setCustomValidity("");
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
                draft.benchmark.submission = benchmark;
            });
            await refreshProjectBundle();
            await refreshBenchmarkBundle();
            renderRuntimePage();

            document.body.classList.add("is-leaving");
            window.setTimeout(() => {
                window.location.href = "/agent-test-analysis.html";
            }, 140);
        } catch (error) {
            updateState((draft) => {
                draft.error = error.message || String(error);
            });
            renderRuntimePage();
        }
    });
}

async function ensureProjectForUrl(sourceUrl) {
    if (shouldReuseCurrentProject()) {
        return state.project;
    }

    const payload = {
        title: normalizeProjectTitle(state.draft.projectTitle || "project"),
        memo: null
    };

    const project = await apiRequest("/projects", {
        method: "POST",
        body: payload
    });
    rememberProjectId(project.projectId);
    updateState((draft) => {
        draft.draft.projectTitle = project.projectId;
        if (project && typeof project === "object") {
            project.title = project.projectId;
        }
        draft.project = project;
    });
    return project;
}

function buildProjectMetaPanel() {
    const project = state.project;
    return `
        <section class="glass-card" data-agent-block="project-meta">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Project Setup</div>
                    <h2>실제 project 생성 정보</h2>
                    <p>${escapeHTML(
                        shouldReuseCurrentProject()
                            ? "benchmark submit 전에 새 project를 재사용합니다."
                            : state.project
                                ? `현재 project는 ${humanizeStatus(state.project.status)} 상태라 submit 시 새 project를 생성합니다.`
                                : "benchmark submit 전에 새 project를 생성합니다."
                    )}</p>
                </div>
                <span class="status-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(project ? humanizeStatus(project.status) : "new")}</span>
            </div>
            <div class="grid-2">
                <div class="field-group">
                    <label class="field-label" for="agent-project-title">프로젝트 제목</label>
                    <input class="field-input" id="agent-project-title" type="text" value="${escapeAttribute(state.draft.projectTitle || guessTitleFromSource(state.draft.sourceUrl || ""))}" placeholder="프로젝트 제목">
                </div>
                <div class="field-group is-span-2">
                    <label class="field-label" for="agent-project-memo">메모</label>
                    <textarea class="field-textarea" id="agent-project-memo" rows="3" placeholder="실험 목적이나 확인 포인트를 적어주세요.">${escapeHTML(state.draft.projectMemo || "agent-test production console")}</textarea>
                </div>
            </div>
        </section>
    `;
}

function renderUrlSidebar() {
    const notice = document.querySelector(".text-wrapper-5");
    if (notice) {
        if (shouldReuseCurrentProject()) {
            notice.textContent = `project ${state.projectId.slice(0, 8)}…를 재사용해 첫 benchmark를 제출합니다.`;
        } else if (state.projectId && state.project) {
            notice.textContent = `현재 project는 ${humanizeStatus(state.project.status)} 상태라 재사용하지 않습니다. 제출 시 새 project가 생성됩니다.`;
        } else {
            notice.textContent = "benchmark submit 시 새 project가 생성됩니다.";
        }
    }

    const submitButton = document.querySelector(".mynaui-send-solid");
    if (submitButton) {
        submitButton.setAttribute("aria-label", shouldReuseCurrentProject() ? "현재 project로 첫 benchmark 분석 시작" : "새 project 생성 후 분석 시작");
    }
}

async function renderRuntimeAnalysisPage(initial = false) {
    if (
        typeof window.agentTestModernRenderAnalysisPage === "function"
        && window.agentTestModernRenderAnalysisPage !== renderRuntimeAnalysisPage
    ) {
        await window.agentTestModernRenderAnalysisPage(initial);
        return;
    }
    if (!state.projectId) {
        renderRuntimeMissingProjectPage("benchmark를 테스트하려면 먼저 project를 만들어야 합니다.");
        return;
    }

    if (!state.benchmark.analysis) {
        await refreshBenchmarkBundle().catch(() => null);
    }
    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderRuntimeMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }
    const benchmark = state.benchmark.analysis || {};
    renderRuntimeFallbackPage({
        eyebrow: "Analysis Fallback",
        title: "analysis fallback 화면",
        description: "modern-ui analysis 렌더러가 없어서 분석 요약과 draft만 표시합니다.",
        status: benchmark.analysisStatus || "PENDING",
        message: "분석 결과와 기획 설정 UI는 modern-ui가 담당합니다.",
        items: [
            { title: "hook", value: benchmark.hookSummary || benchmark.videoTypeGuess || "분석 대기" },
            { title: "edit pace", value: benchmark.editPace || "분석 대기" },
            { title: "persuasion", value: benchmark.persuasionStructureSummary || "분석 대기" },
            { title: "category draft", value: CATEGORY_LABELS[state.draft.category] || state.draft.category || "없음" }
        ]
    });
}

function renderRuntimeIntakePage(initial = false) {
    renderRuntimeFallbackPage({
        eyebrow: "Intake Fallback",
        title: "intake fallback 화면",
        description: "modern-ui intake 렌더러가 없어서 현재 고정 입력 draft만 표시합니다.",
        status: state.project?.status ? humanizeStatus(state.project.status) : "fallback",
        message: "실제 선택형 intake 폼은 modern-ui가 담당합니다.",
        items: [
            { title: "category", value: state.draft.intake?.categoryPreset || CATEGORY_LABELS[state.draft.category] || state.draft.category || "없음" },
            { title: "face exposure", value: state.draft.intake?.faceExposurePlan || "없음" },
            { title: "duration", value: String(state.draft.intake?.targetDurationSec || "없음") },
            { title: "shoot planned", value: state.draft.intake?.shootPlanned ? "예정" : "미정" },
            { title: "core material", value: state.draft.intake?.coreMaterial || "없음" }
        ]
    });
}

function bindDraftInput(element, path) {
    if (!element || element.dataset.bound) {
        return;
    }
    element.dataset.bound = "1";

    const value = getDraftValue(path);
    if (value !== undefined && value !== null && element.value !== String(value)) {
        element.value = String(value);
    }

    element.addEventListener("input", () => {
        updateDraftValue(path, element.value);
        if (path === "sourceUrl") {
            renderUrlSidebar();
        }
    });
    element.addEventListener("change", () => {
        updateDraftValue(path, element.value);
        if (path === "sourceUrl") {
            renderUrlSidebar();
        }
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

async function openIntakePreset() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    updateState((draft) => {
        draft.draft.category = draft.draft.category || DEFAULT_CATEGORY;
    });

    document.body.classList.add("is-leaving");
    window.setTimeout(() => {
        window.location.href = `/agent-test-intake.html?projectId=${encodeURIComponent(state.projectId)}`;
    }, 140);
}

async function submitIntake() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }

    const payload = buildIntakePayload(state.draft.intake);
    const category = state.draft.category || state.project?.category || DEFAULT_CATEGORY;
    const response = await apiRequest(`/projects/${state.projectId}/intake`, {
        method: "POST",
        body: {
            category,
            payload
        }
    });

    updateState((draft) => {
        draft.draft.planningWorkspacePending = false;
        draft.draft.planningWorkspaceReady = false;
        draft.draft.planningPt1Answers = {};
        draft.draft.planningPt1CustomAnswers = {};
        draft.draft.planningPt1FieldValues = {};
        draft.draft.selectedAngleIndex = 0;
        draft.draft.committedPlanningAngleId = "";
        draft.draft.committedPlanningSessionId = "";
        draft.briefs = [];
        draft.briefDetail = null;
        draft.draft.generationBriefVersionId = "";
        draft.error = null;
    });

    await refreshProjectBundle();
    await refreshPlanningBundle().catch(() => null);
    renderRuntimePage();

    document.body.classList.add("is-leaving");
    window.setTimeout(() => {
        window.location.href = `/agent-test-chat.html?projectId=${encodeURIComponent(state.projectId)}`;
    }, 140);
}

function buildIntakePayload(intake) {
    const presetKey = intake.categoryPreset
        || CATEGORY_PRESET_BY_BACKEND[state.project?.category || state.draft.category || DEFAULT_CATEGORY]
        || "PRODUCT_PROMOTION";
    const preset = INTAKE_CATEGORY_PRESET_MAP[presetKey] || null;
    const categoryCustom = preset
        ? preset.key === "CUSTOM"
            ? String(intake.categoryCustom || "").trim()
            : preset.backendCategory !== preset.key
                ? preset.label
                : ""
        : "";
    return {
        categoryCustom,
        faceExposurePlan: intake.faceExposurePlan || "",
        faceExposureCustom: intake.faceExposurePlan === "custom" ? String(intake.faceExposureCustom || "").trim() : "",
        targetDurationSec: parseIntegerOrNull(intake.targetDurationSec),
        shootPlanned: typeof intake.shootPlanned === "boolean" ? intake.shootPlanned : null,
        shootEnvironment: String(intake.shootEnvironment || "").trim(),
        coreMaterial: intake.coreMaterial || ""
    };
}

function parseBooleanOrNull(value) {
    const normalized = String(value || "").trim().toLowerCase();
    if (!normalized) {
        return null;
    }
    if (["true", "yes", "y", "1", "o"].includes(normalized)) {
        return true;
    }
    if (["false", "no", "n", "0", "x"].includes(normalized)) {
        return false;
    }
    return null;
}

async function renderRuntimeChatPage(initial = false) {
    if (
        typeof window.agentTestModernRenderChatPage === "function"
        && window.agentTestModernRenderChatPage !== renderRuntimeChatPage
    ) {
        await window.agentTestModernRenderChatPage(initial);
        return;
    }
    if (!state.projectId) {
        renderRuntimeMissingProjectPage("planning을 보려면 먼저 project와 intake가 필요합니다.");
        return;
    }

    if (!state.planning) {
        await refreshPlanningBundle().catch(() => null);
    }
    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderRuntimeMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }
    const planning = state.planning || {};
    renderRuntimeFallbackPage({
        eyebrow: "Planning Fallback",
        title: "planning fallback 화면",
        description: "modern-ui planning 렌더러가 없어서 현재 planning 상태만 표시합니다.",
        status: planning.planningStatus || state.project?.status || "PENDING",
        message: "실제 슬롯 인터뷰, 각도 선택, 최종 기획안 확인 UI는 modern-ui가 담당합니다.",
        items: [
            { title: "latest summary", value: planning.latestSummary || "없음" },
            { title: "current question", value: planning.currentQuestion || "없음" },
            { title: "target slots", value: (planning.currentTargetSlots || []).join(", ") || "없음" },
            { title: "open decisions", value: String((planning.openDecisions || []).length) },
            { title: "candidate angles", value: String((planning.candidateAngles || []).length) },
            { title: "brief ready", value: String(Boolean(planning.creativeBrief || planning.approvedBrief)) }
        ]
    });
}

function getSelectedAngleIndex() {
    const total = state.planning?.candidateAngles?.length || 0;
    const index = Number(state.draft.selectedAngleIndex || 0);
    if (Number.isNaN(index) || index < 0) {
        return 0;
    }
    if (index >= total) {
        return Math.max(0, total - 1);
    }
    return index;
}

function getSelectedPlanningAngle() {
    const angles = state.planning?.candidateAngles || [];
    return angles[getSelectedAngleIndex()] || angles[0] || null;
}
function buildPlanningReply(selectedAngle, message) {
    const promptCopy = message && message.trim()
        ? `“${escapeHTML(message.trim())}” 기준으로 다시 묶어볼게요.`
        : "좋습니다. 현재 planning 결과를 기반으로 다시 정리해보겠습니다.";
    return [
        "<span class=\"text-wrapper-20\">실제 planning 데이터로 </span>",
        `<span class="text-wrapper-21">${promptCopy}<br>${escapeHTML(selectedAngle?.summary || selectedAngle?.title || "selected angle")} 중심으로 next step을 이어갑니다.</span>`
    ].join("");
}

async function submitPlanningMessage() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    const message = (state.draft.planningMessage || "").trim();
    if (!message) {
        throw new Error("planning 메시지를 입력해 주세요.");
    }

    const planningPayload = buildPlanningChatMessagePayload(message);
    traceAgentFlow("planning:pt2-answer-submit", {
        messageType: state.draft.planningMessageType || "free_text",
        messageLength: message.length,
        payload: planningPayload
    }, { dedupe: false });
    const response = await apiRequest(`/projects/${state.projectId}/planning/messages`, {
        method: "POST",
        body: {
            message,
            messageType: state.draft.planningMessageType || "free_text",
            payload: planningPayload
        }
    });

    updateState((draft) => {
        draft.planning = response;
        draft.draft.planningMessage = "";
        draft.draft.planningMessageType = "free_text";
    });
    traceAgentFlow("planning:pt2-answer-response", {
        responseStatus: response?.planningStatus || null,
        responseMode: response?.planningMode || null
    }, { dedupe: false });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    if (await maybeAutoFinalizePlanning({ ignoreLoading: true })) {
        return;
    }
    renderRuntimePage();
}

function buildPlanningChatMessagePayload(rawAnswer = "") {
    const question = getCurrentPlanningChatQuestion(state.planning || {});
    if (!question) {
        return {};
    }
    const slotKey = String(question.slotKey || question.slot_key || question.slot || "").trim();
    const questionId = String(question.questionId || question.question_id || slotKey || "").trim();
    const questionText = String(question.question || "").trim();
    return {
        event_type: "pt2_answer",
        answer_source: "planning_pt2",
        question_id: questionId || null,
        question_title: String(question.title || question.question || "PT2 질문").trim(),
        question_text: questionText || null,
        reference_insight: String(question.referenceInsight || question.reference_insight || "").trim() || null,
        reason_why_asked: String(question.reasonWhyAsked || question.reason_why_asked || question.reason || "").trim() || null,
        slot_key: slotKey || questionId || null,
        raw_answer: String(rawAnswer || "").trim() || null,
    };
}

function getCurrentPlanningChatQuestion(planning = {}) {
    const clarifyingQuestions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    if (clarifyingQuestions[0]?.question) {
        return clarifyingQuestions[0];
    }
    const artifacts = planning?.planningArtifacts || {};
    const surface = planning?.planningSurface || {};
    const detailGapState = artifacts.detail_gap_state || artifacts.detailGapState || surface.detail_gap_state || surface.detailGapState || {};
    const nextQuestion = detailGapState.next_question || detailGapState.nextQuestion || null;
    return nextQuestion && typeof nextQuestion === "object" ? nextQuestion : null;
}

function getPlanningReadyToFinalize(planning = {}) {
    if (!planning || typeof planning !== "object") {
        return false;
    }
    const questions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
    if (questions.length) {
        return false;
    }
    if (planning?.readyForApproval === true) {
        return false;
    }
    if (planning?.ready_to_finalize === true || planning?.readyToFinalize === true) {
        return true;
    }
    const artifacts = planning?.planningArtifacts || {};
    const surface = planning?.planningSurface || {};
    const pt1Context = artifacts.pt1_question_context || artifacts.pt1QuestionContext || {};
    const detailGapState = artifacts.detail_gap_state
        || artifacts.detailGapState
        || surface.detail_gap_state
        || surface.detailGapState
        || {};
    return Boolean(
        surface.ready_to_finalize
        || surface.readyToFinalize
        || artifacts.ready_to_finalize
        || artifacts.readyToFinalize
        || pt1Context.ready_to_finalize
        || pt1Context.readyToFinalize
        || detailGapState.is_sufficient
        || detailGapState.isSufficient
    );
}

function isProjectReadyForGeneration(project = state.project || {}) {
    const projectStatus = String(project?.status || "");
    const currentStep = String(project?.currentStep || "");
    const activeBriefVersionId = String(project?.activeBriefVersionId || "").trim();
    return projectStatus === "BRIEF_APPROVED" && currentStep === "GENERATION" && Boolean(activeBriefVersionId);
}

function shouldAutoFinalizePlanning({ ignoreLoading = false } = {}) {
    if (!isPage("chat") || !state.projectId) {
        return false;
    }
    if (!ignoreLoading && state.loading?.active) {
        return false;
    }
    if (isProjectReadyForGeneration(state.project)) {
        return false;
    }
    if (!getPlanningReadyToFinalize(state.planning)) {
        return false;
    }
    const planningSessionId = String(state.planning?.planningSessionId || "");
    return Boolean(planningSessionId && planningAutoFinalizeSessionId !== planningSessionId);
}

async function maybeAutoFinalizePlanning(options = {}) {
    if (!shouldAutoFinalizePlanning(options)) {
        return false;
    }
    planningAutoFinalizeSessionId = String(state.planning?.planningSessionId || "");
    traceAgentFlow("planning:auto-finalize-ready", {
        planningSessionId: planningAutoFinalizeSessionId,
        reason: "ready_to_finalize"
    }, { dedupe: false });
    try {
        await finalizePlanning({ skipFlush: true });
    } catch (error) {
        planningAutoFinalizeSessionId = "";
        throw error;
    }
    return true;
}

async function submitPlanningQuestionAnswer(answer) {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    const questionId = String(answer?.questionId || "").trim();
    const slotKey = String(answer?.slotKey || questionId).trim();
    const questionTitle = String(answer?.questionTitle || "기획 질문").trim();
    const optionId = String(answer?.optionId || "").trim();
    const optionLabel = String(answer?.optionLabel || "").trim();
    const optionValue = String(answer?.optionValue || optionLabel).trim();
    const customValue = String(answer?.customValue || "").trim();
    const answerType = String(answer?.answerType || answer?.answer_type || "single_select").trim();
    const fieldValues = answer?.fieldValues && typeof answer.fieldValues === "object" ? answer.fieldValues : {};
    const formAnswerLabel = answerType === "form" ? summarizePlanningFieldValues(fieldValues) : "";
    const answerLabel = customValue || formAnswerLabel || optionLabel;
    if (!questionId || !answerLabel) {
        throw new Error("선택한 PT.1 답변 정보를 확인할 수 없습니다.");
    }

    setLoadingState(true, "선택한 답변을 기획 엔진에 반영하는 중입니다.", {
        action: "planning-submit-message",
        scope: currentPageName()
    });
    try {
        const message = buildPlanningOptionDraft(questionTitle, answerLabel);
        traceAgentFlow("planning:pt1-answer-submit", {
            questionId,
            slotKey,
            answerType,
            optionId,
            answerLength: answerLabel.length,
            fieldKeys: Object.keys(fieldValues || {})
        }, { dedupe: false });
        const response = await apiRequest(`/projects/${state.projectId}/planning/messages`, {
            method: "POST",
            body: {
                message,
                messageType: "slot_answer",
                payload: {
                    question_id: questionId,
                    question_title: questionTitle,
                    slot_key: slotKey,
                    selected_option_id: optionId,
                    selected_option_label: optionLabel,
                    selected_option_value: optionValue,
                    custom_value: customValue || null,
                    answer_type: answerType,
                    field_values: answerType === "form" ? fieldValues : null,
                    answer_source: "planning_pt1",
                }
            }
        });

        updateState((draft) => {
            draft.planning = response;
            draft.draft.planningMessage = "";
            draft.draft.planningMessageType = "free_text";
            draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
            draft.draft.planningPt1CustomAnswers = draft.draft.planningPt1CustomAnswers || {};
            draft.draft.planningPt1FieldValues = draft.draft.planningPt1FieldValues || {};
            draft.draft.planningPt1Answers[questionId] = answerLabel;
            if (customValue) {
                draft.draft.planningPt1CustomAnswers[questionId] = customValue;
            }
            if (answerType === "form") {
                draft.draft.planningPt1FieldValues[questionId] = Object.fromEntries(
                    Object.entries(fieldValues || {}).map(([key, value]) => [key, String(value || "")])
                );
            }
            draft.error = null;
        });
        traceAgentFlow("planning:pt1-answer-response", {
            questionId,
            responseStatus: response?.planningStatus || null,
            remainingQuestionCount: Array.isArray(response?.clarifyingQuestions) ? response.clarifyingQuestions.length : 0
        }, { dedupe: false });
        await refreshProjectBundle();
        await refreshPlanningBundle();
        setLoadingState(false);
        renderRuntimePage();
    } catch (error) {
        setLoadingState(false);
        throw error;
    }
}

function summarizePlanningFieldValues(fieldValues) {
    const labels = {
        product_name: "상품명",
        product_url: "상품 URL",
        price_point: "가격대",
        key_features: "핵심 기능",
        differentiator: "차별점",
        proof_material: "근거/장면",
    };
    return Object.entries(fieldValues || {})
        .map(([key, value]) => {
            const text = String(value || "").trim();
            return text ? `${labels[key] || key}: ${text}` : "";
        })
        .filter(Boolean)
        .join(" / ");
}

function buildPlanningAngleSelectionMessage(angle) {
    const angleId = String(angle?.angle_id || angle?.angleId || `angle_${getSelectedAngleIndex() + 1}`);
    const title = String(angle?.title || "선택한 기획안").trim();
    const summary = String(angle?.summary || "").trim();
    return [
        "선택한 기획안을 기준으로 기획을 이어가고 싶습니다.",
        `angle_id=${angleId}`,
        `title=${title}`,
        summary ? `summary=${summary}` : "",
        "이 방향을 기준으로 이후 최종 기획안과 대화 흐름을 맞춰 주세요."
    ].filter(Boolean).join("\n");
}

async function submitPlanningAngleSelection() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }

    if (typeof window.agentTestFlushPlanningAutoSubmits === "function") {
        await window.agentTestFlushPlanningAutoSubmits();
        await refreshPlanningBundle();
    }

    if (state.planning?.readyForApproval) {
        updateState((draft) => {
            draft.draft.planningWorkspacePending = false;
            draft.draft.planningWorkspaceReady = false;
            draft.draft.planningMessage = "";
            draft.error = null;
        });
        await refreshProjectBundle();
        await refreshPlanningBundle();
        renderRuntimePage();
        return;
    }

    if (window.AgentTestChatPage?.getPlanningCanFinalize?.(state.planning, window.AgentTestChatPage.buildPlanningBridgeQuestions?.(state.planning, state.draft) || [], state.draft)) {
        await finalizePlanning();
        return;
    }

    const selectedAngle = getSelectedPlanningAngle();
    const angleId = selectedAngle
        ? String(selectedAngle.angle_id || selectedAngle.angleId || `angle_${getSelectedAngleIndex() + 1}`)
        : "";
    const planningSessionId = String(state.planning?.planningSessionId || "");
    if (hasPlanningWorkspaceEntered(state.planning, planningSessionId)) {
        updateState((draft) => {
            const chatStarted = hasPlanningChatStarted(state.planning, planningSessionId);
            draft.draft.planningWorkspacePending = !chatStarted;
            draft.draft.planningWorkspaceReady = chatStarted;
            draft.draft.planningMessage = "";
            draft.draft.committedPlanningAngleId = angleId;
            draft.draft.committedPlanningSessionId = planningSessionId;
            draft.error = null;
        });
        traceAgentFlow("planning:workspace-already-entered", {
            planningSessionId,
            angleId,
            chatStarted: hasPlanningChatStarted(state.planning, planningSessionId)
        });
        renderRuntimePage();
        return;
    }
    if (
        state.draft.committedPlanningAngleId === angleId
        && state.draft.committedPlanningSessionId === planningSessionId
    ) {
        updateState((draft) => {
            const chatStarted = hasPlanningChatStarted(state.planning, planningSessionId);
            draft.draft.planningWorkspacePending = !chatStarted;
            draft.draft.planningWorkspaceReady = chatStarted;
            draft.draft.planningMessage = "";
            draft.error = null;
        });
        traceAgentFlow("planning:workspace-local-pending", {
            planningSessionId,
            angleId,
            reason: "matching committed angle and session"
        });
        renderRuntimePage();
        return;
    }

    const answers = state.draft?.planningPt1Answers || {};
    updateState((draft) => {
        draft.draft.planningWorkspacePending = true;
        draft.draft.planningWorkspaceReady = false;
        draft.draft.planningMessage = "";
        draft.draft.committedPlanningAngleId = angleId;
        draft.draft.committedPlanningSessionId = planningSessionId;
        draft.error = null;
    });

    traceAgentFlow("planning:workspace-enter-submit", {
        planningSessionId,
        angleId,
        answeredQuestionIds: Object.keys(answers),
        answeredCount: Object.keys(answers).length
    }, { dedupe: false });
    const response = await apiRequest(`/projects/${state.projectId}/planning/messages`, {
        method: "POST",
        body: {
            message: buildPlanningPt1CompleteMessage(answers),
            messageType: "planning_workspace_entered",
            payload: {
                answer_source: "planning_pt1",
                planning_session_id: planningSessionId,
                answered_question_ids: Object.keys(answers),
                answered_count: Object.keys(answers).length,
                selected_angle_id: angleId || null,
                event_type: "planning_workspace_entered",
            }
        }
    });

    updateState((draft) => {
        draft.planning = response;
        const activePlanningSessionId = String(response?.planningSessionId || planningSessionId);
        const chatStarted = hasPlanningChatStarted(response, activePlanningSessionId);
        draft.draft.planningWorkspacePending = !chatStarted;
        draft.draft.planningWorkspaceReady = chatStarted;
        draft.draft.planningMessage = "";
        draft.draft.committedPlanningAngleId = angleId;
        draft.draft.committedPlanningSessionId = activePlanningSessionId;
        draft.error = null;
    });
    traceAgentFlow("planning:workspace-enter-response", {
        responseStatus: response?.planningStatus || null,
        activePlanningSessionId: response?.planningSessionId || planningSessionId,
        chatStarted: hasPlanningChatStarted(response, String(response?.planningSessionId || planningSessionId))
    }, { dedupe: false });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    renderRuntimePage();
}

async function finalizePlanning({ skipFlush = false } = {}) {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    if (!skipFlush && typeof window.agentTestFlushPlanningAutoSubmits === "function") {
        await window.agentTestFlushPlanningAutoSubmits();
        await refreshPlanningBundle();
    }
    updateState((draft) => {
        draft.draft.planningWorkspacePending = true;
        draft.draft.planningWorkspaceReady = false;
        draft.draft.planningMessage = "";
        draft.error = null;
    });
    traceAgentFlow("planning:finalize-submit", {
        planningSessionId: state.planning?.planningSessionId || null
    }, { dedupe: false });
    const response = await apiRequest(`/projects/${state.projectId}/planning/messages`, {
        method: "POST",
        body: {
            message: "수집된 PT1/PT2 정보를 바탕으로 최종 기획안 생성을 시작합니다.",
            messageType: "finalize_planning",
            payload: {
                event_type: "finalize_planning",
                planning_session_id: state.planning?.planningSessionId || null,
            }
        }
    });
    updateState((draft) => {
        draft.planning = response;
        draft.draft.planningWorkspacePending = false;
        draft.draft.planningWorkspaceReady = false;
        draft.draft.planningMessage = "";
        draft.error = null;
    });
    traceAgentFlow("planning:finalize-response", {
        responseStatus: response?.planningStatus || null,
        responseReadyForApproval: Boolean(response?.readyForApproval)
    }, { dedupe: false });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    if (state.project?.activeBriefVersionId) {
        updateState((draft) => {
            draft.draft.generationBriefVersionId = state.project.activeBriefVersionId;
        });
    }
    startPagePolling();
    renderRuntimePage();
}

function buildPlanningPt1CompleteMessage(answers) {
    const answerCount = Object.keys(answers || {}).length;
    return [
        "AI 기획 pt.1 질문 답변을 마치고 pt.2 대화 단계로 진입합니다.",
        `answered_count=${answerCount}`,
        "이전 slot_answer payload들을 기준으로 다음 대화와 최종 기획안 생성을 이어가 주세요."
    ].join("\n");
}

function hasPlanningWorkspaceEntered(planning, planningSessionId = "") {
    const messages = Array.isArray(planning?.messages) ? planning.messages : [];
    const expectedSessionId = String(planningSessionId || planning?.planningSessionId || "");
    return messages.some((message) => {
        const type = String(message?.messageType || message?.message_type || "").toLowerCase();
        if (type !== "planning_workspace_entered") {
            return false;
        }
        const payload = message?.payload || {};
        const payloadSessionId = String(payload.planning_session_id || payload.planningSessionId || "");
        return !expectedSessionId || !payloadSessionId || payloadSessionId === expectedSessionId;
    });
}

function hasPlanningChatStarted(planning, planningSessionId = "") {
    const messages = Array.isArray(planning?.messages) ? planning.messages : [];
    const expectedSessionId = String(planningSessionId || planning?.planningSessionId || "");
    let workspaceEnteredIndex = -1;

    for (let index = 0; index < messages.length; index += 1) {
        const message = messages[index];
        const type = String(message?.messageType || message?.message_type || "").toLowerCase();
        if (type !== "planning_workspace_entered") {
            continue;
        }
        const payload = message?.payload || {};
        const payloadSessionId = String(payload.planning_session_id || payload.planningSessionId || "");
        if (!expectedSessionId || !payloadSessionId || payloadSessionId === expectedSessionId) {
            workspaceEnteredIndex = index;
        }
    }

    if (workspaceEnteredIndex < 0) {
        return false;
    }

    for (let index = workspaceEnteredIndex + 1; index < messages.length; index += 1) {
        const message = messages[index];
        const role = String(message?.role || "").toLowerCase();
        const type = String(message?.messageType || message?.message_type || "").toLowerCase();
        const content = String(message?.content || "").trim();
        if (role !== "assistant" || !content) {
            continue;
        }
        if (["planning_summary", "candidate_angles", "system_summary", "refresh_request", "planning_workspace_entered", "slot_answer"].includes(type)) {
            continue;
        }
        return true;
    }

    return false;
}

async function refreshPlanningOptions() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }

    const response = await apiRequest(`/projects/${state.projectId}/planning/refresh-options`, {
        method: "POST",
        body: {
            refreshMode: state.draft.planningRefreshMode || "more_options"
        }
    });

    updateState((draft) => {
        draft.planning = response;
        draft.briefDetail = null;
        draft.draft.planningWorkspacePending = false;
        draft.draft.planningWorkspaceReady = false;
        draft.draft.planningPt1Answers = {};
        draft.draft.planningPt1CustomAnswers = {};
        draft.draft.planningPt1FieldValues = {};
        draft.draft.selectedAngleIndex = 0;
        draft.draft.committedPlanningAngleId = "";
        draft.draft.committedPlanningSessionId = "";
        draft.draft.generationBriefVersionId = "";
        draft.error = null;
    });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    renderRuntimePage();
}

async function approveBrief() {
    const brief = state.briefDetail || state.briefs[0];
    if (!state.projectId || !brief?.briefVersionId) {
        throw new Error("확정할 최종 기획안이 없습니다.");
    }
    traceAgentFlow("planning:final-plan-approve-start", {
        briefVersionId: brief.briefVersionId || null,
        briefStatus: brief.status || null
    }, { dedupe: false });
    if (brief.status === "APPROVED") {
        updateState((draft) => {
            draft.draft.generationBriefVersionId = brief.briefVersionId;
            draft.error = null;
        });
        traceAgentFlow("planning:final-plan-already-approved", {
            briefVersionId: brief.briefVersionId || null
        }, { dedupe: false });
        window.location.href = `/agent-test-guide.html?projectId=${encodeURIComponent(state.projectId)}`;
        return;
    }
    if (brief.status !== "REVIEW_READY") {
        throw new Error("아직 확정 가능한 최종 기획안이 아닙니다. 기획이 완료된 뒤 다시 시도해 주세요.");
    }

    const approvedBrief = await apiRequest(`/projects/${state.projectId}/briefs/${brief.briefVersionId}/approve`, {
        method: "POST"
    });
    updateState((draft) => {
        draft.briefDetail = approvedBrief;
        draft.draft.generationBriefVersionId = approvedBrief.briefVersionId || draft.draft.generationBriefVersionId;
        draft.generation = null;
    });
    traceAgentFlow("planning:final-plan-approve-response", {
        briefVersionId: approvedBrief?.briefVersionId || brief.briefVersionId,
        briefStatus: approvedBrief?.status || null
    }, { dedupe: false });
    await refreshProjectBundle();
    await refreshBriefsBundle();
    await refreshBriefDetail(approvedBrief.briefVersionId || brief.briefVersionId);
    if (state.project?.currentStep === "GENERATION" || state.project?.status === "BRIEF_APPROVED") {
        window.location.href = `/agent-test-guide.html?projectId=${encodeURIComponent(state.projectId)}`;
        return;
    }
    renderRuntimePage();
}

async function openGenerationGuide() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    await refreshProjectBundle();
    traceAgentFlow("planning:open-guide-start", {
        projectStatus: state.project?.status || null,
        currentStep: state.project?.currentStep || null,
        activeBriefVersionId: state.project?.activeBriefVersionId || null
    }, { dedupe: false });

    if (isProjectReadyForGeneration(state.project)) {
        updateState((draft) => {
            draft.draft.generationBriefVersionId = state.project.activeBriefVersionId || draft.draft.generationBriefVersionId;
            draft.error = null;
        });
        window.location.href = `/agent-test-guide.html?projectId=${encodeURIComponent(state.projectId)}`;
        return;
    }

    await refreshPlanningBundle().catch(() => null);
    if (await maybeAutoFinalizePlanning({ ignoreLoading: true })) {
        return;
    }
    startPagePolling();
    throw new Error("최종 기획안 내부 승인과 촬영가이드 진입 준비가 끝나면 자동으로 이동합니다.");
}

async function requestBriefRevision() {
    const brief = resolveRevisionTargetBrief();
    if (!state.projectId || !brief?.briefVersionId) {
        throw new Error("수정 요청할 최종 기획안이 없습니다.");
    }
    const revisionNote = (state.draft.briefRevisionNote || "").trim();
    if (!revisionNote) {
        throw new Error("수정 요청 메모를 입력해 주세요.");
    }

    await apiRequest(`/projects/${state.projectId}/briefs/${brief.briefVersionId}/revise`, {
        method: "POST",
        body: {
            revisionNote
        }
    });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    await refreshBriefDetail(brief.briefVersionId);
    if (isPage("guide")) {
        window.location.href = `/agent-test-chat.html?projectId=${encodeURIComponent(state.projectId)}`;
        return;
    }
    renderRuntimePage();
}

function resolveRevisionTargetBrief() {
    const preferredBriefId = String(
        state.briefDetail?.briefVersionId
        || state.generation?.briefVersionId
        || state.draft.generationBriefVersionId
        || state.project?.activeBriefVersionId
        || ""
    );
    if (state.briefDetail?.briefVersionId) {
        return state.briefDetail;
    }
    if (preferredBriefId && Array.isArray(state.briefs)) {
        const matched = state.briefs.find((item) => String(item?.briefVersionId || "") === preferredBriefId);
        if (matched) {
            return matched;
        }
    }
    return state.briefs[0];
}

function prepareBriefRevisionFromGeneration(element) {
    const slot = String(element?.getAttribute("data-slot") || "").trim();
    const requestedValue = String(element?.getAttribute("data-requested-value") || "").trim();
    const targetType = String(element?.getAttribute("data-target-type") || "").trim();
    const targetLabel = String(element?.getAttribute("data-target-label") || "").trim();
    const currentNote = String(state.draft.briefRevisionNote || "").trim();
    const nextNote = buildBriefRevisionNoteFromGeneration({
        slot,
        requestedValue,
        targetType,
        targetLabel
    });
    updateState((draft) => {
        draft.draft.briefRevisionNote = mergeRevisionNote(currentNote, nextNote);
        draft.error = null;
    });
}

function buildBriefRevisionNoteFromGeneration({ slot, requestedValue, targetType, targetLabel }) {
    const parts = [];
    if (slot) {
        parts.push(`${humanizeCanonicalSlot(slot)} 방향을 다시 맞춰 주세요.`);
    }
    if (requestedValue) {
        parts.push(`원하는 방향: ${requestedValue}`);
    }
    if (targetType && targetLabel) {
        const labelPrefix = targetType === "scene" ? "우선 수정할 장면" : targetType === "script" ? "우선 수정할 스크립트 축" : "우선 수정 포인트";
        parts.push(`${labelPrefix}: ${targetLabel}`);
    }
    if (!parts.length) {
        parts.push("generation 결과를 바탕으로 최종 기획안을 다시 조정해 주세요.");
    }
    return parts.join("\n");
}

function mergeRevisionNote(currentNote, nextNote) {
    if (!nextNote) {
        return currentNote;
    }
    if (!currentNote) {
        return nextNote;
    }
    if (currentNote.includes(nextNote)) {
        return currentNote;
    }
    return `${currentNote}\n\n${nextNote}`;
}

async function renderRuntimeGuidePage(initial = false) {
    if (
        typeof window.agentTestModernRenderGuidePage === "function"
        && window.agentTestModernRenderGuidePage !== renderRuntimeGuidePage
    ) {
        await window.agentTestModernRenderGuidePage(initial);
        return;
    }
    if (!state.projectId) {
        renderRuntimeMissingProjectPage("generation을 테스트하려면 먼저 project와 최종 기획안이 필요합니다.");
        return;
    }

    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderRuntimeMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }
    if (!state.briefs.length && state.project?.activeBriefVersionId) {
        await refreshBriefsBundle().catch(() => null);
    }
    const generationRequestId = resolveKnownGenerationRequestId();
    if (generationRequestId) {
        await refreshGenerationBundle(generationRequestId).catch(() => null);
    }
    ensureGuideGenerationStarted();
    renderRuntimeFallbackPage({
        eyebrow: "Generation Fallback",
        title: "generation fallback 화면",
        description: "modern-ui generation 렌더러가 없어서 생성 상태와 artifact 요약만 표시합니다.",
        status: state.generation?.generationStatus || "READY",
        message: "실제 생성 제어, 품질 surface, artifact 미리보기 UI는 modern-ui가 담당합니다.",
        items: [
            { title: "brief version", value: state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "없음" },
            { title: "generation mode", value: state.draft.generationMode || "single" },
            { title: "variant count", value: state.draft.variantCount || "1" },
            { title: "generation request", value: state.generation?.generationRequestId || "없음" },
            { title: "selected artifact", value: state.generation?.selectedArtifactType || "GUIDE_JSON" },
            { title: "artifacts", value: String((state.generation?.artifacts || []).length) }
        ]
    });
}

function ensureGuideGenerationStarted() {
    if (!shouldAutoStartGuideGeneration()) {
        return;
    }
    guideAutoGenerationStarted = true;
    window.setTimeout(() => {
        autoStartGuideGeneration().catch((error) => {
            console.error(error);
            updateState((draft) => {
                draft.error = error.message || String(error);
            });
            setLoadingState(false);
            renderRuntimePage();
        });
    }, 0);
}

function shouldAutoStartGuideGeneration() {
    if (!isPage("guide") || !state.projectId || guideAutoGenerationStarted || state.loading?.active) {
        return false;
    }
    if (resolveKnownGenerationRequestId()) {
        return false;
    }
    const projectStatus = String(state.project?.status || "");
    if (isTerminalProjectStatus(projectStatus)) {
        return false;
    }
    return isProjectReadyForGeneration(state.project);
}

async function autoStartGuideGeneration() {
    setLoadingState(true, actionLoadingMessage("generation-auto-create"), {
        action: "generation-auto-create",
        scope: "guide"
    });
    renderRuntimePage();
    try {
        await createGeneration();
    } finally {
        setLoadingState(false);
        renderRuntimePage();
    }
}

window.agentTestEnsureGuideGenerationStarted = ensureGuideGenerationStarted;

async function createGeneration() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }

    const briefVersionId = (state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "").trim();
    const generationMode = (state.draft.generationMode || "single").trim();
    const variantCount = parseIntegerOrNull(state.draft.variantCount) || 1;

    traceAgentFlow("generation:create-submit", {
        briefVersionId: briefVersionId || null,
        generationMode,
        variantCount
    }, { dedupe: false });
    const response = await apiRequest(`/projects/${state.projectId}/generations`, {
        method: "POST",
        body: {
            briefVersionId: briefVersionId || null,
            generationMode,
            variantCount
        }
    });

    updateState((draft) => {
        draft.generation = response;
        draft.draft.generationBriefVersionId = response.briefVersionId || draft.draft.generationBriefVersionId;
        draft.draft.generationRequestId = response.generationRequestId || draft.draft.generationRequestId;
    });
    traceAgentFlow("generation:create-response", {
        generationRequestId: response?.generationRequestId || null,
        generationStatus: response?.generationStatus || null,
        briefVersionId: response?.briefVersionId || null
    }, { dedupe: false });

    await refreshProjectBundle();
    renderRuntimePage();

    if (response.generationRequestId) {
        await refreshGenerationBundle(response.generationRequestId);
    }
    startPagePolling();
}

async function fetchArtifact(artifactType) {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    const generationRequestId = resolveKnownGenerationRequestId();
    if (!generationRequestId) {
        throw new Error("artifact를 불러올 generationRequestId가 없습니다.");
    }
    const artifact = await apiRequest(`/projects/${state.projectId}/generations/${generationRequestId}/artifacts/${artifactType}`, {
        responseType: artifactType === "GUIDE_JSON" ? "json" : "text"
    });
    const preview = artifactType === "GUIDE_JSON" && typeof artifact === "object"
        ? JSON.stringify(artifact, null, 2)
        : String(artifact || "");
    if (typeof window.agentTestModernShowArtifactPreview === "function") {
        window.agentTestModernShowArtifactPreview({
            artifactType,
            preview,
            generationRequestId,
            fetchedAt: new Date().toISOString()
        });
        return;
    }
    alert(preview.slice(0, 3000));
}

function normalizeJwtToken(value) {
    const token = String(value ?? "").trim();
    if (!token) {
        return "";
    }
    return token.replace(/^Bearer\s+/i, "");
}

function renderBenchmarkSummaryCard(title, value) {
    return `
        <div class="metric-card">
            <strong>${escapeHTML(title)}</strong>
            <span>${escapeHTML(value || "")}</span>
        </div>
    `;
}

function setCardValue(card, title, value) {
    const strong = card.querySelector("strong");
    const span = card.querySelector("span");
    if (strong) strong.textContent = title;
    if (span) span.textContent = Array.isArray(value) ? value.join(" · ") : String(value || "");
}

function setSelectionCard(card, title, value) {
    const strong = card.querySelector("strong");
    const p = card.querySelector("p");
    if (strong) strong.textContent = title;
    if (p) p.textContent = Array.isArray(value) ? value.join(" · ") : String(value || "");
}

function fillSummaryCards(cards, items) {
    cards.forEach((card, index) => {
        const item = items[index];
        if (!card || !item) return;
        const strong = card.querySelector("strong");
        const span = card.querySelector("span");
        if (strong) strong.textContent = item.title || "";
        if (span) span.textContent = item.value || "";
    });
}

function fillSceneCards(cards, items) {
    cards.forEach((card, index) => {
        const item = items[index];
        if (!card || !item) return;
        const strong = card.querySelector("strong");
        const p = card.querySelector("p");
        const li = Array.from(card.querySelectorAll("ul li"));
        if (strong) strong.textContent = item.title || "";
        if (p) p.textContent = item.value || "";
        if (li.length) {
            const list = Array.isArray(item.bullets) ? item.bullets : [];
            li.forEach((node, liIndex) => {
                node.textContent = list[liIndex] || "";
            });
        }
    });
}

function fillScriptBlocks(cards, items) {
    cards.forEach((card, index) => {
        const item = items[index];
        if (!card || !item) return;
        const strong = card.querySelector("strong");
        const p = card.querySelector("p");
        const li = Array.from(card.querySelectorAll("ul li"));
        if (strong) strong.textContent = item.title || "";
        if (p) p.textContent = item.value || "";
        if (li.length) {
            const list = Array.isArray(item.bullets) ? item.bullets : [];
            li.forEach((node, liIndex) => {
                node.textContent = list[liIndex] || "";
            });
        }
    });
}

function fillChecklistItems(cards, items) {
    cards.forEach((card, index) => {
        const item = items[index];
        if (!card || !item) return;
        const strong = card.querySelector("strong");
        const span = card.querySelector("span");
        if (strong) strong.textContent = item.title || "";
        if (span) span.textContent = item.value || "";
    });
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

function renderRuntimeCompactObject(value) {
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

function renderTimelineItem(item) {
    return `
        <article class="selection-card">
            <strong>${escapeHTML(item.eventType || "event")}</strong>
            <p>${escapeHTML(item.eventSummary || "")}</p>
            <div class="summary-note">${escapeHTML(formatDateTime(item.createdAt) || "")}</div>
            <pre class="code-block">${escapeHTML(compactJson(item.payload || {}))}</pre>
        </article>
    `;
}

function humanizeStatus(value) {
    if (!value) return "unknown";
    const map = {
        CREATED: "created",
        BENCHMARK_SUBMITTED: "benchmark submitted",
        BENCHMARK_ANALYZING: "benchmark analyzing",
        BENCHMARK_READY: "benchmark ready",
        INTAKE_READY: "intake ready",
        PLANNING_READY: "planning ready",
        PLANNING_IN_PROGRESS: "planning in progress",
        BRIEF_REVIEW_READY: "brief review ready",
        BRIEF_APPROVED: "brief approved",
        GENERATION_IN_PROGRESS: "generation in progress",
        COMPLETED: "completed",
        FAILED: "failed",
        CANCELLED: "cancelled",
        PENDING: "pending",
        PREPARING: "preparing",
        GENERATING_GUIDE: "generating guide",
        GENERATING_SCRIPT: "generating script",
        REVIEWING: "reviewing",
        DRAFT: "draft",
        REVIEW_READY: "review ready",
        APPROVED: "approved",
        SUPERSEDED: "superseded"
    };
    return map[value] || value.toLowerCase().replaceAll("_", " ");
}

function humanizeStep(value) {
    if (!value) return "unknown";
    const map = {
        PROJECT_CREATED: "project created",
        BENCHMARK_INPUT: "benchmark input",
        BENCHMARK_ANALYSIS: "benchmark analysis",
        INTAKE_FORM: "planning setup",
        PLANNING: "planning",
        BRIEF_REVIEW: "brief review",
        GENERATION: "generation",
        RESULT: "result"
    };
    return map[value] || value.toLowerCase().replaceAll("_", " ");
}

function humanizeKey(key) {
    return String(key)
        .replaceAll("_", " ")
        .replace(/([a-z])([A-Z])/g, "$1 $2")
        .replace(/\s+/g, " ")
        .trim();
}

function splitList(value) {
    if (!value) {
        return [];
    }
    return String(value)
        .split(/[\n,]/)
        .map((item) => item.trim())
        .filter(Boolean);
}

function normalizeDraftListValue(value) {
    if (Array.isArray(value)) {
        return value
            .map((item) => String(item || "").trim())
            .filter(Boolean);
    }
    return splitList(value);
}

function parseIntegerOrNull(value) {
    const parsed = Number.parseInt(String(value ?? "").trim(), 10);
    return Number.isNaN(parsed) ? null : parsed;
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

function formatDateTime(value) {
    if (!value) {
        return "";
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return String(value);
    }
    return new Intl.DateTimeFormat("ko-KR", {
        dateStyle: "medium",
        timeStyle: "short"
    }).format(date);
}

function escapeHTML(value) {
    return String(value ?? "")
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;")
        .replaceAll("'", "&#39;");
}

function escapeAttribute(value) {
    return escapeHTML(value).replaceAll("\n", "&#10;");
}

function renderProjectMissingNotice(message) {
    return `
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Project Required</div>
                    <h2>먼저 project가 필요합니다.</h2>
                    <p>${escapeHTML(message)}</p>
                </div>
            </div>
            <div class="button-row">
                <a class="button-primary" href="/agent-test-url.html">benchmark 시작</a>
                <a class="button-ghost" href="/agent-test.html">hub로 돌아가기</a>
            </div>
        </section>
    `;
}

function renderRuntimeMissingProjectPage(message) {
    if (
        typeof window.agentTestModernRenderMissingProjectPage === "function"
        && window.agentTestModernRenderMissingProjectPage !== renderRuntimeMissingProjectPage
    ) {
        window.agentTestModernRenderMissingProjectPage(message);
        return;
    }
    const root = document.querySelector("#agent-test-root") || document.body;
    root.innerHTML = renderProjectMissingNotice(message);
}

async function submitAnalysisRefreshIfNeeded() {
    if (isPage("analysis") && state.benchmark.analysis?.analysisStatus !== "COMPLETED") {
        await refreshBenchmarkBundle().catch(() => null);
    }
}

async function submitPlanningRefreshIfNeeded() {
    if (isPage("chat")) {
        await refreshPlanningBundle().catch(() => null);
    }
}

async function submitGenerationRefreshIfNeeded() {
    const generationRequestId = resolveKnownGenerationRequestId();
    if (isPage("guide") && generationRequestId) {
        await refreshGenerationBundle(generationRequestId).catch(() => null);
    }
}

// Initialize with the current page once state has been hydrated.
setTimeout(() => {
    if (!state.projectId && window.location.search.includes("projectId=")) {
        hydrateProjectIdFromLocation();
    }
}, 0);
