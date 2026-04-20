(() => {
    const {
        URL_HERO_BACKGROUND_IMAGE
    } = window.AgentTestConfig || {};
    const {
        buildAgentIcon,
        buildExperienceHeader,
        buildExperienceSidebarSections
    } = window.AgentTestViewCommon || {};

    const SIDEBAR_SECTIONS = [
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
    ];

    function buildOdyssey(lines, extraClassName = "") {
        return `
            <aside class="agent-url-hero-odyssey ${escapeAttribute(extraClassName)}" aria-hidden="true">
                <div class="agent-url-hero-odyssey__title">my Odyssey</div>
                <div class="agent-url-hero-odyssey__list">
                    ${lines.concat(lines, lines).map((line) => `
                        <span>${escapeHTML(line)}</span>
                    `).join("")}
                </div>
            </aside>
        `;
    }

    function buildSidebar(extraClassName = "") {
        return `
            <aside class="agent-url-hero-sidebar ${escapeAttribute(extraClassName)}">
                ${buildExperienceSidebarSections("agent-url-hero-sidebar", SIDEBAR_SECTIONS)}
            </aside>
        `;
    }

    function buildSharedHeroChrome({ sidebarClassName = "", homeHref = "" } = {}) {
        return `
            <div class="agent-url-hero-page__image">
                <img src="${escapeAttribute(URL_HERO_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
            </div>
            <div class="agent-url-hero-page__veil" aria-hidden="true"></div>
            ${homeHref ? buildExperienceHeader("agent-url-hero", homeHref) : buildExperienceHeader("agent-url-hero")}
            ${buildSidebar(sidebarClassName)}
        `;
    }

    function buildHubExperiencePage({
        currentStep,
        googleLoginHref,
        hasProject,
        hasJwtToken,
        nextHref,
        odysseyLines,
        loadingBannerHTML = "",
        errorBannerHTML = "",
        backgroundFailureBannerHTML = "",
        processModalHTML = ""
    }) {
        return `
            <div class="agent-url-hero-page agent-hub-start-page">
                ${buildSharedHeroChrome({
                    sidebarClassName: "agent-hub-start-sidebar"
                })}
                <main class="agent-url-hero-main agent-hub-start-main">
                    <div class="agent-url-hero-main__copy">
                        <p class="agent-url-hero-main__eyebrow">bukae. Chat. Plan. Create.</p>
                        <h1>Plan Your Shorts</h1>
                        <p class="agent-url-hero-main__description">번뜩이는 레퍼런스 영상으로, 나만의 AI 숏폼 기획을 완성하세요.</p>
                    </div>
                    ${loadingBannerHTML}
                    ${errorBannerHTML}
                    ${backgroundFailureBannerHTML}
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
                ${buildOdyssey(odysseyLines, "agent-hub-start-odyssey")}
                ${processModalHTML}
            </div>
        `;
    }

    function buildUrlExperiencePage({
        sourceValue,
        odysseyLines,
        loadingBannerHTML = "",
        errorBannerHTML = "",
        backgroundFailureBannerHTML = ""
    }) {
        return `
            <div class="agent-url-hero-page">
                ${buildSharedHeroChrome()}
                <main class="agent-url-hero-main">
                    <div class="agent-url-hero-main__copy">
                        <p class="agent-url-hero-main__eyebrow">bukae. Chat. Plan. Create.</p>
                        <h1>Plan Your Shorts</h1>
                        <p class="agent-url-hero-main__description">번뜩이는 레퍼런스 영상으로, 나만의 AI 숏폼 기획을 완성하세요.</p>
                    </div>
                    ${loadingBannerHTML}
                    ${errorBannerHTML}
                    ${backgroundFailureBannerHTML}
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
                ${buildOdyssey(odysseyLines)}
            </div>
        `;
    }

    window.AgentTestStartPages = Object.freeze({
        buildHubExperiencePage,
        buildUrlExperiencePage
    });
})();
