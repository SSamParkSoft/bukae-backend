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
const AGENT_TEST_SPACE_BACKGROUND_IMAGE = "/assets/agent-test/backgrounds/space-odyssey.webp";
const URL_HERO_BACKGROUND_IMAGE = AGENT_TEST_SPACE_BACKGROUND_IMAGE;
const ANALYSIS_PAGE_BACKGROUND_IMAGE = AGENT_TEST_SPACE_BACKGROUND_IMAGE;
const AGENT_TEST_ASSET_BASE = "/assets/agent-test";
const AGENT_TEST_LOGO_IMAGE = `${AGENT_TEST_ASSET_BASE}/logo/bukae.svg`;
const AGENT_TEST_ICON_IMAGES = {
    account: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_account-circle.svg`,
    analysis: `${AGENT_TEST_ASSET_BASE}/icons/oui_nav-reports.svg`,
    preset: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_settings-voice-outline.svg`,
    planning: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_voice-chat-outline-sharp.svg`,
    guide: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_camera.svg`,
    report: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_information.svg`,
    thumbnail: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_eye.svg`,
    hook: `${AGENT_TEST_ASSET_BASE}/icons/game-icons_pirate-hook.svg`,
    structure: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_split-scene-outline-rounded.svg`,
    deepDive: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols_star.svg`,
    heart: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_heart.svg`,
    timer: `${AGENT_TEST_ASSET_BASE}/icons/weui_time-outlined.svg`,
    cut: `${AGENT_TEST_ASSET_BASE}/icons/fluent_cut-32-light.svg`,
    send: `${AGENT_TEST_ASSET_BASE}/icons/fluent_send-48-regular.svg`,
    plus: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_plus.svg`,
    visual: `${AGENT_TEST_ASSET_BASE}/icons/healthicons_video-outline.svg`,
    subtitle: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_rate-review-outline-sharp.svg`,
    audio: `${AGENT_TEST_ASSET_BASE}/icons/ph_speaker-simple-high-light.svg`,
    refresh: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_reply.svg`,
    edit: `${AGENT_TEST_ASSET_BASE}/icons/fluent_cut-32-light.svg`,
    confirm: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_face-nod-outline-rounded.svg`,
    arrow: `${AGENT_TEST_ASSET_BASE}/icons/carbon_arrow-right.svg`,
    arrowLeft: `${AGENT_TEST_ASSET_BASE}/icons/carbon_arrow-right-1.svg`,
    hand: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_back-hand-outline.svg`,
    face: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_face-outline.svg`,
    me: `${AGENT_TEST_ASSET_BASE}/icons/weui_me-outlined.svg`,
    source: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_hide-source-outline-rounded.svg`,
    computer: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_computer-outline.svg`,
    nearMe: `${AGENT_TEST_ASSET_BASE}/icons/material-symbols-light_near-me-outline.svg`,
    smiley: `${AGENT_TEST_ASSET_BASE}/icons/guidance_smiley.svg`,
    education: `${AGENT_TEST_ASSET_BASE}/icons/qlementine-icons_education-24.svg`,
    play: `${AGENT_TEST_ASSET_BASE}/icons/mdi-light_play.svg`
};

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

function buildAgentIcon(name, className = "agent-asset-icon", alt = "") {
    const src = AGENT_TEST_ICON_IMAGES[name];
    if (!src) {
        return "";
    }
    return `<img class="${escapeAttribute(className)}" src="${escapeAttribute(src)}" alt="${escapeAttribute(alt)}" aria-hidden="${alt ? "false" : "true"}">`;
}

function buildAgentBrand(classPrefix) {
    return `
        <span class="${escapeAttribute(classPrefix)}__mark">
            <img src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="" aria-hidden="true">
        </span>
        <span class="${escapeAttribute(classPrefix)}__text">bukae</span>
    `;
}

function buildAgentProfile(className) {
    return `
        <div class="${escapeAttribute(className)}" aria-hidden="true">
            ${buildAgentIcon("account", `${className}__icon`)}
        </div>
    `;
}

function buildExperienceStepIndex(className, number, iconName) {
    return `
        <span class="${escapeAttribute(className)}">
            <span>${escapeHTML(number)}</span>
        </span>
    `;
}

function buildPresetChoiceIcon(iconName) {
    return buildAgentIcon(iconName, "agent-intake-preset-choice__icon-asset");
}

function resolveStepIconName(label) {
    const normalizedLabel = String(label || "");
    if (normalizedLabel.includes("분석")) {
        return "analysis";
    }
    if (normalizedLabel.includes("프리세팅")) {
        return "preset";
    }
    if (normalizedLabel.includes("기획")) {
        return "planning";
    }
    if (normalizedLabel.includes("촬영") || normalizedLabel.includes("스크립트")) {
        return "guide";
    }
    return "analysis";
}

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

function buildGuardExperiencePage({
    eyebrow,
    title,
    message,
    detailHTML = "",
    statusLabel = "",
    primaryActionHTML = "",
    secondaryActionHTML = ""
}) {
    return `
        <div class="agent-guard-page">
            <div class="agent-guard-page__image">
                <img src="${escapeAttribute(AGENT_TEST_SPACE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-guard-page__veil" aria-hidden="true"></div>
            <header class="agent-guard-page__header">
                <a class="agent-guard-page__brand" href="${escapeAttribute(pageHref("/agent-test.html"))}" data-agent-skip-project-id="true">
                    ${buildAgentBrand("agent-guard-page__brand")}
                </a>
                ${buildAgentProfile("agent-guard-page__profile")}
            </header>
            <main class="agent-guard-page__main">
                <section class="agent-guard-page__card">
                    <div class="agent-guard-page__eyebrow">${escapeHTML(eyebrow || "안내")}</div>
                    <div class="agent-guard-page__heading">
                        <h1>${escapeHTML(title || "화면을 준비할 수 없습니다.")}</h1>
                        ${statusLabel ? `<span class="agent-guard-page__status">${escapeHTML(statusLabel)}</span>` : ""}
                    </div>
                    <p class="agent-guard-page__message">${escapeHTML(message || "잠시 후 다시 시도해 주세요.")}</p>
                    ${detailHTML ? `<div class="agent-guard-page__detail">${detailHTML}</div>` : ""}
                    <div class="agent-guard-page__actions">
                        ${primaryActionHTML}
                        ${secondaryActionHTML}
                    </div>
                </section>
            </main>
        </div>
    `;
}

function buildExperienceHeader(classPrefix, homeHref = pageHref("/agent-test.html")) {
    return `
        <header class="${escapeAttribute(classPrefix)}-header">
            <a class="${escapeAttribute(classPrefix)}-brand" href="${escapeAttribute(homeHref)}">
                ${buildAgentBrand(`${classPrefix}-brand`)}
            </a>
            ${buildAgentProfile(`${classPrefix}-header__profile`)}
        </header>
    `;
}

function buildExperienceSidebarSections(classPrefix, sections) {
    return sections.map((section) => `
        <div class="${escapeAttribute(classPrefix)}__section">
            <div class="${escapeAttribute(classPrefix)}__label">${escapeHTML(section.label)}</div>
            ${(section.steps || []).map((step) => `
                <div class="${escapeAttribute(classPrefix)}__step ${step.active ? "is-active" : ""}">
                    ${buildExperienceStepIndex(`${classPrefix}__index`, String(step.number), resolveStepIconName(step.title))}
                    <span>${escapeHTML(step.title)}</span>
                </div>
            `).join("")}
        </div>
    `).join("");
}

function buildExperienceRailNav(classPrefix, direction, bodyHTML, extraClassName = "") {
    const classes = [
        `${classPrefix}-nav`,
        `${classPrefix}-nav--${direction}`,
        extraClassName
    ].filter(Boolean).join(" ");
    return `<div class="${escapeAttribute(classes)}">${bodyHTML}</div>`;
}

function buildExperienceSidebar(classPrefix, sections, previousHref) {
    return `
        <aside class="${escapeAttribute(classPrefix)}-sidebar">
            <div class="${escapeAttribute(classPrefix)}-sidebar__sections">
                ${buildExperienceSidebarSections(`${classPrefix}-sidebar`, sections)}
            </div>
            <a class="${escapeAttribute(classPrefix)}-nav ${escapeAttribute(classPrefix)}-nav--previous" href="${escapeAttribute(previousHref)}">
                ${buildAgentIcon("arrowLeft", `${classPrefix}-nav__arrow`)}
                <span>이전 단계</span>
            </a>
        </aside>
    `;
}

function buildExperienceNextLink(classPrefix, href, label = "다음 단계", extraClassName = "", extraAttributes = "") {
    return `
        <a class="${escapeAttribute(`${classPrefix}-nav ${classPrefix}-nav--next ${extraClassName}`.trim())}" href="${escapeAttribute(href)}"${extraAttributes}>
            <span>${escapeHTML(label)}</span>
            ${buildAgentIcon("arrow", `${classPrefix}-nav__arrow`)}
        </a>
    `;
}

function buildExperienceNextButton(classPrefix, actionName, label = "다음 단계", extraClassName = "", extraAttributes = "") {
    return `
        <button class="${escapeAttribute(`${classPrefix}-nav ${classPrefix}-nav--next ${extraClassName}`.trim())}" type="button" data-agent-action="${escapeAttribute(actionName)}"${extraAttributes}>
            <span>${escapeHTML(label)}</span>
            ${buildAgentIcon("arrow", `${classPrefix}-nav__arrow`)}
        </button>
    `;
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

    return `
        <div class="agent-url-hero-page agent-hub-start-page">
            <div class="agent-url-hero-page__image">
                <img src="${escapeAttribute(URL_HERO_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-url-hero-page__veil" aria-hidden="true"></div>
            ${buildExperienceHeader("agent-url-hero", pageHref("/agent-test.html"))}
            <aside class="agent-url-hero-sidebar agent-hub-start-sidebar">
                ${buildExperienceSidebarSections("agent-url-hero-sidebar", [
                    {
                        label: "Layer I",
                        steps: [
                            { number: 1, title: "AI 분석", active: false },
                            { number: 2, title: "기획 프리세팅", active: false }
                        ]
                    },
                    {
                        label: "Layer II",
                        steps: [
                            { number: 3, title: "AI 기획", active: false },
                            { number: 4, title: "촬영가이드 & 스크립트", active: false }
                        ]
                    }
                ])}
            </aside>
            <main class="agent-url-hero-main agent-hub-start-main">
                <div class="agent-url-hero-main__copy">
                    <p class="agent-url-hero-main__eyebrow">bukae. Chat. Plan. Create.</p>
                    <h1>Plan Your Shorts</h1>
                    <p class="agent-url-hero-main__description">번뜩이는 레퍼런스 영상으로, 나만의 AI 숏폼 기획을 완성하세요.</p>
                </div>
                ${state.loading?.active ? `<div class="agent-url-hero-main__banner">${buildLoadingBanner(state.loading.message, { polling: false })}</div>` : ""}
                ${state.error ? `<div class="agent-url-hero-main__banner">${buildErrorBanner(state.error)}</div>` : ""}
                ${state.backgroundFailure ? `<div class="agent-url-hero-main__banner">${buildFailurePanel(state.backgroundFailure, { compact: true })}</div>` : ""}
                <section class="agent-hub-start-actions" aria-label="로그인 및 프로젝트 생성">
                    <div class="agent-hub-start-actions__copy">
                        <strong>${hasJwtToken ? "로그인 세션 준비 완료" : "Google 로그인 후 프로젝트를 시작하세요."}</strong>
                        <span>${hasJwtToken ? "프로젝트 생성 후 레퍼런스 URL 입력 화면으로 이동합니다." : "로그인 완료 후 프로젝트 생성 버튼이 표시됩니다."}</span>
                    </div>
                    <div class="agent-hub-start-actions__buttons">
                        ${hasJwtToken ? `
                            <button class="agent-hub-start-action-button is-create" type="button" data-agent-action="project-start-fresh">
                                <span>${hasProject ? "새 프로젝트 생성" : "프로젝트 생성"}</span>
                                ${buildAgentIcon("send", "agent-hub-start-action-button__icon")}
                            </button>
                        ` : `
                            <a class="agent-hub-start-action-button is-login" href="${escapeAttribute(googleLoginHref)}">
                                ${buildAgentIcon("account", "agent-hub-start-action-button__icon")}
                                <span>Google 로그인</span>
                            </a>
                        `}
                    </div>
                </section>
                <div class="agent-hub-start-secondary-actions">
                    ${hasProject ? `<a href="${escapeAttribute(nextHref)}">현재 프로젝트 이어가기</a>` : ""}
                    <button type="button" data-agent-action="process-open">전체 흐름 보기</button>
                </div>
            </main>
            <aside class="agent-url-hero-odyssey agent-hub-start-odyssey" aria-hidden="true">
                <div class="agent-url-hero-odyssey__title">my Odyssey</div>
                <div class="agent-url-hero-odyssey__list">
                    ${odysseyLines.concat(odysseyLines, odysseyLines).map((line) => `
                        <span>${escapeHTML(line)}</span>
                    `).join("")}
                </div>
            </aside>
            ${buildProcessModal("hub", currentStep, AGENT_TEST_PAGE_META.hub.footer)}
        </div>
    `;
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

    root.innerHTML = `
        <div class="agent-url-hero-page">
            <div class="agent-url-hero-page__image">
                <img src="${escapeAttribute(URL_HERO_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-url-hero-page__veil" aria-hidden="true"></div>
            ${buildExperienceHeader("agent-url-hero")}
            <aside class="agent-url-hero-sidebar">
                ${buildExperienceSidebarSections("agent-url-hero-sidebar", [
                    {
                        label: "Layer I",
                        steps: [
                            { number: 1, title: "AI 분석", active: false },
                            { number: 2, title: "기획 프리세팅", active: false }
                        ]
                    },
                    {
                        label: "Layer II",
                        steps: [
                            { number: 3, title: "AI 기획", active: false },
                            { number: 4, title: "촬영가이드 & 스크립트", active: false }
                        ]
                    }
                ])}
            </aside>
            <main class="agent-url-hero-main">
                <div class="agent-url-hero-main__copy">
                    <p class="agent-url-hero-main__eyebrow">bukae. Chat. Plan. Create.</p>
                    <h1>Plan Your Shorts</h1>
                    <p class="agent-url-hero-main__description">번뜩이는 레퍼런스 영상으로, 나만의 AI 숏폼 기획을 완성하세요.</p>
                </div>
                ${resolvedLoadingMessage ? `<div class="agent-url-hero-main__banner">${buildLoadingBanner(resolvedLoadingMessage, { polling: !state.loading?.active })}</div>` : ""}
                ${state.error ? `<div class="agent-url-hero-main__banner">${buildErrorBanner(state.error)}</div>` : ""}
                ${state.backgroundFailure ? `<div class="agent-url-hero-main__banner">${buildFailurePanel(state.backgroundFailure, { compact: true })}</div>` : ""}
                <form id="agent-url-form" class="agent-url-hero-form">
                    <label class="agent-url-hero-form__field" for="agent-source-url">
                        <span class="sr-only">벤치마크 URL</span>
                        <input
                            id="agent-source-url"
                            class="agent-url-hero-form__input"
                            type="url"
                            inputmode="url"
                            value="${escapeAttribute(sourceValue)}"
                            placeholder="YouTube, Instagram, TikTok 레퍼런스 영상 URL를 입력하세요."
                            autocomplete="off"
                        >
                        <button class="agent-url-hero-form__submit" type="submit" aria-label="AI 분석 시작">
                            ${buildAgentIcon("arrow", "agent-url-hero-form__submit-icon")}
                        </button>
                    </label>
                </form>
            </main>
            <aside class="agent-url-hero-odyssey" aria-hidden="true">
                <div class="agent-url-hero-odyssey__title">my Odyssey</div>
                <div class="agent-url-hero-odyssey__list">
                    ${odysseyLines.concat(odysseyLines, odysseyLines).map((line) => `
                        <span>${escapeHTML(line)}</span>
                    `).join("")}
                </div>
            </aside>
        </div>
    `;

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
    const sidebarSections = [
        {
            label: "Layer I",
            steps: [
                { number: 1, title: "AI 분석", active: true },
                { number: 2, title: "기획 프리세팅", active: false }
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

    return `
        <div class="agent-analysis-experience-page">
            <div class="agent-analysis-experience-page__image">
                <img src="${escapeAttribute(ANALYSIS_PAGE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-analysis-experience-page__veil" aria-hidden="true"></div>
            ${buildExperienceHeader("agent-analysis-experience")}
            ${buildExperienceSidebar("agent-analysis-experience", sidebarSections, urlHref)}
            <aside class="agent-analysis-experience-next">
                ${buildExperienceNextLink("agent-analysis-experience", intakeHref)}
            </aside>
            <main class="agent-analysis-experience-main agent-panel--analysis-tabs">
                <div class="agent-analysis-experience-topbar">
                    <div class="agent-analysis-experience-reference">
                        <strong>레퍼런스 영상 URL</strong>
                        <span>${escapeHTML(referenceUrl)}</span>
                    </div>
                    <label class="agent-analysis-experience-report-button" for="agent-analysis-tab-deep-dive">
                        ${buildAgentIcon("report", "agent-analysis-experience-report-button__icon")}
                        <span>딥다이브 리포트 분석 보기</span>
                    </label>
                </div>
                <div class="agent-analysis-experience-heading">
                    <h1>AI 분석</h1>
                    <p>원본 영상의 핵심 요소를 파악했습니다</p>
                </div>
                <div class="agent-analysis-experience-divider"></div>
                ${analysisFailure ? `<div class="agent-analysis-experience-banner">${buildFailurePanel(analysisFailure, { title: "분석 처리 중 오류가 발생했습니다." })}</div>` : ""}
                <section class="agent-analysis-experience-content">
                    <div class="agent-analysis-experience-preview">
                        ${previewImage
                            ? `<img src="${escapeAttribute(previewImage)}" alt="분석 기준 썸네일">`
                            : `<div class="agent-empty-state">썸네일 이미지가 아직 없습니다.</div>`
                        }
                    </div>
                    <div class="agent-analysis-experience-body">
                        ${buildAnalysisExperienceTabs(benchmark, submission, currentStep)}
                    </div>
                </section>
            </main>
        </div>
    `;
}

function buildAnalysisLoadingExperiencePage({ benchmark, submission, analysisFailure, currentStep, processing }) {
    const intakeHref = `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const urlHref = `/agent-test-url.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const referenceUrl = submission?.normalizedSourceUrl
        || submission?.sourceUrl
        || state.draft.sourceUrl
        || state.project?.benchmarkUrl
        || "레퍼런스 URL 분석 대기 중";
    const statusLabel = processing
        ? "AI가 레퍼런스 영상을 분석하는 중입니다"
        : "분석 결과 화면을 정리하는 중입니다";
    const sidebarSections = [
        {
            label: "Layer I",
            steps: [
                { number: 1, title: "AI 분석", active: true },
                { number: 2, title: "기획 프리세팅", active: false }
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

    return `
        <div class="agent-analysis-experience-page agent-analysis-loading-page">
            <div class="agent-analysis-experience-page__image">
                <img src="${escapeAttribute(ANALYSIS_PAGE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-analysis-experience-page__veil" aria-hidden="true"></div>
            ${buildExperienceHeader("agent-analysis-experience")}
            ${buildExperienceSidebar("agent-analysis-experience", sidebarSections, urlHref)}
            <aside class="agent-analysis-experience-next">
                ${buildExperienceNextLink("agent-analysis-experience", intakeHref, "분석 대기", "is-disabled", ' aria-disabled="true" tabindex="-1"')}
            </aside>
            <main class="agent-analysis-experience-main agent-analysis-loading-main">
                <div class="agent-analysis-experience-topbar">
                    <div class="agent-analysis-experience-reference">
                        <strong>레퍼런스 영상 URL</strong>
                        <span>${escapeHTML(referenceUrl)}</span>
                    </div>
                </div>
                ${analysisFailure ? `<div class="agent-analysis-experience-banner">${buildFailurePanel(analysisFailure, { title: "분석 처리 중 오류가 발생했습니다." })}</div>` : ""}
                <section class="agent-analysis-loading-stage" role="status" aria-live="polite">
                    <div class="agent-analysis-loading-stage__indicator" aria-hidden="true">
                        <img src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="">
                    </div>
                    <div class="agent-analysis-loading-stage__copy">
                        <h1>AI 분석 중...</h1>
                        <p>${escapeHTML(statusLabel)}</p>
                        <span>${escapeHTML(humanizeStep(currentStep || "BENCHMARK_ANALYSIS"))}</span>
                    </div>
                    ${buildAnalysisLoadingSkeleton()}
                </section>
            </main>
        </div>
    `;
}

function buildAnalysisLoadingSkeleton() {
    return `
        <div class="agent-analysis-loading-skeleton" aria-hidden="true">
            <div class="agent-analysis-loading-skeleton__preview"></div>
            <div class="agent-analysis-loading-skeleton__stack">
                <span></span>
                <span></span>
                <span></span>
                <span></span>
            </div>
            <div class="agent-analysis-loading-skeleton__grid">
                <span></span>
                <span></span>
                <span></span>
            </div>
        </div>
    `;
}

function buildAnalysisExperienceTabs(benchmark, submission, currentStep) {
    return `
        <div class="agent-analysis-tabs agent-analysis-tabs--experience">
            <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-thumbnail" checked>
            <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-hook">
            <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-structure">
            <input class="agent-analysis-tabs__radio" type="radio" name="agent-analysis-tab" id="agent-analysis-tab-deep-dive">
            <div class="agent-analysis-tabs__labels agent-analysis-tabs__labels--experience">
                <label for="agent-analysis-tab-thumbnail"><span>Thumbnail 분석</span></label>
                <label for="agent-analysis-tab-hook"><span>Hook 분석</span></label>
                <label for="agent-analysis-tab-structure"><span>video structure 분석</span></label>
            </div>
            <div class="agent-analysis-tabs__panels agent-analysis-tabs__panels--experience">
                <section class="agent-analysis-tab-panel" data-analysis-panel="thumbnail">
                    ${buildThumbnailAnalysisTab((getNormalizedAnalysisTabs(benchmark) || {}).thumbnail || {})}
                </section>
                <section class="agent-analysis-tab-panel" data-analysis-panel="hook">
                    ${buildHookAnalysisTab((getNormalizedAnalysisTabs(benchmark) || {}).hook || {}, benchmark)}
                </section>
                <section class="agent-analysis-tab-panel" data-analysis-panel="structure">
                    ${buildStructureAnalysisTab((getNormalizedAnalysisTabs(benchmark) || {}).structure || {}, benchmark)}
                </section>
                <section class="agent-analysis-tab-panel" data-analysis-panel="deep-dive">
                    ${buildDeepDiveAnalysisTab(benchmark, submission, currentStep)}
                </section>
            </div>
        </div>
    `;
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
        renderMissingProjectPage("intake를 입력하려면 먼저 project와 category 선택이 필요합니다.");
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
    const serverWorkspaceReady = typeof hasPlanningWorkspaceEntered === "function"
        ? hasPlanningWorkspaceEntered(planning, planning.planningSessionId)
        : messages.some((message) => ["pt1_complete", "workspace_entered"].includes(String(message?.messageType || "").toLowerCase()));
    const showWorkspace = Boolean(
        serverWorkspaceReady
        || (
            state.draft.planningWorkspaceReady
            && state.draft.committedPlanningSessionId
            && String(state.draft.committedPlanningSessionId) === String(planning.planningSessionId || "")
        )
    );
    const processing = !state.planning && (state.project?.status === "PLANNING_IN_PROGRESS" || state.project?.currentStep === "PLANNING");
    const planningFailure = resolvePageFailure("planning");

    root.innerHTML = buildPlanningExperiencePage({
        planning,
        angles,
        selectedIndex,
        selectedAngle,
        messages,
        brief,
        briefs,
        showWorkspace,
        processing: processing || state.loading?.action === "planning-enter-workspace",
        planningFailure,
    });

    bindChatForms(initial);
}

window.agentTestModernRenderChatPage = renderChatPage;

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

    root.innerHTML = buildGuideExperiencePage({
        guide,
        guidePreview,
        selectedArtifactType,
        currentStep,
        artifacts,
        processing,
        generationFailure,
    });

    bindGenerationForms(initial);
    bindGuidePreviewDrawer();
}

window.agentTestModernRenderGuidePage = renderGuidePage;

function buildGuideExperiencePage({ guide, guidePreview, selectedArtifactType, currentStep, artifacts, processing, generationFailure }) {
    const chatHref = `/agent-test-chat.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const status = guide.generationStatus || (processing ? "GENERATION_IN_PROGRESS" : "READY");
    return `
        <div class="agent-guide-experience-page">
            <div class="agent-guide-experience-page__image">
                <img src="${escapeAttribute(AGENT_TEST_SPACE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-guide-experience-page__veil" aria-hidden="true"></div>
            ${buildGuideExperienceHeader()}
            ${buildGuideExperienceSidebar(chatHref)}
            ${buildGuideExperienceNextRail(status)}
            <main class="agent-guide-experience-main">
                <div class="agent-guide-experience-titlebar">
                    <div class="agent-guide-experience-heading">
                        <h1>AI 촬영 가이드 &amp; 스크립트</h1>
                        <p>벤치마크의 결함을 보완하여 리텐션을 극대화한 촬영 가이드입니다.</p>
                    </div>
                    <button class="agent-guide-director-button" type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="${escapeAttribute(selectedArtifactType || "GUIDE_JSON")}" ${artifacts.length ? "" : "disabled"}>
                        <span class="agent-guide-director-button__icon" aria-hidden="true"></span>
                        <span>AI 디렉터 코멘트 보기</span>
                    </button>
                </div>
                <div class="agent-guide-experience-divider"></div>
                ${generationFailure ? `<div class="agent-guide-experience-banner">${buildFailurePanel(generationFailure, { title: "생성 단계에서 오류가 발생했습니다.", actionName: "generation-refresh", actionLabel: "상태 다시 확인" })}</div>` : ""}
                ${processing ? `<div class="agent-guide-experience-banner">${buildPageSkeleton("guide")}</div>` : ""}
                ${buildGuideSceneList(guide, guidePreview)}
                <section class="agent-guide-hidden-review" aria-label="generation review controls">
                    ${buildGenerationReviewCommandPanel(guide, guidePreview, artifacts, selectedArtifactType)}
                    ${buildArtifactManifestPanel(artifacts)}
                </section>
                ${buildGuidePreviewDrawer()}
            </main>
        </div>
    `;
}

