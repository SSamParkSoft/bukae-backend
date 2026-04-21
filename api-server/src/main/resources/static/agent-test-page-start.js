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

    function buildGoogleMaterialButton(googleLoginHref) {
        return `
            <a class="gsi-material-button" href="${escapeAttribute(googleLoginHref)}" aria-label="Sign in with Google">
                <div class="gsi-material-button-state"></div>
                <div class="gsi-material-button-content-wrapper">
                    <div class="gsi-material-button-icon">
                        <svg version="1.1" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48" xmlns:xlink="http://www.w3.org/1999/xlink" style="display: block;" aria-hidden="true" focusable="false">
                            <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"></path>
                            <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"></path>
                            <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"></path>
                            <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"></path>
                            <path fill="none" d="M0 0h48v48H0z"></path>
                        </svg>
                    </div>
                    <span class="gsi-material-button-contents">Sign in with Google</span>
                    <span style="display: none;">Sign in with Google</span>
                </div>
            </a>
        `;
    }

    function buildLoginExperiencePage({
        googleLoginHref,
        loadingBannerHTML = "",
        errorBannerHTML = "",
        backgroundFailureBannerHTML = ""
    }) {
        return `
            <div class="agent-login-page">
                <div class="agent-login-page__image">
                    <img src="${escapeAttribute(URL_HERO_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
                </div>
                <div class="agent-login-page__veil" aria-hidden="true"></div>
                <aside class="agent-login-page__side-menu" aria-hidden="true"></aside>
                <main class="agent-login-page__main" aria-label="로그인">
                    <section class="agent-login-page__content">
                        <div class="agent-login-page__brand" aria-label="bukae">
                            <img class="agent-login-page__brand-mark" src="/assets/agent-test/logo/bukae.svg" alt="" aria-hidden="true">
                            <span class="agent-login-page__brand-text">bukae</span>
                        </div>
                        <p class="agent-login-page__tagline">Plan Your Shorts</p>
                    </section>
                    <section class="agent-login-page__actions" aria-label="Google 로그인">
                        ${loadingBannerHTML}
                        ${errorBannerHTML}
                        ${backgroundFailureBannerHTML}
                        ${buildGoogleMaterialButton(googleLoginHref)}
                        <p class="agent-login-page__terms">로그인 시 서비스 이용약관 및 개인정보 처리방침에 동의하게 됩니다.</p>
                    </section>
                </main>
            </div>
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
        if (!hasJwtToken) {
            return buildLoginExperiencePage({
                googleLoginHref,
                loadingBannerHTML,
                errorBannerHTML,
                backgroundFailureBannerHTML
            });
        }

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
        buildLoginExperiencePage,
        buildUrlExperiencePage
    });
})();
