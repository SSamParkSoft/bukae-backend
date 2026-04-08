document.documentElement.classList.add("js");

const API_PREFIX = "/api/v1";
const STORAGE_KEY = "bukae.agent-test.runtime.v1";
const DEFAULT_CATEGORY = "PRODUCT_PROMOTION";
const PAGE_POLL_INTERVAL_MS = 6000;
const ANALYSIS_PROJECT_SYNC_EVERY_POLLS = 3;
const REFERENCE_DIMENSIONS = [
    "structure",
    "edit_style",
    "subtitle_style",
    "tone",
    "hook_idea",
    "demo_style",
    "overall_feel"
];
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
        analysis: null,
        referenceSelection: null
    },
    planning: null,
    briefs: [],
    briefDetail: null,
    generation: null,
    draft: {
        projectTitle: "",
        projectMemo: "",
        testLabel: "",
        jwtToken: "",
        sourceUrl: "",
        requestedReferencePoints: "",
        selectedDimensions: [],
        selectionNotes: "",
        category: DEFAULT_CATEGORY,
        intake: defaultIntakeDraft(),
        planningMessage: "",
        planningMessageType: "free_text",
        planningRefreshMode: "more_options",
        briefRevisionNote: "",
        generationMode: "single",
        variantCount: "1",
        generationBriefVersionId: ""
    },
    loading: false,
    error: null
};

let state = loadState();
let activePoller = null;
let activePollTick = 0;

window.addEventListener("DOMContentLoaded", () => {
    boot().catch((error) => {
        console.error(error);
        renderFatalError(error);
    });
});

window.addEventListener("beforeunload", () => {
    saveState(state);
});

async function boot() {
    wireNavigation();
    hydrateProjectIdFromLocation();
    document.body.classList.add("is-ready");

    if (state.projectId) {
        await refreshHubBundle();
    }

    renderCurrentPage(true);
    startPagePolling();
}

function currentPageName() {
    const path = window.location.pathname;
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

function cloneState(source) {
    return JSON.parse(JSON.stringify(source));
}

function normalizeState(candidate) {
    const draft = candidate && typeof candidate === "object" ? candidate : {};
    return {
        ...cloneState(DEFAULT_STATE),
        ...draft,
        project: draft.project ?? null,
        timeline: Array.isArray(draft.timeline) ? draft.timeline : [],
        benchmark: {
            ...cloneState(DEFAULT_STATE.benchmark),
            ...(draft.benchmark ?? {})
        },
        planning: draft.planning ?? null,
        briefs: Array.isArray(draft.briefs) ? draft.briefs : [],
        briefDetail: draft.briefDetail ?? null,
        generation: draft.generation ?? null,
        draft: {
            ...cloneState(DEFAULT_STATE.draft),
            ...(draft.draft ?? {}),
            selectedDimensions: Array.isArray(draft.draft?.selectedDimensions)
                ? draft.draft.selectedDimensions
                : [],
            intake: {
                ...defaultIntakeDraft(),
                ...(draft.draft?.intake ?? {})
            }
        }
    };
}

function defaultIntakeDraft() {
    return {
        productUrl: "",
        productName: "",
        coreBenefits: "",
        priceOrOffer: "",
        targetCustomer: "",
        faceExposurePlan: "",
        narrationStyle: "",
        targetDurationSec: ""
    };
}

function hydrateProjectIdFromLocation() {
    const params = new URLSearchParams(window.location.search);
    const projectId = params.get("projectId");
    if (projectId && projectId !== state.projectId) {
        updateState((draft) => {
            draft.projectId = projectId;
        });
    }
}

function rememberProjectId(projectId) {
    updateState((draft) => {
        draft.projectId = projectId;
    });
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
        draft.error = null;
    });
    return benchmark;
}

async function refreshPlanningBundle() {
    if (!state.projectId) {
        return null;
    }

    const planning = await apiRequest(`/projects/${state.projectId}/planning`);
    const briefs = await apiRequest(`/projects/${state.projectId}/briefs`);
    updateState((draft) => {
        draft.planning = planning;
        draft.briefs = Array.isArray(briefs) ? briefs : [];
        draft.error = null;
    });
    if (!state.draft.generationBriefVersionId && state.project?.activeBriefVersionId) {
        updateState((draft) => {
            draft.draft.generationBriefVersionId = state.project.activeBriefVersionId;
        });
    }
    return planning;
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
    return generation;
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
            closeProcessModal();
        }
    });
}

async function handleActionClick(name, element) {
    try {
        switch (name) {
            case "process-open":
                openProcessModal();
                break;
            case "process-close":
                closeProcessModal();
                break;
            case "hub-refresh":
                await refreshHubBundle();
                renderCurrentPage();
                break;
            case "hub-clear":
                clearSession();
                break;
            case "hub-clear-token":
                updateState((draft) => {
                    draft.draft.jwtToken = "";
                });
                renderCurrentPage();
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
            case "analysis-submit-reference":
                await submitReferenceSelection();
                break;
            case "analysis-submit-category":
                await submitCategorySelection();
                break;
            case "intake-submit":
                await submitIntake();
                break;
            case "analysis-refresh":
                await refreshBenchmarkBundle();
                renderCurrentPage();
                break;
            case "planning-submit-message":
                await submitPlanningMessage();
                break;
            case "planning-refresh-options":
                await refreshPlanningOptions();
                break;
            case "planning-refresh":
                await refreshPlanningBundle();
                renderCurrentPage();
                break;
            case "brief-approve":
                await approveBrief();
                break;
            case "brief-revise":
                await requestBriefRevision();
                break;
            case "generation-create":
                await createGeneration();
                break;
            case "generation-refresh":
                if (state.generation?.generationRequestId) {
                    await refreshGenerationBundle(state.generation.generationRequestId);
                }
                renderCurrentPage();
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
        renderCurrentPage();
    }
}

function openProcessModal() {
    document.body.classList.add("agent-process-open");
}

function closeProcessModal() {
    document.body.classList.remove("agent-process-open");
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
            renderCurrentPage();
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

    renderCurrentPage();
}

function startPagePolling() {
    stopPagePolling();
    activePollTick = 0;

    const shouldPoll = isPage("hub") || isPage("analysis") || isPage("chat") || isPage("guide");
    if (!shouldPoll) {
        return;
    }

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
                    renderCurrentPage();
                }
            } else if (isPage("analysis")) {
                if (activePollTick % ANALYSIS_PROJECT_SYNC_EVERY_POLLS === 1) {
                    await refreshProjectOnly();
                    if (isTerminalProjectStatus(state.project?.status)) {
                        stopPagePolling();
                        if (previousSignature !== buildPollRenderSignature()) {
                            renderCurrentPage();
                        }
                        return;
                    }
                }
                await refreshBenchmarkBundle();
                if (previousSignature !== buildPollRenderSignature()) {
                    renderCurrentPage();
                }
            } else if (isPage("chat")) {
                await refreshProjectOnly();
                if (isTerminalProjectStatus(state.project?.status)) {
                    stopPagePolling();
                    if (previousSignature !== buildPollRenderSignature()) {
                        renderCurrentPage();
                    }
                    return;
                }
                await refreshPlanningBundle();
                if (previousSignature !== buildPollRenderSignature()) {
                    renderCurrentPage();
                }
            } else if (isPage("guide")) {
                await refreshProjectOnly();
                if (isTerminalProjectStatus(state.project?.status)) {
                    stopPagePolling();
                    if (previousSignature !== buildPollRenderSignature()) {
                        renderCurrentPage();
                    }
                    return;
                }
                if (state.generation?.generationRequestId) {
                    const generation = await refreshGenerationBundle(state.generation.generationRequestId);
                    if (generation && generation.generationStatus === "COMPLETED") {
                        stopPagePolling();
                    }
                }
                if (previousSignature !== buildPollRenderSignature()) {
                    renderCurrentPage();
                }
            }
        } catch (error) {
            console.warn("Polling error", error);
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
        lastTimelineEventType: lastTimelineItem?.eventType || null,
        lastTimelineCreatedAt: lastTimelineItem?.createdAt || null,
    });
}

function stopPagePolling() {
    if (activePoller) {
        window.clearInterval(activePoller);
        activePoller = null;
    }
}