function buildGuideExperienceHeader() {
    return buildExperienceHeader("agent-guide-experience");
}

function buildGuideExperienceSidebar(previousHref) {
    return buildExperienceSidebar("agent-guide-experience", [
        {
            label: "Layer I",
            steps: [
                { number: 1, title: "AI 분석", active: false },
                { number: 2, title: "기획 프리세팅", active: false }
            ]
        },
        {
            label: "Layer II",
            steps: [
                { number: 3, title: "AI 기획", active: false },
                { number: 4, title: "촬영가이드 & 스크립트", active: true }
            ]
        }
    ], previousHref);
}

function buildGuideExperienceNextRail(status) {
    const isCompleted = status === "COMPLETED";
    return `
        <aside class="agent-guide-experience-next">
            ${buildExperienceNextButton("agent-guide-experience", "generation-create", isCompleted ? "최종 생성" : "생성 실행")}
        </aside>
    `;
}

function buildGuideSceneList(guide, guidePreview) {
    const scenes = deriveGuideScenes(guide, guidePreview);
    return `
        <section class="agent-guide-scenes">
            ${scenes.map((scene, index) => buildGuideSceneRow(scene, index)).join("")}
        </section>
    `;
}

function deriveGuideScenes(guide, guidePreview) {
    const sceneSource = Array.isArray(guidePreview?.scenes) ? guidePreview.scenes : Array.isArray(guidePreview?.scene_cards) ? guidePreview.scene_cards : [];
    const scriptSource = Array.isArray(guidePreview?.scripts) ? guidePreview.scripts : Array.isArray(guidePreview?.script_blocks) ? guidePreview.script_blocks : [];
    const checklistSource = Array.isArray(guidePreview?.checklist) ? guidePreview.checklist : Array.isArray(guidePreview?.checklist_items) ? guidePreview.checklist_items : [];
    const maxCount = Math.max(sceneSource.length, scriptSource.length, checklistSource.length, 4);
    return Array.from({ length: maxCount }).map((_, index) => {
        const scene = sceneSource[index] || {};
        const script = scriptSource[index] || {};
        const checklist = checklistSource[index] || {};
        const sceneTitle = guessObjectTitle(scene, ["title", "name", "scene_title", "sceneTitle", "role"]) || (index === 0 ? "Hook" : "Rising Action");
        const start = scene.start_time_sec ?? scene.startTimeSec ?? (index === 0 ? 0 : 3);
        const end = scene.end_time_sec ?? scene.endTimeSec ?? (index === 0 ? 3 : 10);
        return {
            label: `SCENE ${index + 1} : ${sceneTitle} (${formatGuideTime(start)}s - ${formatGuideTime(end)}s)`,
            badge: scene.badge || scene.retention_label || scene.retentionLabel || checklist.badge || (index === 0 ? "이탈 방어 최우선 구간" : "중요한 갈등 발생"),
            visual: guessObjectTitle(scene, ["visual_guide", "visualGuide", "visual_summary", "summary", "description", "body", "content"]) || compactValue(scene) || "장면의 첫 인상을 빠르게 고정하고 핵심 소재가 화면 중앙에 보이도록 촬영합니다.",
            subtitle: guessObjectTitle(script, ["subtitle_script", "subtitleScript", "caption", "summary", "description", "body", "content"]) || compactValue(script) || "시청자가 바로 이해할 수 있는 짧은 자막을 한 줄 중심으로 배치합니다.",
            audio: guessObjectTitle(script, ["audio_script", "audioScript", "narration", "voiceover", "dialogue", "script"]) || compactValue(checklist) || "톤은 차분하게 시작하되 핵심 문장은 분명하게 말합니다.",
            active: index === 0,
        };
    });
}

function formatGuideTime(value) {
    const number = Number(value);
    return Number.isFinite(number) ? number.toFixed(1) : "0.0";
}

function buildGuideSceneRow(scene, index) {
    return `
        <div class="agent-guide-scene-row">
            <article class="agent-guide-scene-card ${scene.active ? "is-active" : ""}">
                <header class="agent-guide-scene-card__header">
                    <span class="agent-guide-scene-card__label">${escapeHTML(scene.label)}</span>
                    <span class="agent-guide-scene-card__badge">${escapeHTML(scene.badge)}</span>
                </header>
                <div class="agent-guide-scene-card__body">
                    ${buildGuideSceneColumn("비주얼 촬영 가이드", scene.visual)}
                    ${buildGuideSceneColumn("자막 스크립트", scene.subtitle)}
                    ${buildGuideSceneColumn("오디오 스크립트", scene.audio)}
                </div>
            </article>
            ${index === 0 ? `
                <div class="agent-guide-scene-actions" aria-label="scene actions">
                    <button type="button" data-agent-action="generation-refresh" aria-label="새로고침">${buildAgentIcon("refresh", "agent-guide-scene-actions__icon")}</button>
                    <button type="button" data-agent-action="generation-prepare-brief-revision" data-target-type="review" data-target-label="${escapeAttribute(scene.label)}" data-requested-value="이 장면의 비주얼 촬영 가이드와 CTA를 더 직접적으로 다듬어 주세요.">${buildAgentIcon("edit", "agent-guide-scene-actions__icon")}<span>수정</span></button>
                    <button type="button" data-agent-action="generation-fetch-artifact" data-artifact-type="GUIDE_JSON">${buildAgentIcon("confirm", "agent-guide-scene-actions__icon")}<span>확인</span></button>
                </div>
            ` : ""}
        </div>
    `;
}