function renderCurrentPage(initial = false) {
    const page = currentPageName();
    if (page === "hub") {
        renderHubPage(initial);
        return;
    }
    if (page === "url") {
        renderUrlPage(initial);
        return;
    }
    if (page === "analysis") {
        renderAnalysisPage(initial);
        return;
    }
    if (page === "chat") {
        renderChatPage(initial);
        return;
    }
    if (page === "guide") {
        renderGuidePage(initial);
    }
}

function renderFatalError(error) {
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

function renderHubPage(initial = false) {
    const root = document.querySelector("#agent-test-root") || document.body;
    const project = state.project;
    const benchmark = state.benchmark.analysis;
    const timeline = state.timeline || [];
    const timelineItems = timeline.slice(0, 6).map(renderTimelineItem).join("");
    const statusLabel = project ? humanizeStatus(project.status) : "새 세션";
    const stepLabel = project ? humanizeStep(project.currentStep) : "PROJECT_CREATED";
    const tokenStatus = normalizeJwtToken(state.draft.jwtToken) ? "설정됨" : "미설정";
    const benchmarkStatus = benchmark?.analysisStatus || (project?.benchmarkUrl ? "PENDING" : "EMPTY");

    root.innerHTML = `
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Agent Test Hub</div>
                    <h2>실제 API와 Temporal 흐름을 확인하는 QA 콘솔</h2>
                    <p>새 project를 시작하거나, 저장된 project 상태를 이어서 확인합니다.</p>
                </div>
                <span class="status-chip ${project ? "is-success" : "is-neutral"}">${escapeHTML(statusLabel)}</span>
            </div>
            <div class="summary-grid">
                <div class="summary-card">
                    <strong>project</strong>
                    <span>${escapeHTML(project?.title || "없음")}</span>
                </div>
                <div class="summary-card">
                    <strong>current step</strong>
                    <span>${escapeHTML(stepLabel)}</span>
                </div>
                <div class="summary-card">
                    <strong>benchmark</strong>
                    <span>${escapeHTML(project?.benchmarkUrl || state.draft.sourceUrl || "미제출")}</span>
                </div>
                <div class="summary-card">
                    <strong>active brief</strong>
                    <span>${escapeHTML(project?.activeBriefVersionId || "없음")}</span>
                </div>
                <div class="summary-card">
                    <strong>jwt token</strong>
                    <span>${escapeHTML(tokenStatus)}</span>
                </div>
            </div>
            <div class="button-row">
                <button class="button-primary" type="button" data-agent-action="project-start-fresh">새 project로 시작</button>
                ${canCancelCurrentProject()
                    ? '<button class="button-ghost" type="button" data-agent-action="project-cancel">현재 project 취소</button>'
                    : '<a class="button-ghost" href="/agent-test-url.html" data-agent-skip-project-id="true">benchmark 화면 열기</a>'}
                <button class="button-ghost" type="button" data-agent-action="hub-refresh">현재 project 새로고침</button>
                <button class="button-ghost" type="button" data-agent-action="hub-clear">세션 초기화</button>
            </div>
        </section>
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Authentication</div>
                    <h2>JWT 토큰 입력</h2>
                    <p>입력한 토큰은 이후 모든 실제 API 요청의 Authorization 헤더로 사용됩니다.</p>
                </div>
                <span class="status-chip ${normalizeJwtToken(state.draft.jwtToken) ? "is-success" : "is-warning"}">${escapeHTML(tokenStatus)}</span>
            </div>
            <div class="field-group is-span-2">
                <label class="field-label" for="agent-jwt-token">JWT 토큰</label>
                <textarea class="field-textarea" id="agent-jwt-token" rows="4" placeholder="Bearer 없이 raw JWT를 붙여넣어도 됩니다.">${escapeHTML(state.draft.jwtToken || "")}</textarea>
            </div>
            <div class="button-row">
                <button class="button-ghost" type="button" data-agent-action="hub-clear-token">토큰 지우기</button>
                <span class="summary-note">토큰은 sessionStorage에만 저장됩니다.</span>
            </div>
        </section>
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Project Summary</div>
                    <h2>현재 상태</h2>
                    <p>브라우저 상태와 backend projection을 함께 보여줍니다.</p>
                </div>
            </div>
            <div class="grid-2">
                <div class="mini-card"><strong>project id</strong><span>${escapeHTML(state.projectId || "없음")}</span></div>
                <div class="mini-card"><strong>workflow id</strong><span>${escapeHTML(project?.activeWorkflowId || "없음")}</span></div>
                <div class="mini-card"><strong>run id</strong><span>${escapeHTML(project?.activeRunId || "없음")}</span></div>
                <div class="mini-card"><strong>last summary</strong><span>${escapeHTML(project?.lastSummary || "없음")}</span></div>
            </div>
        </section>
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Benchmark Analysis</div>
                    <h2>분석 결과 요약</h2>
                    <p>현재 project에 연결된 최신 benchmark analysis 결과를 표시합니다.</p>
                </div>
                <span class="status-chip ${benchmark?.readyForReferenceSelection ? "is-success" : benchmarkStatus === "EMPTY" ? "is-neutral" : "is-warning"}">${escapeHTML(benchmarkStatus)}</span>
            </div>
            <div class="grid-2">
                <div class="mini-card"><strong>훅 타입</strong><span>${escapeHTML(benchmark?.hookSummary || benchmark?.videoTypeGuess || "분석 대기")}</span></div>
                <div class="mini-card"><strong>컷 리듬</strong><span>${escapeHTML(benchmark?.editPace || benchmark?.benchmarkDna?.edit_pace || "분석 대기")}</span></div>
                <div class="mini-card"><strong>설득 구조</strong><span>${escapeHTML(benchmark?.persuasionStructureSummary || "분석 대기")}</span></div>
                <div class="mini-card"><strong>다음 단계</strong><span>${escapeHTML(benchmark?.readyForReferenceSelection ? "reference selection 가능" : "analysis pending")}</span></div>
            </div>
            <div class="summary-grid">
                <div class="summary-card">
                    <strong>source</strong>
                    <span>${escapeHTML(benchmark?.benchmarkProfile?.source_label || benchmark?.benchmarkProfile?.sourceUrl || project?.benchmarkUrl || "없음")}</span>
                </div>
                <div class="summary-card">
                    <strong>analysis version</strong>
                    <span>${escapeHTML(benchmark?.analysisVersion || "없음")}</span>
                </div>
                <div class="summary-card">
                    <strong>target audience</strong>
                    <span>${escapeHTML(benchmark?.targetAudienceGuess || "분석 대기")}</span>
                </div>
                <div class="summary-card">
                    <strong>completed at</strong>
                    <span>${escapeHTML(benchmark?.completedAt || "분석 대기")}</span>
                </div>
            </div>
        </section>
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Timeline</div>
                    <h2>최근 이벤트</h2>
                    <p>실제 backend timeline projection을 그대로 확인합니다.</p>
                </div>
            </div>
            <div class="timeline-list">${timelineItems || "<div class=\"summary-note\">아직 이벤트가 없습니다.</div>"}</div>
        </section>
    `;

    bindHubPage();
}

function bindHubPage() {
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

    bindDraftInput(document.querySelector("#agent-jwt-token"), "jwtToken");
}

function renderUrlPage(initial = false) {
    const form = document.querySelector('form[data-agent-flow]');
    const input = document.querySelector('input[name="sourceUrl"]');
    if (!form || !input) {
        return;
    }

    if (!document.querySelector('[data-agent-block="project-meta"]')) {
        form.insertAdjacentHTML("beforebegin", buildProjectMetaPanel());
    }

    if (initial) {
        input.value = state.draft.sourceUrl || input.value || "";
    }

    bindProjectMetaInputs();
    bindUrlForm(form, input);
    renderUrlSidebar();
}

function bindProjectMetaInputs() {
    const title = document.querySelector("#agent-project-title");
    const memo = document.querySelector("#agent-project-memo");
    const label = document.querySelector("#agent-test-label");
    const refs = document.querySelector("#agent-requested-reference-points");

    bindDraftInput(title, "projectTitle");
    bindDraftInput(memo, "projectMemo");
    bindDraftInput(label, "testLabel");
    bindDraftInput(refs, "requestedReferencePoints");
}

function bindUrlForm(form, input) {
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

async function ensureProjectForUrl(sourceUrl) {
    if (shouldReuseCurrentProject()) {
        return state.project;
    }

    const payload = {
        title: normalizeProjectTitle(state.draft.projectTitle || "project"),
        memo: null,
        testLabel: null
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
                <div class="field-group">
                    <label class="field-label" for="agent-test-label">테스트 라벨</label>
                    <input class="field-input" id="agent-test-label" type="text" value="${escapeAttribute(state.draft.testLabel || `agent-${Date.now()}`)}" placeholder="qa-e2e-01">
                </div>
                <div class="field-group is-span-2">
                    <label class="field-label" for="agent-project-memo">메모</label>
                    <textarea class="field-textarea" id="agent-project-memo" rows="3" placeholder="실험 목적이나 확인 포인트를 적어주세요.">${escapeHTML(state.draft.projectMemo || "agent-test production console")}</textarea>
                </div>
                <div class="field-group is-span-2">
                    <label class="field-label" for="agent-requested-reference-points">초기 참고 포인트</label>
                    <textarea class="field-textarea" id="agent-requested-reference-points" rows="2" placeholder="hook, proof, CTA">${escapeHTML(state.draft.requestedReferencePoints || "hook, proof")}</textarea>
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

async function renderAnalysisPage(initial = false) {
    if (!state.projectId) {
        renderMissingProjectPage("benchmark를 테스트하려면 먼저 project를 만들어야 합니다.");
        return;
    }

    if (!state.benchmark.analysis) {
        await refreshBenchmarkBundle().catch(() => null);
    }
    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }

    renderBenchmarkSummary();
    renderReferenceSelectionPanel();
    renderCategoryAndIntakePanel();
    renderAnalysisFooter();
    renderAnalysisSidebar();

    bindAnalysisForms();
}

function renderBenchmarkSummary() {
    const benchmark = state.benchmark.analysis;
    const submission = state.benchmark.submission;
    const metrics = Array.from(document.querySelectorAll(".metric-card"));
    const selections = Array.from(document.querySelectorAll(".selection-card"));
    const pills = Array.from(document.querySelectorAll(".list-pills span"));
    const summaryPills = Array.from(document.querySelectorAll(".summary-box .list-pills span"));
    const summaryNote = document.querySelector(".summary-note");
    const sectionHeadParagraph = document.querySelector(".analysis-scroll .glass-card .section-head p");
    const handoffParagraph = document.querySelectorAll(".analysis-scroll .glass-card .section-head p")[2];

    if (metrics[0]) {
        setCardValue(metrics[0], "훅 타입", benchmark?.hookSummary || benchmark?.videoTypeGuess || "분석 대기");
    }
    if (metrics[1]) {
        setCardValue(metrics[1], "컷 리듬", benchmark?.editPace || "분석 대기");
    }
    if (metrics[2]) {
        setCardValue(metrics[2], "설득 구조", benchmark?.persuasionStructureSummary || "분석 대기");
    }

    if (selections[0]) {
        setSelectionCard(selections[0], "가져갈 포인트", benchmark?.adaptableElements || benchmark?.requestedReferencePoints || []);
    }
    if (selections[1]) {
        setSelectionCard(selections[1], "피할 포인트", benchmark?.doNotCopyElements || benchmark?.riskReport?.do_not_copy_elements || []);
    }

    if (pills.length >= 4) {
        pills[0].textContent = benchmark?.benchmarkProfile?.tone || benchmark?.videoTypeGuess || "benchmark";
        pills[1].textContent = benchmark?.benchmarkProfile?.hook || benchmark?.hookSummary || "hook";
        pills[2].textContent = benchmark?.benchmarkDna?.edit_pace || benchmark?.editPace || "pace";
        pills[3].textContent = benchmark?.riskReport?.cta_risk || benchmark?.targetAudienceGuess || "cta";
    }

    if (summaryPills.length >= 4) {
        summaryPills[0].textContent = state.draft.category;
        summaryPills[1].textContent = benchmark?.targetAudienceGuess || state.project?.title || "타겟";
        summaryPills[2].textContent = benchmark?.analysisVersion || "analysis";
        summaryPills[3].textContent = state.project?.currentStep ? humanizeStep(state.project.currentStep) : "REFERENCE_SELECTION";
    }

    if (summaryNote) {
        summaryNote.textContent = state.project?.lastSummary || "reference selection과 intake를 실제 backend로 제출할 수 있습니다.";
    }

    if (sectionHeadParagraph) {
        sectionHeadParagraph.textContent = "실제 benchmark analysis 결과를 읽고, reference selection과 intake로 이어갑니다.";
    }

    if (handoffParagraph) {
        handoffParagraph.textContent = "다음 화면에서는 선택한 reference와 intake를 바탕으로 planning이 시작됩니다.";
    }
}

function renderReferenceSelectionPanel() {
    const analysisScroll = document.querySelector(".analysis-scroll");
    if (!analysisScroll) {
        return;
    }

    let section = analysisScroll.querySelector('[data-agent-block="reference-selection"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "reference-selection";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Reference Selection</div>
                    <h2>참고 요소 선택</h2>
                    <p>Backend가 허용하는 구조를 그대로 선택합니다.</p>
                </div>
                <span class="status-chip is-neutral">project ready</span>
            </div>
            <div class="chip-row" data-agent-role="reference-dimensions"></div>
            <div class="field-group is-span-2">
                <label class="field-label" for="agent-reference-notes">선택 메모</label>
                <textarea class="field-textarea" id="agent-reference-notes" rows="3" placeholder="구조와 자막 리듬은 참고하되 문구는 바꾸고 싶음">${escapeHTML(state.draft.selectionNotes || "")}</textarea>
            </div>
            <div class="button-row">
                <button class="button-primary" type="button" data-agent-action="analysis-submit-reference">reference selection 제출</button>
                <button class="button-ghost" type="button" data-agent-action="analysis-refresh">분석 새로고침</button>
            </div>
        `;
        const planningHandOff = analysisScroll.querySelector(".analysis-scroll .glass-card:last-of-type") || analysisScroll.querySelector(".summary-box")?.closest(".glass-card");
        if (planningHandOff && planningHandOff.parentElement === analysisScroll) {
            analysisScroll.insertBefore(section, planningHandOff);
        } else {
            analysisScroll.appendChild(section);
        }
    }

    const chipHost = section.querySelector('[data-agent-role="reference-dimensions"]');
    if (chipHost) {
        chipHost.innerHTML = REFERENCE_DIMENSIONS.map((dimension) => {
            const active = state.draft.selectedDimensions.includes(dimension);
            return `
                <button type="button" class="chip ${active ? "is-active" : ""}" data-dimension="${escapeAttribute(dimension)}" aria-pressed="${active ? "true" : "false"}">${escapeHTML(dimension)}</button>
            `;
        }).join("");
        chipHost.querySelectorAll("button[data-dimension]").forEach((button) => {
            button.addEventListener("click", () => {
                const dimension = button.getAttribute("data-dimension");
                updateState((draft) => {
                    const current = new Set(draft.draft.selectedDimensions);
                    if (current.has(dimension)) {
                        current.delete(dimension);
                    } else {
                        current.add(dimension);
                    }
                    draft.draft.selectedDimensions = Array.from(current);
                });
                renderReferenceSelectionPanel();
            });
        });
    }

    const notes = document.querySelector("#agent-reference-notes");
    bindDraftInput(notes, "selectionNotes");

    const statusChip = section.querySelector(".status-chip");
    if (statusChip) {
        statusChip.textContent = state.benchmark.analysis?.readyForReferenceSelection ? "analysis ready" : "analysis pending";
        statusChip.className = `status-chip ${state.benchmark.analysis?.readyForReferenceSelection ? "is-success" : "is-warning"}`;
    }
}

function renderCategoryAndIntakePanel() {
    const analysisScroll = document.querySelector(".analysis-scroll");
    if (!analysisScroll) {
        return;
    }

    let section = analysisScroll.querySelector('[data-agent-block="intake-form"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "intake-form";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Category & Intake</div>
                    <h2>실제 intake 제출</h2>
                    <p>현재 backend는 PRODUCT_PROMOTION만 정식 지원합니다.</p>
                </div>
            </div>
            <div class="chip-row" data-agent-role="category-chips">
                <button type="button" class="chip is-active" data-category="${DEFAULT_CATEGORY}">${DEFAULT_CATEGORY}</button>
            </div>
            <div class="grid-2" data-agent-role="intake-fields"></div>
            <div class="button-row">
                <button class="button-primary" type="button" data-agent-action="analysis-submit-category">category 선택</button>
                <button class="button-primary" type="button" data-agent-action="analysis-submit-intake">intake 제출</button>
            </div>
        `;
        const planningHandOff = analysisScroll.querySelector(".summary-box")?.closest(".glass-card");
        if (planningHandOff && planningHandOff.parentElement === analysisScroll) {
            analysisScroll.insertBefore(section, planningHandOff);
        } else {
            analysisScroll.appendChild(section);
        }
    }

    const categoryHost = section.querySelector('[data-agent-role="category-chips"]');
    if (categoryHost) {
        categoryHost.querySelectorAll("button[data-category]").forEach((button) => {
            button.addEventListener("click", () => {
                const category = button.getAttribute("data-category");
                updateState((draft) => {
                    draft.draft.category = category;
                });
                renderCategoryAndIntakePanel();
            });
        });
    }

    const fieldsHost = section.querySelector('[data-agent-role="intake-fields"]');
    if (fieldsHost) {
        fieldsHost.innerHTML = buildIntakeFieldMarkup(state.draft.intake);
        bindIntakeFieldInputs();
    }
}

function buildIntakeFieldMarkup(intake) {
    const fields = [
        { id: "agent-intake-product-url", key: "productUrl", label: "상품 URL", type: "input", span: 2 },
        { id: "agent-intake-product-name", key: "productName", label: "상품명", type: "input" },
        { id: "agent-intake-one-line", key: "oneLineIntro", label: "한 줄 소개", type: "input" },
        { id: "agent-intake-core-problem", key: "coreProblem", label: "핵심 문제", type: "textarea", span: 2 },
        { id: "agent-intake-core-benefits", key: "coreBenefits", label: "핵심 장점", type: "textarea", span: 2 },
        { id: "agent-intake-proof-points", key: "proofPoints", label: "신뢰 근거", type: "textarea", span: 2 },
        { id: "agent-intake-price-offer", key: "priceOrOffer", label: "가격/혜택", type: "input" },
        { id: "agent-intake-target-customer", key: "targetCustomer", label: "타겟 고객", type: "input" },
        { id: "agent-intake-cta-goal", key: "ctaGoal", label: "CTA 목표", type: "input" },
        { id: "agent-intake-face-exposure", key: "faceExposurePlan", label: "얼굴 노출 계획", type: "input" },
        { id: "agent-intake-narration", key: "narrationStyle", label: "나레이션 방식", type: "input" },
        { id: "agent-intake-duration", key: "targetDurationSec", label: "목표 길이(초)", type: "input" },
        { id: "agent-intake-must-include", key: "mustIncludePhrases", label: "꼭 넣고 싶은 문구", type: "textarea", span: 2 },
        { id: "agent-intake-avoid", key: "avoidPhrases", label: "피하고 싶은 표현", type: "textarea", span: 2 }
    ];

    return fields.map((field) => {
        const value = intake[field.key] || "";
        if (field.type === "textarea") {
            return `
                <div class="field-group ${field.span === 2 ? "is-span-2" : ""}">
                    <label class="field-label" for="${field.id}">${escapeHTML(field.label)}</label>
                    <textarea class="field-textarea" id="${field.id}" rows="3" placeholder="${escapeAttribute(field.label)}">${escapeHTML(value)}</textarea>
                </div>
            `;
        }
        return `
            <div class="field-group ${field.span === 2 ? "is-span-2" : ""}">
                <label class="field-label" for="${field.id}">${escapeHTML(field.label)}</label>
                <input class="field-input" id="${field.id}" type="text" value="${escapeAttribute(value)}" placeholder="${escapeAttribute(field.label)}">
            </div>
        `;
    }).join("");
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

    const value = getDraftValue(path);
    if (value !== undefined && value !== null && element.value !== String(value)) {
        element.value = String(value);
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

function bindAnalysisForms() {
    const notes = document.querySelector("#agent-reference-notes");
    bindDraftInput(notes, "selectionNotes");
}

async function submitReferenceSelection() {
    if (!state.projectId || !state.benchmark.analysis?.benchmarkAnalysisId) {
        throw new Error("reference selection을 제출할 준비가 되지 않았습니다.");
    }
    const selectedDimensions = state.draft.selectedDimensions.length ? state.draft.selectedDimensions : [REFERENCE_DIMENSIONS[0]];
    const response = await apiRequest(`/projects/${state.projectId}/reference-selection`, {
        method: "POST",
        body: {
            selectedDimensions,
            selectionNotes: state.draft.selectionNotes || ""
        }
    });
    updateState((draft) => {
        draft.benchmark.referenceSelection = response;
    });
    await refreshProjectBundle();
    await refreshBenchmarkBundle();
    renderCurrentPage();
}

async function submitCategorySelection() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }
    const response = await apiRequest(`/projects/${state.projectId}/category`, {
        method: "POST",
        body: {
            category: state.draft.category || DEFAULT_CATEGORY
        }
    });
    updateState((draft) => {
        draft.draft.category = response.category || state.draft.category;
    });
    await refreshProjectBundle();
    renderCurrentPage();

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
    const response = await apiRequest(`/projects/${state.projectId}/intake`, {
        method: "POST",
        body: {
            category: state.draft.category || DEFAULT_CATEGORY,
            payload
        }
    });

    updateState((draft) => {
        draft.benchmark.referenceSelection = draft.benchmark.referenceSelection || null;
    });

    await refreshProjectBundle();
    await refreshPlanningBundle().catch(() => null);
    renderCurrentPage();

    document.body.classList.add("is-leaving");
    window.setTimeout(() => {
        window.location.href = `/agent-test-chat.html?projectId=${encodeURIComponent(state.projectId)}`;
    }, 140);
}

function buildIntakePayload(intake) {
    return {
        productUrl: intake.productUrl || "",
        productName: intake.productName || "",
        coreBenefits: splitList(intake.coreBenefits),
        priceOrOffer: intake.priceOrOffer || "",
        targetCustomer: intake.targetCustomer || "",
        faceExposurePlan: intake.faceExposurePlan || "",
        narrationStyle: intake.narrationStyle || "",
        targetDurationSec: parseIntegerOrNull(intake.targetDurationSec)
    };
}

async function renderChatPage(initial = false) {
    if (!state.projectId) {
        renderMissingProjectPage("planning을 보려면 먼저 project와 intake가 필요합니다.");
        return;
    }

    if (!state.planning) {
        await refreshPlanningBundle().catch(() => null);
    }
    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }

    renderPlanningOverview();
    renderPlanningConversation();
    renderBriefPanel();
    bindChatForms();
}

function renderPlanningOverview() {
    const planning = state.planning;
    const referenceLabel = document.querySelector(".overlay-border .text-wrapper-9");
    const assistantLead = document.querySelector(".agent .p");
    const assistantReply = document.querySelector(".agent-2 .text-wrapper-26");
    const selectedChip = document.querySelector(".button-9");
    const promptInput = document.querySelector(".text-wrapper-14");
    const buttons = [
        document.querySelector(".button-2"),
        document.querySelector(".button-3"),
        document.querySelector(".button-4"),
        document.querySelector(".button-5"),
        document.querySelector(".button-6"),
        document.querySelector(".button-7"),
        document.querySelector(".button-8")
    ].filter(Boolean);
    const referenceTitle = document.querySelector(".overlay-border .text-wrapper-8");
    const videoStatsLabels = Array.from(document.querySelectorAll(".container-2 .text-wrapper-11"));
    const videoStatsValues = Array.from(document.querySelectorAll(".container-2 .text-wrapper-12"));

    const benchmark = state.benchmark.analysis;
    if (referenceLabel) {
        referenceLabel.textContent = benchmark?.benchmarkProfile?.source_label || benchmark?.benchmarkProfile?.sourceUrl || state.benchmark.submission?.normalizedSourceUrl || "benchmark";
    }
    if (referenceTitle) {
        referenceTitle.textContent = benchmark?.benchmarkProfile?.title || state.benchmark.submission?.sourceUrl || "벤치마킹 영상";
    }
    if (videoStatsValues[0]) videoStatsValues[0].textContent = benchmark?.benchmarkProfile?.duration || "—";
    if (videoStatsValues[1]) videoStatsValues[1].textContent = benchmark?.benchmarkProfile?.views || "—";
    if (videoStatsValues[2]) videoStatsValues[2].textContent = benchmark?.benchmarkProfile?.likes || "—";
    if (videoStatsValues[3]) videoStatsValues[3].textContent = benchmark?.benchmarkProfile?.cuts || "—";
    if (videoStatsValues[4]) videoStatsValues[4].textContent = benchmark?.benchmarkProfile?.avgCut || "—";

    if (videoStatsLabels[0]) videoStatsLabels[0].textContent = "길이";
    if (videoStatsLabels[1]) videoStatsLabels[1].textContent = "조회수";
    if (videoStatsLabels[2]) videoStatsLabels[2].textContent = "좋아요";
    if (videoStatsLabels[3]) videoStatsLabels[3].textContent = "컷 수";
    if (videoStatsLabels[4]) videoStatsLabels[4].textContent = "평균 컷 길이";

    if (assistantLead) {
        assistantLead.innerHTML = [
            "<span class=\"text-wrapper-20\">실제 planning 데이터가 </span>",
            `<span class=\"text-wrapper-21\">${escapeHTML(planning?.planningStatus || "PENDING")} 상태로 로드되었습니다. <br>${escapeHTML(planning?.latestSummary || "planning 결과를 기다리는 중입니다.")}</span>`
        ].join("");
    }

    const selectedAngle = getSelectedPlanningAngle();
    if (assistantReply) {
        assistantReply.innerHTML = buildPlanningReply(selectedAngle, state.draft.planningMessage);
    }

    if (selectedChip) {
        selectedChip.innerHTML = [
            '<div class="container-2"><div class="text-wrapper-22">🧭</div></div>',
            `<div class="container-2"><div class="strong-2">${escapeHTML(selectedAngle?.title || "selected angle")}</div></div>`
        ].join("");
    }

    if (promptInput) {
        promptInput.value = state.draft.planningMessage || promptInput.value || "";
    }

    buttons.forEach((button, index) => {
        const angle = planning?.candidateAngles?.[index];
        if (!angle) {
            button.classList.add("is-empty");
            return;
        }
        button.innerHTML = renderPlanningAngleButton(angle, index === getSelectedAngleIndex());
        button.dataset.angleIndex = String(index);
        button.setAttribute("aria-pressed", index === getSelectedAngleIndex() ? "true" : "false");
        if (!button.dataset.bound) {
            button.dataset.bound = "1";
            button.addEventListener("click", () => {
                updateState((draft) => {
                    draft.draft.selectedAngleIndex = index;
                });
                renderCurrentPage();
            });
        }
    });

    if (document.querySelector(".overlay .button")) {
        document.querySelector(".overlay .button").setAttribute("aria-label", "분석 화면으로 돌아가기");
    }
}

function renderPlanningReply(selectedAngle, message) {
    const messageCopy = message && message.trim()
        ? `“${escapeHTML(message.trim())}” 기준으로 다시 묶어보겠습니다.`
        : "좋습니다. 현재 planning 결과를 기반으로 brief review와 generation 준비를 이어가겠습니다.";
    return [
        "<span class=\"text-wrapper-20\">실제 planning 응답으로 </span>",
        `<span class="text-wrapper-21">${messageCopy}<br>${escapeHTML(selectedAngle?.summary || selectedAngle?.title || "선택된 angle")} 중심으로 검토를 이어갑니다.</span>`
    ].join("");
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

function renderPlanningAngleButton(angle, active) {
    const title = guessObjectTitle(angle, ["title", "name", "angle_title", "label", "summary"]) || "angle";
    const summary = guessObjectTitle(angle, ["summary", "description", "rationale", "why_it_works", "body"]) || compactValue(angle);
    const emoji = angle?.emoji || "✦";
    const style = active ? "button-active" : "";
    return `
        <div class="${style}">
            <div class="container-2"><div class="text-wrapper-25">${escapeHTML(emoji)}</div></div>
            <div class="container-10">
                <p class="strong">
                    <span class="text-wrapper-23">${escapeHTML(title)}</span>
                    <span class="text-wrapper-24"> — ${escapeHTML(summary)}</span>
                </p>
            </div>
        </div>
    `;
}

function renderPlanningConversation() {
    const planning = state.planning;
    const buttons = document.querySelectorAll(".button-2, .button-3, .button-4, .button-5, .button-6, .button-7, .button-8");
    const transcriptHost = ensurePlanningTranscriptSection();
    if (transcriptHost) {
        const messages = Array.isArray(planning?.messages) ? planning.messages : [];
        transcriptHost.innerHTML = messages.map(renderPlanningMessage).join("") || "<div class=\"summary-note\">아직 planning message가 없습니다.</div>";
    }

    if (buttons.length === 0) {
        return;
    }

    buttons.forEach((button, index) => {
        const angle = planning?.candidateAngles?.[index];
        if (!angle) {
            return;
        }
        button.classList.toggle("is-active", index === getSelectedAngleIndex());
    });
}

function ensurePlanningTranscriptSection() {
    const overlay = document.querySelector(".overlay");
    if (!overlay) {
        return null;
    }

    let section = overlay.querySelector('[data-agent-block="planning-transcript"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "planning-transcript";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Planning Transcript</div>
                    <h2>실제 planning 메시지</h2>
                    <p>backend가 저장한 planning message와 assistant summary를 그대로 보여줍니다.</p>
                </div>
            </div>
            <div class="grid-2" data-agent-role="planning-messages"></div>
        `;
        overlay.appendChild(section);
    }
    return section.querySelector('[data-agent-role="planning-messages"]');
}

function renderPlanningMessage(message) {
    const title = [
        message.role || "assistant",
        message.messageType || "message"
    ].filter(Boolean).join(" · ");
    return `
        <article class="selection-card">
            <strong>${escapeHTML(title)}</strong>
            <p>${escapeHTML(message.content || "")}</p>
            <div class="summary-note">${escapeHTML(formatDateTime(message.createdAt) || "")}</div>
        </article>
    `;
}

function renderBriefPanel() {
    const overlay = document.querySelector(".overlay");
    if (!overlay) {
        return;
    }

    let section = overlay.querySelector('[data-agent-block="brief-panel"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "brief-panel";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Brief Review</div>
                    <h2>브리프 검토</h2>
                    <p>planning 결과로 만들어진 brief를 승인하거나 수정 요청할 수 있습니다.</p>
                </div>
                <span class="status-chip is-neutral">brief</span>
            </div>
            <div class="grid-2" data-agent-role="brief-list"></div>
            <div class="grid-2" data-agent-role="brief-detail"></div>
            <div class="field-group is-span-2">
                <label class="field-label" for="agent-brief-revision-note">수정 요청 메모</label>
                <textarea class="field-textarea" id="agent-brief-revision-note" rows="3" placeholder="CTA를 더 직접적으로 바꿔줘">${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
            </div>
            <div class="button-row">
                <button class="button-primary" type="button" data-agent-action="brief-approve">brief 승인</button>
                <button class="button-ghost" type="button" data-agent-action="brief-revise">brief 수정 요청</button>
            </div>
        `;
        overlay.appendChild(section);
    }

    const listHost = section.querySelector('[data-agent-role="brief-list"]');
    const detailHost = section.querySelector('[data-agent-role="brief-detail"]');
    const briefs = Array.isArray(state.briefs) ? state.briefs : [];

    if (listHost) {
        listHost.innerHTML = briefs.length
            ? briefs.map((brief) => {
                const active = brief.briefVersionId === state.draft.generationBriefVersionId || brief.briefVersionId === state.briefDetail?.briefVersionId;
                return `
                    <article class="selection-card ${active ? "is-active" : ""}" data-brief-id="${escapeAttribute(brief.briefVersionId)}">
                        <strong>v${escapeHTML(String(brief.versionNo || 0))} · ${escapeHTML(brief.status || "")}</strong>
                        <p>${escapeHTML(brief.title || brief.planningSummary || "brief")}</p>
                    </article>
                `;
            }).join("")
            : "<div class=\"summary-note\">아직 brief가 없습니다.</div>";

        listHost.querySelectorAll("[data-brief-id]").forEach((card) => {
            if (card.dataset.bound) {
                return;
            }
            card.dataset.bound = "1";
            card.addEventListener("click", async () => {
                const id = card.getAttribute("data-brief-id");
                updateState((draft) => {
                    draft.draft.generationBriefVersionId = id;
                });
                await refreshBriefDetail(id);
                renderCurrentPage();
            });
        });
    }

    const selectedBrief = state.briefDetail || briefs.find((brief) => brief.briefVersionId === state.project?.activeBriefVersionId) || briefs[0] || null;
    if (selectedBrief && (!state.briefDetail || state.briefDetail.briefVersionId !== selectedBrief.briefVersionId)) {
        refreshBriefDetail(selectedBrief.briefVersionId).catch(() => null);
    }

    if (detailHost) {
        const brief = state.briefDetail || selectedBrief;
        if (brief) {
            detailHost.innerHTML = `
                <article class="selection-card is-wide">
                    <strong>${escapeHTML(brief.title || `brief v${brief.versionNo || ""}`)}</strong>
                    <p>${escapeHTML(brief.planningSummary || "")}</p>
                    <div class="summary-note">status: ${escapeHTML(brief.status || "")} · version: ${escapeHTML(String(brief.versionNo || ""))}</div>
                    <pre class="code-block">${escapeHTML(JSON.stringify({
                        projectBrief: brief.projectBrief,
                        adaptationRules: brief.adaptationRules,
                        riskReport: brief.riskReport
                    }, null, 2))}</pre>
                </article>
            `;
        } else {
            detailHost.innerHTML = "<div class=\"summary-note\">선택된 brief가 없습니다.</div>";
        }
    }

    const revisionNote = document.querySelector("#agent-brief-revision-note");
    bindDraftInput(revisionNote, "briefRevisionNote");
}

function bindChatForms() {
    const promptInput = document.querySelector(".text-wrapper-14");
    if (promptInput) {
        promptInput.value = state.draft.planningMessage || "";
        if (!promptInput.dataset.bound) {
            promptInput.dataset.bound = "1";
            promptInput.addEventListener("input", () => {
                updateDraftValue("planningMessage", promptInput.value);
                const reply = document.querySelector(".agent-2 .text-wrapper-26");
                if (reply) {
                    reply.innerHTML = buildPlanningReply(getSelectedPlanningAngle(), promptInput.value);
                }
            });
            promptInput.addEventListener("keydown", (event) => {
                if (event.key === "Enter" && !event.shiftKey) {
                    event.preventDefault();
                    handleActionClick("planning-submit-message", promptInput);
                }
            });
        }
    }

    const sendButton = document.querySelector(".mynaui-send-solid");
    if (sendButton && !sendButton.dataset.bound) {
        sendButton.dataset.bound = "1";
        sendButton.setAttribute("title", "planning 메시지 제출");
        sendButton.addEventListener("click", () => {
            handleActionClick("planning-submit-message", sendButton);
        });
    }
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

    const response = await apiRequest(`/projects/${state.projectId}/planning/messages`, {
        method: "POST",
        body: {
            message,
            messageType: state.draft.planningMessageType || "free_text"
        }
    });

    updateState((draft) => {
        draft.planning = response;
    });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    renderCurrentPage();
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
    });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    renderCurrentPage();
}

async function approveBrief() {
    const brief = state.briefDetail || state.briefs[0];
    if (!state.projectId || !brief?.briefVersionId) {
        throw new Error("승인할 brief가 없습니다.");
    }

    const approvedBrief = await apiRequest(`/projects/${state.projectId}/briefs/${brief.briefVersionId}/approve`, {
        method: "POST"
    });
    updateState((draft) => {
        draft.briefDetail = approvedBrief;
        draft.draft.generationBriefVersionId = approvedBrief.briefVersionId || draft.draft.generationBriefVersionId;
        draft.generation = null;
    });
    await refreshProjectBundle();
    await refreshPlanningBundle();
    await refreshBriefDetail(approvedBrief.briefVersionId || brief.briefVersionId);
    if (state.project?.currentStep === "GENERATION" || state.project?.status === "BRIEF_APPROVED") {
        window.location.href = `/agent-test-guide.html?projectId=${encodeURIComponent(state.projectId)}`;
        return;
    }
    renderCurrentPage();
}

async function requestBriefRevision() {
    const brief = state.briefDetail || state.briefs[0];
    if (!state.projectId || !brief?.briefVersionId) {
        throw new Error("수정 요청할 brief가 없습니다.");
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
    renderCurrentPage();
}

async function renderGuidePage(initial = false) {
    if (!state.projectId) {
        renderMissingProjectPage("generation을 테스트하려면 먼저 project와 brief가 필요합니다.");
        return;
    }

    if (!state.project) {
        await refreshProjectBundle().catch(() => null);
    }
    if (state.project?.status === "CANCELLED") {
        renderMissingProjectPage("현재 project는 취소되었습니다. Hub에서 상태를 확인하거나 새 project로 다시 시작해 주세요.");
        return;
    }
    if (!state.briefs.length) {
        await refreshPlanningBundle().catch(() => null);
    }
    if (state.generation?.generationRequestId) {
        await refreshGenerationBundle(state.generation.generationRequestId).catch(() => null);
    }

    renderGenerationControlPanel();
    renderGuideSummary();
    renderQualitySurface();
    renderArtifactManifest();
    renderGuideSidebar();
    bindGenerationForms();
}

function renderGenerationControlPanel() {
    const guideScroll = document.querySelector(".guide-scroll");
    if (!guideScroll) {
        return;
    }

    let section = guideScroll.querySelector('[data-agent-block="generation-control"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "generation-control";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Generation Control</div>
                    <h2>생성 요청</h2>
                    <p>승인된 brief를 선택하고, generation mode와 variant 수를 지정합니다.</p>
                </div>
                <span class="status-chip ${state.generation?.generationStatus === "COMPLETED" ? "is-success" : "is-neutral"}">${escapeHTML(state.generation?.generationStatus || "READY")}</span>
            </div>
            <div class="grid-2">
                <div class="field-group">
                    <label class="field-label" for="agent-generation-brief-id">briefVersionId</label>
                    <input class="field-input" id="agent-generation-brief-id" type="text" value="${escapeAttribute(state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "")}" placeholder="승인된 briefVersionId">
                </div>
                <div class="field-group">
                    <label class="field-label" for="agent-generation-mode">generation mode</label>
                    <input class="field-input" id="agent-generation-mode" type="text" value="${escapeAttribute(state.draft.generationMode || "single")}" placeholder="single">
                </div>
                <div class="field-group">
                    <label class="field-label" for="agent-generation-variant-count">variant count</label>
                    <input class="field-input" id="agent-generation-variant-count" type="number" min="1" value="${escapeAttribute(state.draft.variantCount || "1")}" placeholder="1">
                </div>
                <div class="field-group">
                    <label class="field-label" for="agent-generation-artifact-type">artifact fetch</label>
                    <select class="field-input" id="agent-generation-artifact-type">
                        ${ARTIFACT_TYPES.map((type) => `<option value="${type}" ${type === (state.generation?.selectedArtifactType || "GUIDE_JSON") ? "selected" : ""}>${type}</option>`).join("")}
                    </select>
                </div>
            </div>
            <div class="button-row">
                <button class="button-primary" type="button" data-agent-action="generation-create">생성 실행</button>
                <button class="button-ghost" type="button" data-agent-action="generation-refresh">생성 새로고침</button>
            </div>
        `;
        const guideScrollParent = guideScroll.parentElement;
        if (guideScrollParent) {
            guideScrollParent.insertBefore(section, guideScroll);
        }
    }
}

function bindGenerationForms() {
    bindDraftInput(document.querySelector("#agent-generation-brief-id"), "generationBriefVersionId");
    bindDraftInput(document.querySelector("#agent-generation-mode"), "generationMode");
    bindDraftInput(document.querySelector("#agent-generation-variant-count"), "variantCount");
    const artifactSelect = document.querySelector("#agent-generation-artifact-type");
    if (artifactSelect && !artifactSelect.dataset.bound) {
        artifactSelect.dataset.bound = "1";
        artifactSelect.value = state.generation?.selectedArtifactType || "GUIDE_JSON";
        artifactSelect.addEventListener("change", () => {
            updateState((draft) => {
                draft.generation = draft.generation || {};
                draft.generation.selectedArtifactType = artifactSelect.value;
            });
        });
    }
}

async function createGeneration() {
    if (!state.projectId) {
        throw new Error("project가 없습니다.");
    }

    const briefVersionId = (state.draft.generationBriefVersionId || state.project?.activeBriefVersionId || "").trim();
    const generationMode = (state.draft.generationMode || "single").trim();
    const variantCount = parseIntegerOrNull(state.draft.variantCount) || 1;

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
    });

    await refreshProjectBundle();
    renderCurrentPage();

    if (response.generationRequestId) {
        await refreshGenerationBundle(response.generationRequestId);
    }
    startPagePolling();
}

function renderGuideSummary() {
    const guide = state.generation;
    const summaryCards = Array.from(document.querySelectorAll(".summary-card"));
    const sceneCards = Array.from(document.querySelectorAll(".scene-card"));
    const scriptBlocks = Array.from(document.querySelectorAll(".script-block"));
    const checklistItems = Array.from(document.querySelectorAll(".checklist-item"));
    const actionCopy = document.querySelector(".action-copy");
    const primaryLink = document.querySelector(".button-primary");
    const statusChip = document.querySelector(".guide-page .status-chip, .status-chip");

    if (!guide) {
        fillStaticGuideFallback(summaryCards, sceneCards, scriptBlocks, checklistItems);
        if (actionCopy) {
            actionCopy.textContent = "생성 요청을 실행하면 실제 guide/script/artifact가 표시됩니다.";
        }
        if (primaryLink) {
            primaryLink.textContent = "생성 실행";
        }
        return;
    }

    const guidePreview = guide.guidePreview || {};
    const summarySource = guidePreview.summary_cards || guidePreview.summaryCards || guidePreview.summary || guidePreview;
    const sceneSource = guidePreview.scenes || guidePreview.scene_cards || [];
    const scriptSource = guidePreview.scripts || guidePreview.script_blocks || [];
    const checklistSource = guidePreview.checklist || guidePreview.checklist_items || [];

    fillSummaryCards(summaryCards, normalizeCardItems(summarySource, [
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
    ]));
    fillSceneCards(sceneCards, normalizeCardItems(sceneSource));
    fillScriptBlocks(scriptBlocks, normalizeCardItems(scriptSource));
    fillChecklistItems(checklistItems, normalizeCardItems(checklistSource));

    if (actionCopy) {
        actionCopy.textContent = guide.generationStatus === "COMPLETED"
            ? "실제 generation artifact가 준비되었습니다. 필요하면 brief로 돌아가 다시 수정할 수 있습니다."
            : "이 화면은 실제 generation 요청과 artifact viewer를 함께 제공합니다.";
    }
    if (primaryLink) {
        primaryLink.textContent = guide.generationStatus === "COMPLETED" ? "생성 완료" : "생성 실행";
    }
    if (statusChip) {
        statusChip.textContent = humanizeStatus(guide.generationStatus || "READY");
    }
}

function fillStaticGuideFallback(summaryCards, sceneCards, scriptBlocks, checklistItems) {
    fillSummaryCards(summaryCards, [
        { title: "메인 훅", value: "생성 대기" },
        { title: "핵심 설득 포인트", value: "brief 승인 후 생성 가능" },
        { title: "시각 포인트", value: "artifact preview 대기" },
        { title: "톤앤매너", value: "backend 응답 대기" }
    ]);
    fillSceneCards(sceneCards, [
        { title: "컷 1", value: "생성 대기" },
        { title: "컷 2", value: "생성 대기" },
        { title: "컷 3", value: "생성 대기" },
        { title: "컷 4", value: "생성 대기" },
        { title: "컷 5", value: "생성 대기" },
        { title: "컷 6", value: "생성 대기" }
    ]);
    fillScriptBlocks(scriptBlocks, [
        { title: "오프닝 훅", value: "생성 대기" },
        { title: "솔루션 제시", value: "생성 대기" },
        { title: "체감 전달", value: "생성 대기" },
        { title: "CTA", value: "생성 대기" }
    ]);
    fillChecklistItems(checklistItems, [
        { title: "조명", value: "생성 대기" },
        { title: "소품", value: "생성 대기" },
        { title: "자막 스타일", value: "생성 대기" },
        { title: "편집 리듬", value: "생성 대기" }
    ]);
}

function renderQualitySurface() {
    const guideScroll = document.querySelector(".guide-scroll");
    if (!guideScroll) {
        return;
    }

    let section = guideScroll.querySelector('[data-agent-block="quality-surface"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "quality-surface";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Quality Surface</div>
                    <h2>planning / generation / production 검증표면</h2>
                    <p>실제 planningArtifacts, generationQualityReview, variantBundle, productionSurface를 한 화면에서 봅니다.</p>
                </div>
            </div>
            <div class="summary-grid" data-agent-role="quality-grid"></div>
        `;
        guideScroll.appendChild(section);
    }

    const qualityGrid = section.querySelector('[data-agent-role="quality-grid"]');
    if (qualityGrid) {
        const planningSurface = state.planning?.planningArtifacts || {};
        const generationReview = state.generation?.generationQualityReview || {};
        const variantBundle = state.generation?.variantBundle || state.generation?.guidePreview?.variant_bundle || {};
        const productionSurface = {
            output_audit_report: state.generation?.guidePreview?.output_audit_report || state.generation?.guidePreview?.outputAuditReport || {},
            script_payload: state.generation?.guidePreview?.script_payload || state.generation?.guidePreview?.scriptPayload || {},
            production_surface: state.generation?.guidePreview?.production_surface || state.generation?.guidePreview?.productionSurface || {}
        };
        qualityGrid.innerHTML = [
            { title: "planning surface", value: renderCompactObject(planningSurface) },
            { title: "generation quality review", value: renderCompactObject(generationReview) },
            { title: "variant bundle", value: renderCompactObject(variantBundle) },
            { title: "production surface", value: renderCompactObject(productionSurface) }
        ].map((item) => `
            <div class="summary-card">
                <strong>${escapeHTML(item.title)}</strong>
                <span>${escapeHTML(item.value)}</span>
            </div>
        `).join("");
    }
}

function renderArtifactManifest() {
    const guideScroll = document.querySelector(".guide-scroll");
    if (!guideScroll) {
        return;
    }

    let section = guideScroll.querySelector('[data-agent-block="artifact-manifest"]');
    if (!section) {
        section = document.createElement("section");
        section.className = "glass-card";
        section.dataset.agentBlock = "artifact-manifest";
        section.innerHTML = `
            <div class="section-head">
                <div>
                    <div class="eyebrow">Artifacts</div>
                    <h2>산출물 목록</h2>
                    <p>generationResponse와 artifact endpoint를 함께 확인합니다.</p>
                </div>
            </div>
            <div class="grid-2" data-agent-role="artifact-list"></div>
        `;
        guideScroll.appendChild(section);
    }

    const artifactHost = section.querySelector('[data-agent-role="artifact-list"]');
    if (artifactHost) {
        const artifacts = Array.isArray(state.generation?.artifacts) ? state.generation.artifacts : [];
        artifactHost.innerHTML = artifacts.length
            ? artifacts.map((artifact) => `
                <article class="selection-card">
                    <strong>${escapeHTML(artifact.artifactType || "artifact")}</strong>
                    <p>${escapeHTML(artifact.publicUrl || artifact.storageKey || "")}</p>
                    <div class="summary-note">${escapeHTML(artifact.contentChecksum || "")}</div>
                </article>
            `).join("")
            : "<div class=\"summary-note\">아직 artifact가 없습니다.</div>";
    }
}

function bindGenerationForms() {
    bindDraftInput(document.querySelector("#agent-generation-brief-id"), "generationBriefVersionId");
    bindDraftInput(document.querySelector("#agent-generation-mode"), "generationMode");
    bindDraftInput(document.querySelector("#agent-generation-variant-count"), "variantCount");
    const artifactSelect = document.querySelector("#agent-generation-artifact-type");
    if (artifactSelect && !artifactSelect.dataset.bound) {
        artifactSelect.dataset.bound = "1";
        artifactSelect.value = state.generation?.selectedArtifactType || "GUIDE_JSON";
        artifactSelect.addEventListener("change", () => {
            updateState((draft) => {
                draft.generation = draft.generation || {};
                draft.generation.selectedArtifactType = artifactSelect.value;
            });
        });
    }
}

async function fetchArtifact(artifactType) {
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
    alert(preview.slice(0, 3000));
}

function renderMissingProjectPage(message) {
    const root = document.querySelector("#agent-test-root") || document.body;
    root.innerHTML = `
        <section class="glass-card">
            <div class="section-head">
                <div>
                    <div class="eyebrow">Project Required</div>
                    <h2>먼저 project가 필요합니다.</h2>
                    <p>${escapeHTML(message)}</p>
                </div>
            </div>
            <div class="button-row">
                <a class="button-primary" href="/agent-test-url.html" data-agent-skip-project-id="true">benchmark 시작</a>
                <a class="button-ghost" href="/agent-test.html" data-agent-skip-project-id="true">hub로 돌아가기</a>
            </div>
        </section>
    `;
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
        REFERENCE_SELECTION_READY: "reference selection ready",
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
        REFERENCE_SELECTION: "reference selection",
        CATEGORY_SELECTION: "category selection",
        INTAKE_FORM: "intake form",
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

function renderMissingProjectPage(message) {
    const root = document.querySelector("#agent-test-root") || document.body;
    root.innerHTML = renderProjectMissingNotice(message);
}

function renderCurrentProjectSummary() {
    const project = state.project;
    return [
        { title: "project id", value: state.projectId || "없음" },
        { title: "status", value: humanizeStatus(project?.status || "CREATED") },
        { title: "step", value: humanizeStep(project?.currentStep || "PROJECT_CREATED") },
        { title: "last summary", value: project?.lastSummary || "없음" }
    ];
}

function renderUrlProjectPreview() {
    const project = state.project;
    const host = document.querySelector("[data-agent-block=\"project-meta\"]");
    if (!host) {
        return;
    }
    const statusChip = host.querySelector(".status-chip");
    if (statusChip) {
        statusChip.textContent = project ? humanizeStatus(project.status) : "new";
        statusChip.className = `status-chip ${project ? "is-success" : "is-neutral"}`;
    }
}

function renderGuidePreviewFallback() {
    const root = document.querySelector(".guide-scroll");
    if (!root) {
        return;
    }
    if (!root.querySelector('[data-agent-block="quality-surface"]')) {
        renderQualitySurface();
    }
    if (!root.querySelector('[data-agent-block="artifact-manifest"]')) {
        renderArtifactManifest();
    }
}

function setCurrentStepActionText() {
    const page = currentPageName();
    if (page === "url") {
        const button = document.querySelector(".mynaui-send-solid");
        if (button) {
            button.setAttribute("aria-label", "프로젝트 생성 후 분석 시작");
        }
    } else if (page === "analysis") {
        const primary = document.querySelector(".button-primary");
        if (primary) {
            primary.textContent = "reference selection 제출";
        }
    }
}

function renderAnalysisFooter() {
    const actionCopy = document.querySelector(".action-copy");
    if (actionCopy) {
        actionCopy.textContent = state.project?.lastSummary || "실제 reference selection과 intake를 제출할 수 있습니다.";
    }
}

function renderAnalysisSidebar() {
    const cards = Array.from(document.querySelectorAll(".analysis-page .overlay .mini-card"));
    if (!cards.length) {
        return;
    }

    const benchmark = state.benchmark.analysis || {};
    const items = [
        {
            title: "훅 구조",
            value: benchmark.hookSummary || benchmark.videoTypeGuess || "분석 대기"
        },
        {
            title: "컷 템포",
            value: benchmark.editPace || benchmark.benchmarkDna?.edit_pace || "분석 대기"
        },
        {
            title: "CTA 방향",
            value: benchmark.riskReport?.cta_risk || benchmark.persuasionStructureSummary || "분석 대기"
        },
        {
            title: "다음 단계",
            value: humanizeStep(state.project?.currentStep || "REFERENCE_SELECTION")
        }
    ];

    fillChecklistItems(cards, items);

    const title = document.querySelector(".analysis-page .overlay .overlay-border .text-wrapper-8");
    const label = document.querySelector(".analysis-page .overlay .overlay-border .text-wrapper-9");
    if (title) {
        title.textContent = benchmark.benchmarkProfile?.title || state.project?.title || "벤치마킹 영상";
    }
    if (label) {
        label.textContent = state.benchmark.submission?.normalizedSourceUrl
            || benchmark.benchmarkProfile?.source_label
            || state.benchmark.submission?.sourceUrl
            || "source";
    }
}

function renderPageSpecificActionText() {
    const page = currentPageName();
    if (page === "guide") {
        const actionCopy = document.querySelector(".action-copy");
        if (actionCopy) {
            actionCopy.textContent = state.generation?.generationStatus === "COMPLETED"
                ? "실제 generation artifact가 준비되었습니다."
                : "생성 요청을 실행하면 실제 guide/script/artifact가 표시됩니다.";
        }
    }
}

function renderGuideSidebar() {
    const cards = Array.from(document.querySelectorAll(".guide-page .overlay .mini-card"));
    if (!cards.length) {
        return;
    }

    const selectedAngle = getSelectedPlanningAngle();
    const guide = state.generation?.guidePreview || {};
    const shots = Array.isArray(guide.scenes) ? guide.scenes : Array.isArray(guide.scene_cards) ? guide.scene_cards : [];
    const scripts = Array.isArray(guide.scripts) ? guide.scripts : Array.isArray(guide.script_blocks) ? guide.script_blocks : [];
    const shotSummary = shots.length
        ? shots.slice(0, 3).map((item) => guessObjectTitle(item, ["title", "name", "label", "summary"]) || compactValue(item)).join(" · ")
        : renderCompactObject(guide.summary_cards || guide.production_surface || state.planning?.planningArtifacts || {});
    const scriptSummary = scripts.length
        ? scripts.slice(0, 3).map((item) => guessObjectTitle(item, ["title", "name", "label", "summary"]) || compactValue(item)).join(" · ")
        : renderCompactObject(guide.script_payload || guide.scriptPayload || guide.script_preview || guide.scriptPreview || {});

    const items = [
        {
            title: "선택된 기획 각도",
            value: selectedAngle?.title || state.planning?.latestSummary || "기획 대기"
        },
        {
            title: "브랜드 톤",
            value: state.draft.intake?.narrationStyle || state.benchmark.analysis?.narrationStyleSummary || "미지정"
        },
        {
            title: "촬영 컷 리스트",
            value: shotSummary || "생성 대기"
        },
        {
            title: "스크립트 톤",
            value: scriptSummary || "생성 대기"
        },
        {
            title: "다음 작업",
            value: state.generation?.generationStatus
                ? humanizeStatus(state.generation.generationStatus)
                : humanizeStep(state.project?.currentStep || "GENERATION")
        }
    ];

    fillChecklistItems(cards, items);
}

function startPageRenderingCycle() {
    setCurrentStepActionText();
    renderPageSpecificActionText();
}

function renderPreviewSummary(text, hostSelector) {
    const host = document.querySelector(hostSelector);
    if (host) {
        host.textContent = text;
    }
}

function ensurePlanAndGuideVisibility() {
    if (isPage("guide")) {
        renderGuidePreviewFallback();
    }
}

function renderCurrentPageAfterFetch() {
    renderCurrentPage(false);
    startPageRenderingCycle();
    ensurePlanAndGuideVisibility();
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
    if (isPage("guide") && state.generation?.generationRequestId) {
        await refreshGenerationBundle(state.generation.generationRequestId).catch(() => null);
    }
}

// Initialize with the current page once state has been hydrated.
setTimeout(() => {
    if (!state.projectId && window.location.search.includes("projectId=")) {
        hydrateProjectIdFromLocation();
    }
}, 0);