function buildGuideSceneColumn(title, value) {
    return `
        <section class="agent-guide-scene-column">
            <strong>${buildAgentIcon(resolveGuideColumnIcon(title), "agent-guide-scene-column__icon")}<span>${escapeHTML(title)}</span></strong>
            <p>${escapeHTML(value || "내용 준비 중")}</p>
        </section>
    `;
}

function resolveGuideColumnIcon(title) {
    const label = String(title || "");
    if (label.includes("비주얼")) {
        return "visual";
    }
    if (label.includes("자막")) {
        return "subtitle";
    }
    if (label.includes("오디오")) {
        return "audio";
    }
    return "guide";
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

function buildPlanningExperiencePage({ planning, angles, selectedIndex, selectedAngle, messages, brief, briefs, showWorkspace, processing, planningFailure }) {
    const intakeHref = `/agent-test-intake.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const guideHref = `/agent-test-guide.html${state.projectId ? `?projectId=${encodeURIComponent(state.projectId)}` : ""}`;
    const isWorkspace = Boolean(showWorkspace);
    const pt1Questions = buildPlanningBridgeQuestions(planning, angles, selectedAngle, briefs);
    const canEnterWorkspace = getPlanningPt1CanProceed(planning, pt1Questions);
    const title = isWorkspace ? "AI 기획 pt.2" : "AI 기획 pt.1";
    const subtitle = "레퍼런스 영상분석을 바탕으로 질문에 답해주세요. AI가 다음 영상의 기획 방향을 제안해 드릴게요.";
    const contentHTML = isWorkspace
        ? buildPlanningChatExperience({ planning, selectedAngle, messages, brief, briefs })
        : buildPlanningPresetBridge({ planning, angles, selectedIndex, selectedAngle, briefs, questions: pt1Questions, canEnterWorkspace });
    const overlayHTML = processing ? buildPlanningExperienceLoadingOverlay() : "";
    return `
        <div class="agent-planning-experience-page ${processing ? "is-processing" : ""}">
            <div class="agent-planning-experience-page__image">
                <img src="${escapeAttribute(AGENT_TEST_SPACE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-planning-experience-page__veil" aria-hidden="true"></div>
            ${buildPlanningExperienceHeader()}
            ${buildPlanningExperienceSidebar(intakeHref)}
            ${buildPlanningExperienceNextRail(isWorkspace, guideHref, canEnterWorkspace)}
            <main class="agent-planning-experience-main ${isWorkspace ? "is-workspace" : ""}">
                <div class="agent-planning-experience-heading">
                    <h1>${escapeHTML(title)}</h1>
                    <p>${escapeHTML(subtitle)}</p>
                </div>
                <div class="agent-planning-experience-divider"></div>
                ${planningFailure ? `<div class="agent-planning-experience-banner">${buildFailurePanel(planningFailure, { title: "기획 생성 중 오류가 발생했습니다.", actionName: "planning-refresh-options", actionLabel: "기획안 다시 받기" })}</div>` : ""}
                <div class="agent-planning-experience-content">
                    ${contentHTML}
                </div>
            </main>
            ${overlayHTML}
        </div>
    `;
}

function buildPlanningExperienceHeader() {
    return buildExperienceHeader("agent-planning-experience");
}

function buildPlanningExperienceSidebar(previousHref) {
    return buildExperienceSidebar("agent-planning-experience", [
        {
            label: "Layer I",
            steps: [
                { number: 1, title: "AI 분석", active: false },
                { number: 2, title: "기획 프리세팅", active: false }
            ]
        },
        {
            label: "Layer II",
            steps: [
                { number: 3, title: "AI 기획", active: true },
                { number: 4, title: "촬영가이드 & 스크립트", active: false }
            ]
        }
    ], previousHref);
}

function buildPlanningExperienceNextRail(isWorkspace, guideHref, canEnterWorkspace = false) {
    const nextBody = isWorkspace
        ? buildExperienceNextLink("agent-planning-experience", guideHref)
        : buildExperienceNextButton("agent-planning-experience", "planning-enter-workspace", "다음 단계", "", canEnterWorkspace ? "" : " disabled");
    return `
        <aside class="agent-planning-experience-next">
            ${nextBody}
        </aside>
    `;
}

function buildPlanningPresetBridge({ planning, angles, selectedIndex, selectedAngle, briefs, questions, canEnterWorkspace = false }) {
    if (!questions.length) {
        if (canEnterWorkspace) {
            return `
                <section class="agent-planning-bridge-grid agent-planning-bridge-grid--loading">
                    <article class="agent-planning-bridge-question">
                        <div class="agent-planning-bridge-question__head">
                            <strong>READY</strong>
                            <span>PT.2로 넘어갈 준비가 됐습니다</span>
                            <p>필수 정보가 충분히 모였습니다. 오른쪽의 다음 단계 버튼을 눌러 AI 기획 대화를 시작하세요.</p>
                        </div>
                    </article>
                </section>
                <div class="agent-planning-experience-bottom-bar" aria-hidden="true"></div>
            `;
        }
        return `
            <section class="agent-planning-bridge-grid agent-planning-bridge-grid--loading">
                <article class="agent-planning-bridge-loading" role="status" aria-label="AI 기획 질문 생성 중">
                    <div class="agent-planning-bridge-loading__indicator" aria-hidden="true">
                        <img src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="">
                    </div>
                </article>
            </section>
            <div class="agent-planning-experience-bottom-bar" aria-hidden="true"></div>
        `;
    }
    return `
        <section class="agent-planning-bridge-grid">
            ${questions.map((question, index) => buildPlanningBridgeQuestion(question, index)).join("")}
        </section>
        <div class="agent-planning-experience-bottom-bar" aria-hidden="true"></div>
    `;
}

function buildPlanningBridgeQuestions(planning, angles, selectedAngle, briefs) {
    const answers = state.draft?.planningPt1Answers || {};
    const clarifyingQuestions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions.slice(0, 6) : [];
    const mappedQuestions = clarifyingQuestions.map((question, index) => {
        const meta = getPlanningQuestionMeta(question, index);
        const questionId = meta.questionId;
        const slotKey = meta.slotKey;
        const questionTitle = meta.title;
        const summary = question.referenceInsight || question.rationale || question.context || "선택지를 누르면 아래 입력창에 답변 초안이 들어갑니다.";
        const fields = normalizePlanningFormFields(question.fields);
        const responseType = fields.length
            ? "form"
            : String(question.responseType || question.response_type || question.questionType || question.question_type || "single_select_with_custom");
        const allowCustom = question.allowCustom === true || question.allow_custom === true;
        const options = (Array.isArray(question.options) ? question.options : []).filter((option) => {
            const label = option.label || option.title || option.value || "";
            return !isPlanningCustomOptionLabel(label);
        }).slice(0, 6).map((option) => {
            const label = option.label || option.title || option.value || "선택지";
            return {
                label,
                value: option.value || label,
                optionId: option.optionId || option.option_id || option.id || "",
                active: String(answers[questionId] || "") === String(label),
                questionTitle,
                questionId,
                slotKey,
            };
        });
        return {
            questionId,
            slotKey,
            eyebrow: `Q${index + 1}`,
            title: questionTitle,
            summary,
            required: question.required !== false,
            responseType,
            fields,
            allowCustom,
            customPlaceholder: question.customPlaceholder || question.custom_placeholder || "직접 답변을 입력해 주세요.",
            submitLabel: question.submitLabel || question.submit_label || "입력 반영",
            options,
        };
    }).filter((question) => (question.responseType === "form" && question.fields.length) || question.options.length || question.allowCustom);
    return mappedQuestions.slice(0, 6);
}

function getPlanningQuestionMeta(question, index = 0) {
    const questionId = String(question?.questionId || question?.question_id || question?.slotKey || question?.slot_key || `pt1_${index + 1}`);
    const slotKey = String(question?.slotKey || question?.slot_key || questionId);
    return {
        questionId,
        slotKey,
        title: question?.title || question?.question || "이번 영상에서 더 중요한 선택은 무엇인가요?",
    };
}

function getPlanningOptionMeta(option) {
    const label = option?.label || option?.title || option?.value || "선택지";
    return {
        label,
        value: option?.value || label,
        optionId: option?.optionId || option?.option_id || option?.id || "",
    };
}

function normalizePlanningFormFields(fields) {
    if (!Array.isArray(fields)) {
        return [];
    }
    const seen = new Set();
    return fields.map((field) => {
        const fieldKey = String(field?.fieldKey || field?.field_key || field?.key || "").trim();
        const label = String(field?.label || field?.title || fieldKey || "").trim();
        if (!fieldKey || !label || seen.has(fieldKey)) {
            return null;
        }
        seen.add(fieldKey);
        const inputType = String(field?.inputType || field?.input_type || "text").trim().toLowerCase();
        return {
            fieldKey,
            label,
            required: field?.required === true,
            placeholder: String(field?.placeholder || "").trim(),
            inputType: ["text", "textarea", "url", "number"].includes(inputType) ? inputType : "text",
            value: String(field?.value || field?.defaultValue || field?.default_value || "").trim(),
        };
    }).filter(Boolean).slice(0, 8);
}

function isPlanningCustomOptionLabel(label) {
    const normalized = String(label || "").replace(/\s+/g, "").toLowerCase();
    return ["직접입력", "직접작성", "기타", "custom", "other"].includes(normalized);
}

function getPlanningPt1CanProceed(planning, questions) {
    if (planning?.readyForApproval) {
        return true;
    }
    const canonicalSlotState = planning?.canonicalSlotState || planning?.canonical_slot_state || {};
    const readinessLevel = String(canonicalSlotState.readiness_level || canonicalSlotState.readinessLevel || "").trim().toUpperCase();
    if (isPlanningReadinessAtLeastDraftable(readinessLevel)) {
        return true;
    }
    const items = Array.isArray(questions) ? questions : [];
    if (!items.length) {
        return false;
    }
    const requiredSlots = normalizeStringArray(canonicalSlotState.required_slots || canonicalSlotState.requiredSlots);
    if (requiredSlots.length) {
        const prioritySlots = normalizeStringArray(canonicalSlotState.priority_slots || canonicalSlotState.prioritySlots).slice(0, 2);
        const filledRequiredCount = requiredSlots.filter((slot) => isPlanningSlotFilled(canonicalSlotState, slot, items)).length;
        const priorityFilled = prioritySlots.every((slot) => isPlanningSlotFilled(canonicalSlotState, slot, items));
        return filledRequiredCount >= Math.min(3, requiredSlots.length) && priorityFilled;
    }
    const answers = state.draft?.planningPt1Answers || {};
    const answeredCount = items.filter((question) => {
        const key = String(question.questionId || "");
        return Boolean(key && String(answers[key] || "").trim());
    }).length;
    const threshold = Math.min(3, items.length);
    return answeredCount >= threshold;
}

function isPlanningReadinessAtLeastDraftable(readinessLevel) {
    const order = {
        BLOCKED: 0,
        INSUFFICIENT: 1,
        DRAFTABLE: 2,
        ACTIONABLE: 3,
        HIGH_CONFIDENCE: 4,
    };
    return (order[readinessLevel] || 0) >= order.DRAFTABLE;
}

function isPlanningSlotFilled(canonicalSlotState, slot, questions) {
    const filledSlots = canonicalSlotState?.filled_slots || canonicalSlotState?.filledSlots || {};
    const slotStatus = canonicalSlotState?.slot_status || canonicalSlotState?.slotStatus || {};
    if (hasFilledPlanningValue(filledSlots?.[slot])) {
        return true;
    }
    const statusEntry = slotStatus?.[slot];
    if (typeof statusEntry === "string" && statusEntry.toLowerCase() === "filled") {
        return true;
    }
    if (statusEntry && typeof statusEntry === "object" && (String(statusEntry.status || "").toLowerCase() === "filled" || hasFilledPlanningValue(statusEntry.value))) {
        return true;
    }
    const answers = state.draft?.planningPt1Answers || {};
    return (Array.isArray(questions) ? questions : []).some((question) => {
        const slotKey = String(question.slotKey || question.slot_key || "").trim();
        if (slotKey !== slot) {
            return false;
        }
        const questionId = String(question.questionId || question.question_id || "").trim();
        return hasFilledPlanningValue(answers[questionId]);
    });
}

function hasFilledPlanningValue(value) {
    if (Array.isArray(value)) {
        return value.some((item) => hasFilledPlanningValue(item));
    }
    if (value && typeof value === "object") {
        return Object.values(value).some((item) => hasFilledPlanningValue(item));
    }
    return String(value ?? "").trim().length > 0;
}

function normalizeStringArray(value) {
    if (!Array.isArray(value)) {
        return [];
    }
    return value.map((item) => String(item || "").trim()).filter(Boolean);
}

function buildPlanningBridgeQuestion(question, index) {
    const optionLetters = ["a.", "b.", "c.", "d.", "e.", "f."];
    const answerBody = question.responseType === "form"
        ? buildPlanningFormAnswerField(question)
        : `
            <div class="agent-planning-bridge-options">
                ${(question.options || []).map((option, optionIndex) => {
                    const extraAttrs = option.angleIndex !== undefined
                        ? `data-angle-index="${escapeAttribute(String(option.angleIndex))}" data-planning-question-id="${escapeAttribute(option.questionId || question.questionId || "")}" data-planning-option-label="${escapeAttribute(option.label || "")}" data-planning-question-title="${escapeAttribute(option.questionTitle || question.title || "")}"`
                        : `data-planning-question-id="${escapeAttribute(option.questionId || question.questionId || "")}" data-planning-slot-key="${escapeAttribute(option.slotKey || question.slotKey || "")}" data-planning-question-title="${escapeAttribute(option.questionTitle || question.title || "")}" data-planning-option-id="${escapeAttribute(option.optionId || "")}" data-planning-option-label="${escapeAttribute(option.label || "")}" data-planning-option-value="${escapeAttribute(option.value || option.label || "")}"`;
                    return `
                        <button type="button" class="agent-planning-bridge-option ${option.active ? "is-active" : ""}" ${extraAttrs}>
                            <span>${escapeHTML(optionLetters[optionIndex] || `${optionIndex + 1}.`)}</span>
                            <strong>${escapeHTML(option.label || "선택지")}</strong>
                        </button>
                    `;
                }).join("")}
            </div>
            ${question.allowCustom ? buildPlanningCustomAnswerField(question) : ""}
        `;
    return `
        <article class="agent-planning-bridge-question">
            <div class="agent-planning-bridge-question__head">
                <strong>${escapeHTML(question.eyebrow || `Q${index + 1}`)}</strong>
                <span>${escapeHTML(question.title || "기획 질문")}</span>
                <p>${escapeHTML(question.summary || "분석 결과를 바탕으로 선택지를 골라 주세요.")}</p>
            </div>
            ${answerBody}
        </article>
    `;
}

function buildPlanningFormAnswerField(question) {
    return `
        <div
            class="agent-planning-bridge-form"
            data-planning-form="${escapeAttribute(question.questionId || "")}"
            data-planning-question-id="${escapeAttribute(question.questionId || "")}"
            data-planning-slot-key="${escapeAttribute(question.slotKey || question.questionId || "")}"
            data-planning-question-title="${escapeAttribute(question.title || "")}"
        >
            <div class="agent-planning-bridge-form__grid">
                ${(question.fields || []).map((field) => {
                    const commonAttrs = `
                        class="agent-planning-bridge-form__control"
                        data-planning-form-input="true"
                        data-planning-question-id="${escapeAttribute(question.questionId || "")}"
                        data-planning-field-key="${escapeAttribute(field.fieldKey || "")}"
                        data-planning-field-label="${escapeAttribute(field.label || "")}"
                        ${field.required ? "data-planning-field-required=\"true\" required" : ""}
                        placeholder="${escapeAttribute(field.placeholder || "")}"
                        aria-label="${escapeAttribute(field.label || "")}"
                    `;
                    return `
                        <label class="agent-planning-bridge-form__field">
                            <span>${escapeHTML(field.label || "입력 항목")}${field.required ? " *" : ""}</span>
                            ${field.inputType === "textarea"
                                ? `<textarea ${commonAttrs} rows="3">${escapeHTML(field.value || "")}</textarea>`
                                : `<input ${commonAttrs} type="${escapeAttribute(field.inputType || "text")}" value="${escapeAttribute(field.value || "")}">`}
                        </label>
                    `;
                }).join("")}
            </div>
            <button
                type="button"
                class="agent-planning-bridge-form__button"
                data-planning-form-submit="true"
                data-planning-question-id="${escapeAttribute(question.questionId || "")}"
                data-planning-slot-key="${escapeAttribute(question.slotKey || question.questionId || "")}"
                data-planning-question-title="${escapeAttribute(question.title || "")}"
            >${escapeHTML(question.submitLabel || "상품 정보 반영")}</button>
        </div>
    `;
}

function buildPlanningCustomAnswerField(question) {
    return `
        <div class="agent-planning-bridge-custom">
            <input
                type="text"
                class="agent-planning-bridge-custom__input"
                data-planning-custom-input="${escapeAttribute(question.questionId || "")}"
                placeholder="${escapeAttribute(question.customPlaceholder || "직접 답변을 입력해 주세요.")}"
                aria-label="${escapeAttribute(`${question.title || "기획 질문"} 직접 입력`)}"
            >
            <button
                type="button"
                class="agent-planning-bridge-custom__button"
                data-planning-custom-submit="true"
                data-planning-question-id="${escapeAttribute(question.questionId || "")}"
                data-planning-slot-key="${escapeAttribute(question.slotKey || question.questionId || "")}"
                data-planning-question-title="${escapeAttribute(question.title || "")}"
            >입력 반영</button>
        </div>
    `;
}

function buildPlanningExperienceLoadingOverlay() {
    return `
        <div class="agent-planning-loading-overlay" role="status" aria-live="polite">
            <div class="agent-planning-loading-mark" aria-hidden="true">${buildAgentIcon("planning", "agent-planning-loading-mark__icon")}</div>
            <p>AI 분석 중...</p>
        </div>
    `;
}

function buildPlanningChatExperience({ planning, selectedAngle, messages, brief, briefs }) {
    const transcriptMessages = getVisiblePlanningMessages(messages);
    const chatMessages = buildPlanningExperienceMessages(planning, selectedAngle, transcriptMessages, brief);
    return `
        <section class="agent-planning-chat-experience">
            <div class="agent-planning-chat-thread">
                ${chatMessages.map((message) => buildPlanningExperienceBubble(message)).join("")}
            </div>
            ${buildPlanningQuestionPanel(planning)}
            ${buildPlanningExperienceComposer(brief)}
            <div class="agent-planning-chat-spacer" aria-hidden="true"></div>
        </section>
    `;
}

function buildPlanningExperienceMessages(planning, selectedAngle, transcriptMessages, brief) {
    const baseMessages = [];
    baseMessages.push({
        role: "assistant",
        html: `
            <p>좋아요. 먼저 만들고 싶은 영상 종류를 알아야 다음 질문을 정확히 고를 수 있어요.</p>
            <p><strong>${escapeHTML(selectedAngle?.title || "선택한 기획 방향")}</strong>을 기준으로 이어서 기획을 맞춰볼게요.</p>
        `,
    });
    if (transcriptMessages.length) {
        transcriptMessages.forEach((message) => {
            baseMessages.push({
                role: String(message.role || "assistant").toLowerCase() === "user" ? "user" : "assistant",
                html: `<p>${escapeHTML(message.content || "")}</p>`,
            });
        });
    } else {
        baseMessages.push({
            role: "user",
            html: `<p>${escapeHTML(state.draft.planningMessage || "브이로그성 영상을 제작하고 싶어.")}</p>`,
        });
        baseMessages.push({
            role: "assistant",
            html: `
                <p>좋아요. 이제 영상 스타일을 맞출게요.</p>
                <p>레퍼런스에서 어떤 스타일을 살리고 무엇을 바꿀지 방향을 정해야 합니다. <strong>스타일 방향 중에서 이번에 가져가고 싶은 포인트를 짧게 알려주세요.</strong></p>
            `,
        });
    }
    if (brief) {
        baseMessages.push({
            role: "assistant",
            html: `<p>브리프 초안이 준비됐어요. 다음 단계로 이동하기 전에 필요한 수정이 있으면 아래 입력창에 남겨주세요.</p>`,
        });
    }
    return baseMessages;
}

function buildPlanningExperienceBubble(message) {
    const role = message.role === "user" ? "user" : "assistant";
    const avatarIcon = role === "user"
        ? buildAgentIcon("me", "agent-planning-chat-avatar__icon")
        : buildAgentIcon("computer", "agent-planning-chat-avatar__icon");
    return `
        <article class="agent-planning-chat-message is-${role}">
            ${role === "assistant" ? `<div class="agent-planning-chat-avatar is-assistant" aria-hidden="true">${avatarIcon}</div>` : ""}
            <div class="agent-planning-chat-bubble">${message.html}</div>
            ${role === "user" ? `<div class="agent-planning-chat-avatar is-user" aria-hidden="true">${avatarIcon}</div>` : ""}
        </article>
    `;
}

function buildPlanningExperienceComposer(brief) {
    return `
        <section class="agent-planning-composer agent-planning-experience-composer">
            <label class="sr-only" for="agent-planning-message">입력</label>
            <textarea id="agent-planning-message" rows="1" placeholder="입력">${escapeHTML(state.draft.planningMessage || "")}</textarea>
            <label class="sr-only" for="agent-brief-revision-note">브리프 수정 메모</label>
            <textarea id="agent-brief-revision-note" rows="1" hidden>${escapeHTML(state.draft.briefRevisionNote || "")}</textarea>
            <div class="agent-planning-experience-composer__actions">
                <button type="button" class="agent-planning-experience-icon-button" aria-label="파일 추가">
                    ${buildAgentIcon("plus", "agent-planning-experience-icon-button__asset")}
                </button>
                <button type="button" class="agent-planning-experience-icon-button" data-agent-action="planning-submit-message" aria-label="메시지 보내기">
                    ${buildAgentIcon("send", "agent-planning-experience-icon-button__asset")}
                </button>
            </div>
            <div class="agent-planning-experience-brief-actions">
                ${buildPlanningBriefActionButtons(brief)}
            </div>
        </section>
    `;
}

function buildPlanningStageStepper({ showWorkspace = false, hasBrief = false, isApproved = false } = {}) {
    const items = [
        { title: "질문 답변", active: !showWorkspace, done: showWorkspace || hasBrief || isApproved },
        { title: "기획 대화", active: showWorkspace && !hasBrief, done: hasBrief || isApproved },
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

    const cards = questions.slice(0, 6).map((question, index) => {
        const meta = getPlanningQuestionMeta(question, index);
        const allowCustom = question.allowCustom === true || question.allow_custom === true;
        const fields = normalizePlanningFormFields(question.fields);
        const options = Array.isArray(question.options)
            ? question.options.filter((option) => !isPlanningCustomOptionLabel(option.label || option.title || option.value || ""))
            : [];
        return `
            <article class="agent-preview-card">
                <strong>${escapeHTML(meta.title || "확인 질문")}</strong>
                <span>${escapeHTML(question.question || "")}</span>
                ${options.length ? `
                    <div class="agent-chip-grid" style="margin-top: 12px;">
                        ${options.map((option) => {
                            const optionMeta = getPlanningOptionMeta(option);
                            return `
                                <button
                                    type="button"
                                    class="agent-chip agent-chip--toggle"
                                    data-planning-question-id="${escapeAttribute(meta.questionId)}"
                                    data-planning-slot-key="${escapeAttribute(meta.slotKey)}"
                                    data-planning-question-title="${escapeAttribute(meta.title)}"
                                    data-planning-option-id="${escapeAttribute(optionMeta.optionId)}"
                                    data-planning-option-label="${escapeAttribute(optionMeta.label)}"
                                    data-planning-option-value="${escapeAttribute(optionMeta.value)}"
                                >
                                    ${escapeHTML(optionMeta.label)}
                                </button>
                            `;
                        }).join("")}
                    </div>
                ` : ""}
                ${fields.length ? buildPlanningFormAnswerField({
                    questionId: meta.questionId,
                    slotKey: meta.slotKey,
                    title: meta.title,
                    fields,
                    submitLabel: question.submitLabel || question.submit_label || "상품 정보 반영",
                }) : allowCustom ? buildPlanningCustomAnswerField({
                    questionId: meta.questionId,
                    slotKey: meta.slotKey,
                    title: meta.title,
                    customPlaceholder: question.customPlaceholder || question.custom_placeholder || "직접 답변을 입력해 주세요.",
                }) : (!options.length ? `<div class="agent-copy" style="margin-top: 10px;">이 질문은 다음 채팅 단계에서 직접 확인합니다.</div>` : "")}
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

function buildThumbnailAnalysisTab(tab) {
    const evidence = Array.isArray(tab.evidence) ? tab.evidence : [];
    const visualElements = Array.isArray(tab.visualElements) ? tab.visualElements : [];
    const imageSize = tab.imageSize && typeof tab.imageSize === "object"
        ? `${tab.imageSize.width || 0}x${tab.imageSize.height || 0}`
        : "";
    return `
        <div class="agent-analysis-stage">
            <section class="agent-analysis-glass-card agent-analysis-glass-card--dense">
                <div class="agent-analysis-facts-grid">
                    ${[
                        { title: "메인 텍스트", value: tab.mainText || "감지 없음" },
                        { title: "주요 색상", value: Array.isArray(tab.colors) ? tab.colors.join(", ") : "없음" },
                        { title: "텍스트 비율", value: tab.textRatio !== undefined ? String(tab.textRatio) : "없음" },
                        { title: "얼굴 노출", value: tab.facePresence || "분석 대기" },
                        { title: "레이아웃 구성", value: tab.layoutComposition || "분석 대기" },
                        { title: "숫자 강조", value: tab.numberEmphasis ? "있음" : "없음" },
                        { title: "CTR 등급", value: tab.ctrGrade || "추정 불가" },
                        { title: "감정 유발", value: tab.emotionTrigger || "분석 대기" },
                        { title: "이미지 출처", value: tab.source || "unknown" },
                        { title: "Fallback", value: tab.fallbackUsed ? "첫 프레임 사용" : "플랫폼/메타 이미지" },
                        { title: "이미지 크기", value: imageSize || "분석 대기" },
                        { title: "시각 요소", value: visualElements.length ? visualElements.join(", ") : "감지 없음" },
                    ].map((item) => `
                        <article class="agent-analysis-fact-row">
                            <strong>${escapeHTML(item.title)}</strong>
                            <p>${escapeHTML(item.value || "없음")}</p>
                        </article>
                    `).join("")}
                </div>
            </section>
            ${buildAnalysisKeyCallout("핵심 분석", tab.coreAnalysis || "썸네일 핵심 분석이 아직 없습니다.")}
            ${buildAnalysisMiniBlock("분석 근거", evidence)}
        </div>
    `;
}

function buildHookAnalysisTab(tab, benchmark = {}) {
    const core = tab.coreCard || {};
    const insight = tab.insightBox || {};
    const sourceMetadata = (getNormalizedAnalysisTabs(benchmark) || {}).source?.metadata || {};
    const sceneCount = getBenchmarkScenes(benchmark).length;
    const durationSec = Number(sourceMetadata.duration_sec || 0);
    const averageCut = sceneCount && durationSec ? `${(durationSec / sceneCount).toFixed(1)} Sec` : "분석 대기";
    return `
        <div class="agent-analysis-stage">
            <section class="agent-analysis-glass-card agent-analysis-glass-card--dense">
                <div class="agent-analysis-hook-top">
                    <div class="agent-analysis-hook-ring">
                        <div class="agent-analysis-hook-ring__inner">${escapeHTML(core.hookRange || "HOOK")}</div>
                    </div>
                    <div class="agent-analysis-hook-metrics">
                        ${[
                            { title: "조회수", value: sourceMetadata.view_count ? compactNumber(sourceMetadata.view_count) : "분석 대기", icon: "thumbnail" },
                            { title: "좋아요", value: sourceMetadata.like_count ? compactNumber(sourceMetadata.like_count) : "분석 대기", icon: "heart" },
                            { title: "총 씬 개수", value: sceneCount ? `${sceneCount} EA` : "분석 대기", icon: "structure" },
                            { title: "길이", value: durationSec ? `${(durationSec / 60).toFixed(2)} Min` : "분석 대기", icon: "timer" },
                            { title: "후킹 구간", value: core.hookRange || "분석 대기", icon: "hook" },
                            { title: "평균 컷 길이", value: averageCut, icon: "cut" }
                        ].map((item) => `
                            <article class="agent-analysis-hook-metric">
                                <span class="agent-analysis-hook-metric__icon">${buildAgentIcon(item.icon, "agent-analysis-hook-metric__asset")}</span>
                                <span class="agent-analysis-hook-metric__copy">
                                    <strong>${escapeHTML(item.title)}</strong>
                                    <p>${escapeHTML(item.value)}</p>
                                </span>
                            </article>
                        `).join("")}
                    </div>
                </div>
                <div class="agent-analysis-quad-grid">
                    ${[
                        { title: "훅 구간", value: core.hookRange || "0~3초" },
                        { title: "오프닝 유형", value: core.openingType || "분석 대기" },
                        { title: "감정 자극", value: core.emotionTrigger || "분석 대기" },
                        { title: "페이싱", value: core.pacing || "분석 대기" }
                    ].map((item) => `
                        <article class="agent-analysis-quad-card">
                            <strong>${escapeHTML(item.title)}</strong>
                            <p>${escapeHTML(item.value)}</p>
                        </article>
                    `).join("")}
                </div>
            </section>
            ${buildAnalysisKeyCallout("핵심 분석", tab.coreAnalysis || "훅 핵심 분석이 아직 없습니다.")}
            <section class="agent-analysis-list-card">
                ${[
                    { title: "시청자 포지셔닝", value: insight.viewerPositioning || "분석 대기" },
                    { title: "시각적 훅", value: insight.visualHook || "분석 대기" },
                    { title: "첫 문장", value: insight.firstSentence || "감지 없음" }
                ].map((item) => `
                    <article class="agent-analysis-line-item">
                        <strong>${escapeHTML(item.title)}</strong>
                        <p>${escapeHTML(item.value)}</p>
                    </article>
                `).join("")}
            </section>
            ${buildAnalysisMiniBlock("분석 근거", tab.evidence || [])}
        </div>
    `;
}

function buildStructureAnalysisTab(tab, benchmark = {}) {
    const sceneRows = getStructureAnalysisSceneRows(benchmark);
    const timelineRows = getStructureTimelineRows(tab, sceneRows);
    const targetChips = normalizeAudienceKeywords(tab.targetAudienceKeywords, tab.targetAudience);
    return `
        <div class="agent-analysis-stage">
            <section class="agent-analysis-stack-grid">
                <article class="agent-analysis-glass-card">
                    <strong class="agent-analysis-section-title">영상 오버뷰</strong>
                    <p class="agent-analysis-copy">${escapeHTML(tab.overview || "영상 개요가 아직 없습니다.")}</p>
                </article>
                <article class="agent-analysis-glass-card">
                    <strong class="agent-analysis-section-title">핵심 타겟층</strong>
                    <p class="agent-analysis-copy">${escapeHTML(tab.targetAudience || "타겟층 분석이 아직 없습니다.")}</p>
                    ${targetChips.length ? `<div class="agent-analysis-chip-row">${targetChips.map((chip) => `<span class="agent-analysis-chip">${escapeHTML(chip)}</span>`).join("")}</div>` : ""}
                </article>
            </section>
            <section class="agent-analysis-glass-card">
                <strong class="agent-analysis-section-title">스토리 전개 구성</strong>
                <p class="agent-analysis-copy">${escapeHTML(tab.storyStructure || "스토리 구조 분석이 아직 없습니다.")}</p>
                <div class="agent-analysis-timeline">
                    ${timelineRows.length ? timelineRows.map((row) => `
                        <article class="agent-analysis-timeline-item">
                            <span class="agent-analysis-timeline-item__time">${escapeHTML(row.time)}</span>
                            <strong>${escapeHTML(row.label)}</strong>
                            <p>${escapeHTML(row.summary)}</p>
                        </article>
                    `).join("") : `
                        <article class="agent-analysis-timeline-item">
                            <span class="agent-analysis-timeline-item__time">구조</span>
                            <strong>story</strong>
                            <p>${escapeHTML(tab.storyStructure || "스토리 구조 분석이 아직 없습니다.")}</p>
                        </article>
                    `}
                </div>
            </section>
            <section class="agent-analysis-foot-grid">
                ${buildEditingDirectionsBlock(tab.editingDirections, tab.editingPoints)}
                ${buildViralPointCardsBlock(tab.viralPointCards, tab.viralPoints)}
                ${buildAnalysisMiniTrendBlock("현재 트렌드 맥락", tab.trendContext || "")}
                ${buildAnalysisMiniBlock("CTA 전략", splitLines(tab.ctaStrategy))}
            </section>
        </div>
    `;
}

function getStructureTimelineRows(tab = {}, sceneRows = []) {
    const segments = Array.isArray(tab.storySegments) ? tab.storySegments : [];
    if (segments.length) {
        return segments.map((segment) => ({
            time: formatSegmentRange(segment),
            label: segment.label || sceneRoleLabel(segment.role),
            summary: segment.summary || "구간 요약 없음",
        }));
    }
    return groupStructureScenes(sceneRows);
}

function groupStructureScenes(sceneRows = []) {
    const groups = [];
    sceneRows.forEach(({ scene }) => {
        const role = normalizeStructureRole(scene?.scene_role);
        const startSec = getSceneStartSec(scene);
        const endSec = getSceneEndSec(scene);
        const textHint = scene?.scene_point || scene?.visual_summary || scene?.narration_summary || "";
        const current = groups[groups.length - 1];
        if (current && current.role === role) {
            current.endSec = Math.max(current.endSec, endSec);
            current.sceneCount += 1;
            if (textHint && current.hints.length < 3) {
                current.hints.push(textHint);
            }
            return;
        }
        groups.push({
            role,
            startSec,
            endSec,
            sceneCount: 1,
            hints: textHint ? [textHint] : [],
        });
    });
    return groups.map((group) => ({
        time: `${formatSeconds(group.startSec)} - ${formatSeconds(group.endSec)}`,
        label: structureRoleLabel(group.role),
        summary: summarizeStructureGroup(group),
    }));
}

function normalizeStructureRole(role) {
    const normalized = String(role || "").trim().toLowerCase().replace(/[-\s]/g, "_");
    if (["hook", "intro", "opening"].includes(normalized)) {
        return "hook";
    }
    if (["problem", "problem_setup", "pain", "pain_point"].includes(normalized)) {
        return "problem";
    }
    if (["proof", "demo", "proof_or_demo", "solution", "evidence", "demonstration"].includes(normalized)) {
        return "proof";
    }
    if (["cta", "call_to_action", "ending", "outro"].includes(normalized)) {
        return "cta";
    }
    return "payoff";
}

function structureRoleLabel(role) {
    return {
        hook: "HOOK",
        problem: "PROBLEM",
        proof: "PROOF",
        payoff: "PAYOFF",
        cta: "CTA",
    }[role] || String(role || "STORY").toUpperCase();
}

function summarizeStructureGroup(group) {
    const lead = group.hints[0] ? ` 대표 신호는 '${group.hints[0]}'입니다.` : "";
    if (group.role === "hook") {
        return `첫 인상 구간입니다. 핵심 메시지로 시선을 멈추게 만듭니다.${lead}`;
    }
    if (group.role === "problem") {
        return `문제 인지 구간입니다. ${group.sceneCount}개 장면을 묶어 불편함과 맥락을 각인시킵니다.${lead}`;
    }
    if (group.role === "proof") {
        return `근거 제시 구간입니다. ${group.sceneCount}개 장면에서 실제 장면, 데모, 비교 근거로 주장을 확인시킵니다.${lead}`;
    }
    if (group.role === "cta") {
        return `마무리 구간입니다. 핵심 메시지를 정리하고 행동 유도를 붙입니다.${lead}`;
    }
    return `전개 회수 구간입니다. ${group.sceneCount}개 장면으로 앞선 문제와 근거를 결론 메시지로 연결합니다.${lead}`;
}

function getSceneStartSec(scene = {}) {
    const value = Number(scene.start_time_sec ?? scene.startSec ?? scene.start ?? 0);
    return Number.isFinite(value) ? value : 0;
}

function getSceneEndSec(scene = {}) {
    const value = Number(scene.end_time_sec ?? scene.endSec ?? scene.end ?? getSceneStartSec(scene));
    return Number.isFinite(value) ? value : getSceneStartSec(scene);
}

function formatSegmentRange(segment = {}) {
    const start = Number(segment.startSec ?? segment.start_time_sec ?? 0);
    const end = Number(segment.endSec ?? segment.end_time_sec ?? start);
    return `${formatSeconds(start)} - ${formatSeconds(end)}`;
}

function formatSeconds(value) {
    const numeric = Number(value);
    if (!Number.isFinite(numeric)) {
        return "0.00s";
    }
    return `${numeric.toFixed(2)}s`;
}

function buildEditingDirectionsBlock(directions, legacyEditingPoints) {
    const normalized = normalizeEditingDirections(directions, legacyEditingPoints);
    return `
        <section class="agent-analysis-mini-card agent-analysis-editing-directions">
            <strong class="agent-analysis-section-title">편집 및 연출 포인트</strong>
            <div class="agent-analysis-mini-card__body">
                ${normalized.map((item) => `
                    <article class="agent-analysis-mini-line">
                        <span class="agent-analysis-mini-line__badge">${escapeHTML(item.title)}</span>
                        <p>${escapeHTML(item.summary)}</p>
                    </article>
                `).join("")}
            </div>
        </section>
    `;
}

function normalizeEditingDirections(directions, legacyEditingPoints) {
    const base = [
        { key: "cut", title: "컷", summary: "" },
        { key: "graphic", title: "그래픽", summary: "" },
        { key: "bgm", title: "BGM", summary: "" },
        { key: "emphasis", title: "강조", summary: "" },
    ];
    const source = Array.isArray(directions) ? directions : [];
    const mapped = new Map(source.map((item) => [String(item?.key || "").toLowerCase(), item]));
    const legacyLines = splitLines(legacyEditingPoints);
    return base.map((item, index) => {
        const direct = mapped.get(item.key);
        return {
            ...item,
            summary: direct?.summary || direct?.value || legacyLines[index] || `${item.title} 분석 대기`,
        };
    });
}

function buildViralPointCardsBlock(cards, legacyPoints) {
    const normalized = normalizeViralPointCards(cards, legacyPoints);
    return `
        <section class="agent-analysis-mini-card agent-analysis-viral-card-list">
            <strong class="agent-analysis-section-title">바이럴 포인트</strong>
            <div class="agent-analysis-mini-card__body">
                ${normalized.map((item, index) => `
                    <article class="agent-analysis-viral-card">
                        <span class="agent-analysis-mini-line__badge">${escapeHTML(String(index + 1))}</span>
                        <p>${escapeHTML(formatViralPointLine(item))}</p>
                    </article>
                `).join("")}
            </div>
        </section>
    `;
}

function formatViralPointLine(item) {
    const title = String(item?.title || "").trim();
    const summary = String(item?.summary || "").trim();
    if (title && summary) {
        return `${title} — ${summary}`;
    }
    return title || summary || "바이럴 포인트 분석 대기";
}

function normalizeViralPointCards(cards, legacyPoints) {
    const normalized = [];
    if (Array.isArray(cards)) {
        cards.forEach((card) => {
            const title = String(card?.title || "").trim();
            const mechanism = String(card?.mechanism || "").trim();
            const summary = String(card?.summary || "").trim();
            const evidence = String(card?.evidence || "").trim();
            if (!title && !mechanism && !summary && !evidence) {
                return;
            }
            normalized.push({
                title: title || "포인트",
                mechanism: mechanism || "반응 유도 메커니즘",
                summary: summary || evidence || "바이럴 포인트 분석 대기",
                evidence: evidence || "",
            });
        });
    }
    if (normalized.length) {
        return normalized.slice(0, 5);
    }
    const legacy = arrayOrSingle(legacyPoints).filter(Boolean);
    if (!legacy.length) {
        return [{
            title: "대기",
            mechanism: "바이럴 분석 대기",
            summary: "바이럴 포인트 분석 대기",
            evidence: "",
        }];
    }
    return legacy.slice(0, 3).map((point, index) => {
        const text = String(point || "");
        const separatorIndex = text.indexOf(":");
        const title = separatorIndex > 0 ? text.slice(0, separatorIndex).trim() : `포인트 ${index + 1}`;
        const summary = separatorIndex > 0 ? text.slice(separatorIndex + 1).trim() : text;
        return {
            title,
            mechanism: "기존 분석 근거 기반 반응 장치",
            summary,
            evidence: text,
        };
    });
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

function buildDeepDiveAnalysisTab(benchmark, submission, currentStep) {
    const deepDive = getDeepDiveAnalysis(benchmark) || {};
    const finalDeepDive = deepDive.final_deep_dive || {};
    const intrinsic = deepDive.intrinsic_analysis || {};
    const trend = deepDive.trend_overlay || {};
    const grounding = deepDive.grounding || {};
    const sceneRows = getStructureAnalysisSceneRows(benchmark);
    return `
        <div class="agent-analysis-stage">
            <section class="agent-analysis-glass-card">
                <strong class="agent-analysis-section-title">딥다이브 리포트</strong>
                <p class="agent-analysis-copy">${escapeHTML(finalDeepDive.benchmark_deep_dive_long || finalDeepDive.analysis_summary_long || intrinsic.analysis_summary_long || "딥다이브 설계안이 아직 없습니다. 임시로 핵심 분석 카드 스타일을 재사용합니다.")}</p>
                <div class="agent-inline-meta">
                    <span class="agent-chip is-neutral">${escapeHTML(deepDive.status || "PENDING")}</span>
                    <span class="agent-chip is-neutral">${escapeHTML(benchmark.analysisVersion || currentStep || "analysis")}</span>
                </div>
            </section>
            ${buildDeepDiveTakeawaysBlock(finalDeepDive.applied_takeaways)}
            ${sceneRows.length ? `
                <section class="agent-analysis-scene-section">
                    <h3>씬 단위 편집 포인트 / 구조와 캡처</h3>
                    <div class="agent-scene-list">
                        ${sceneRows.map(({ scene, evidence }, index) => renderAnalysisTabSceneCard(scene, evidence, index)).join("")}
                    </div>
                </section>
            ` : ""}
            <section class="agent-analysis-list-card">
                ${buildGroundingLines(grounding.sources, grounding.grounded_claims, submission)}
            </section>
        </div>
    `;
}

function buildDeepDiveTakeawaysBlock(takeaways) {
    const normalized = arrayOrSingle(takeaways).filter(Boolean);
    if (!normalized.length) {
        return "";
    }
    return buildAnalysisMiniBlock("적용 인사이트", normalized);
}

function buildAnalysisKeyCallout(title, body) {
    return `
        <section class="agent-analysis-key-callout">
            <div class="agent-analysis-key-callout__head">
                ${buildAgentIcon("deepDive", "agent-analysis-key-callout__icon")}
                <strong>${escapeHTML(title)}</strong>
            </div>
            <p>${escapeHTML(body || "분석 대기")}</p>
        </section>
    `;
}

function buildAnalysisMiniBlock(title, items) {
    const normalized = arrayOrSingle(items).filter(Boolean);
    return `
        <section class="agent-analysis-mini-card">
            <strong class="agent-analysis-section-title">${escapeHTML(title)}</strong>
            <div class="agent-analysis-mini-card__body">
                ${(normalized.length ? normalized : ["분석 대기"]).map((item, index) => `
                    <article class="agent-analysis-mini-line">
                        <span class="agent-analysis-mini-line__badge">${escapeHTML(normalizeMiniBadge(title, index))}</span>
                        <p>${escapeHTML(String(item))}</p>
                    </article>
                `).join("")}
            </div>
        </section>
    `;
}

function buildAnalysisMiniTrendBlock(title, body) {
    const trendLines = splitLines(body);
    const lead = trendLines[0] || "트렌드 맥락 분석 대기";
    const stat = lead.includes("%") ? lead.match(/[+-]?\d+%/)?.[0] : "";
    return `
        <section class="agent-analysis-mini-card">
            <strong class="agent-analysis-section-title">${escapeHTML(title)}</strong>
            <div class="agent-analysis-mini-card__body">
                <p class="agent-analysis-copy">${escapeHTML(lead)}</p>
                <div class="agent-analysis-trend-duo">
                    <article class="agent-analysis-trend-pill">
                        <strong>${escapeHTML(stat || "최신")}</strong>
                        <span>${escapeHTML(stat ? `"가성비" 키워드 검색량` : "트렌드 관찰값")}</span>
                    </article>
                    <article class="agent-analysis-trend-pill">
                        <strong>${escapeHTML(stat ? "최적" : "맥락")}</strong>
                        <span>${escapeHTML(stat ? "트렌드 진입 타이밍" : "레퍼런스 상황 요약")}</span>
                    </article>
                </div>
            </div>
        </section>
    `;
}

function buildGroundingLines(sources, claims, submission) {
    const sourceItems = Array.isArray(sources) ? sources : [];
    const claimItems = Array.isArray(claims) ? claims : [];
    const rows = [
        ...sourceItems.slice(0, 3).map((item) => item?.title || item?.url || ""),
        ...claimItems.slice(0, 3).map((item) => item?.claim || ""),
    ].filter(Boolean);
    const fallback = submission?.normalizedSourceUrl || submission?.sourceUrl || "추가 근거 없음";
    return (rows.length ? rows : [fallback]).map((item, index) => `
        <article class="agent-analysis-line-item">
            <strong>${escapeHTML(index < sourceItems.length ? "근거 출처" : "근거 기반 주장")}</strong>
            <p>${escapeHTML(String(item))}</p>
        </article>
    `).join("");
}

function splitAudienceChips(value) {
    return splitLines(value).flatMap((item) => String(item).split(/[·,]/)).map((item) => item.trim()).filter(Boolean).slice(0, 4);
}

function normalizeAudienceKeywords(keywords, fallbackText) {
    const values = Array.isArray(keywords)
        ? keywords.map((item) => String(item || "").trim()).filter(Boolean)
        : [];
    return (values.length ? values : splitAudienceChips(fallbackText)).slice(0, 4);
}

function splitLines(value) {
    return arrayOrSingle(value)
        .flatMap((item) => String(item || "").split(/\n|\. /))
        .map((item) => item.trim())
        .filter(Boolean);
}

function normalizeMiniBadge(title, index) {
    if (title.includes("CTA")) {
        return ["링크", "멘트", "효과"][index] || String(index + 1);
    }
    if (title.includes("편집")) {
        return ["컷", "그래픽", "BGM", "강조"][index] || String(index + 1);
    }
    return String(index + 1);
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
    const hiddenTypes = new Set(["planning_summary", "candidate_angles", "system_summary", "refresh_request", "pt1_complete", "workspace_entered"]);
    const filtered = source.filter((message) => !hiddenTypes.has(String(message?.messageType || "").toLowerCase()));
    return filtered;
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
        pt1_complete: "PT.1 완료",
        workspace_entered: "PT.2 진입",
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
                draft.draft.planningPt1Answers[questionId] = optionLabel;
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
                if (questionId) {
                    draft.draft.planningPt1Answers[questionId] = optionLabel;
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

    const planningCustomButtons = Array.from(document.querySelectorAll("[data-planning-custom-submit]"));
    planningCustomButtons.forEach((button) => {
        if (button.dataset.agentModernBound) {
            return;
        }
        button.dataset.agentModernBound = "1";
        button.addEventListener("click", async () => {
            const questionId = button.getAttribute("data-planning-question-id") || "";
            const slotKey = button.getAttribute("data-planning-slot-key") || questionId;
            const questionTitle = button.getAttribute("data-planning-question-title") || "";
            const container = button.closest(".agent-planning-bridge-custom") || button.parentElement;
            const escapedQuestionId = typeof CSS !== "undefined" && typeof CSS.escape === "function"
                ? CSS.escape(questionId)
                : questionId.replace(/["\\]/g, "\\$&");
            const input = container?.querySelector(`[data-planning-custom-input="${escapedQuestionId}"]`) || container?.querySelector("[data-planning-custom-input]");
            const customValue = String(input?.value || "").trim();
            if (!customValue) {
                input?.focus();
                return;
            }
            updateState((draft) => {
                draft.draft.planningMessage = buildPlanningOptionDraft(questionTitle, customValue);
                draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
                if (questionId) {
                    draft.draft.planningPt1Answers[questionId] = customValue;
                }
            });
            renderCurrentPage();
            try {
                if (typeof submitPlanningQuestionAnswer === "function") {
                    await submitPlanningQuestionAnswer({
                        questionId,
                        slotKey,
                        questionTitle,
                        optionId: "custom",
                        optionLabel: customValue,
                        optionValue: customValue,
                        customValue,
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

    const planningFormButtons = Array.from(document.querySelectorAll("[data-planning-form-submit]"));
    planningFormButtons.forEach((button) => {
        if (button.dataset.agentModernBound) {
            return;
        }
        button.dataset.agentModernBound = "1";
        button.addEventListener("click", async () => {
            const questionId = button.getAttribute("data-planning-question-id") || "";
            const slotKey = button.getAttribute("data-planning-slot-key") || questionId;
            const questionTitle = button.getAttribute("data-planning-question-title") || "";
            const container = button.closest(".agent-planning-bridge-form") || button.parentElement;
            const inputs = Array.from(container?.querySelectorAll("[data-planning-form-input]") || []);
            const fieldValues = {};
            let firstMissing = null;
            inputs.forEach((input) => {
                const fieldKey = input.getAttribute("data-planning-field-key") || "";
                const value = String(input.value || "").trim();
                if (fieldKey) {
                    fieldValues[fieldKey] = value;
                }
                if (!value && input.getAttribute("data-planning-field-required") === "true" && !firstMissing) {
                    firstMissing = input;
                }
            });
            if (firstMissing) {
                firstMissing.focus();
                return;
            }
            const customValue = buildPlanningFormAnswerSummary(inputs, fieldValues);
            if (!customValue) {
                inputs[0]?.focus();
                return;
            }
            updateState((draft) => {
                draft.draft.planningMessage = buildPlanningOptionDraft(questionTitle, customValue);
                draft.draft.planningPt1Answers = draft.draft.planningPt1Answers || {};
                if (questionId) {
                    draft.draft.planningPt1Answers[questionId] = customValue;
                }
            });
            renderCurrentPage();
            try {
                if (typeof submitPlanningQuestionAnswer === "function") {
                    await submitPlanningQuestionAnswer({
                        questionId,
                        slotKey,
                        questionTitle,
                        answerType: "form",
                        fieldValues,
                        customValue,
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
        input.addEventListener("keydown", (event) => {
            if (event.key !== "Enter") {
                return;
            }
            event.preventDefault();
            input.closest(".agent-planning-bridge-custom")?.querySelector("[data-planning-custom-submit]")?.click();
        });
    });
}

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
