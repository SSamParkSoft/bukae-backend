(() => {
    const {
        ANALYSIS_PAGE_BACKGROUND_IMAGE,
        AGENT_TEST_LOGO_IMAGE
    } = window.AgentTestConfig || {};
    const {
        buildAgentIcon,
        buildExperienceHeader,
        buildExperienceSidebar,
        buildExperienceNextLink
    } = window.AgentTestViewCommon || {};

    function buildAnalysisExperiencePage({
        intakeHref,
        urlHref,
        previewImage,
        referenceUrl,
        analysisFailureHTML = "",
        tabsHTML = ""
    }) {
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
                    ${analysisFailureHTML}
                    <section class="agent-analysis-experience-content">
                        <div class="agent-analysis-experience-preview">
                            ${previewImage
                                ? `<img src="${escapeAttribute(previewImage)}" alt="분석 기준 썸네일">`
                                : `<div class="agent-empty-state">썸네일 이미지가 아직 없습니다.</div>`
                            }
                        </div>
                        <div class="agent-analysis-experience-body">
                            ${tabsHTML}
                        </div>
                    </section>
                </main>
            </div>
        `;
    }

    function buildAnalysisLoadingExperiencePage({
        urlHref,
        referenceUrl,
        statusLabel,
        currentStepLabel,
        etaLabel = "",
        elapsedLabel = "",
        stageDetailLabel = "",
        queueHintLabel = "",
        analysisFailureHTML = "",
        loadingSkeletonHTML = ""
    }) {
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
            <div class="agent-analysis-loading-page">
                <div class="agent-analysis-loading-page__image">
                    <img src="${escapeAttribute(ANALYSIS_PAGE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
                </div>
                <div class="agent-analysis-loading-page__veil" aria-hidden="true"></div>
                ${buildExperienceHeader("agent-analysis-experience")}
                ${buildExperienceSidebar("agent-analysis-experience", sidebarSections, urlHref)}
                <aside class="agent-analysis-experience-next">
                    ${buildExperienceNextLink("agent-analysis-experience", "#", "분석 대기", "is-disabled", ' aria-disabled="true" tabindex="-1"')}
                </aside>
                <main class="agent-analysis-loading-main">
                    <div class="agent-analysis-experience-reference agent-analysis-loading-reference">
                        <strong>레퍼런스 영상 URL</strong>
                        <span>${escapeHTML(referenceUrl)}</span>
                    </div>
                    ${analysisFailureHTML}
                    <section class="agent-analysis-loading-stage">
                        <div class="agent-analysis-loading-stage__indicator" aria-hidden="true">
                            <img src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="">
                        </div>
                        <div class="agent-analysis-loading-stage__copy">
                            <h1>AI 분석 중...</h1>
                            <p>${escapeHTML(statusLabel)}</p>
                            <span>${escapeHTML(currentStepLabel)}</span>
                        </div>
                        <div class="agent-analysis-loading-meta" aria-label="분석 예상 시간">
                            <div class="agent-analysis-loading-meta__row">
                                <strong>예상 소요</strong>
                                <span>${escapeHTML(etaLabel || "보통 1~3분")}</span>
                            </div>
                            <div class="agent-analysis-loading-meta__row">
                                <strong>경과 시간</strong>
                                <span>${escapeHTML(elapsedLabel || "방금 시작됨")}</span>
                            </div>
                            <div class="agent-analysis-loading-meta__row">
                                <strong>현재 처리</strong>
                                <span>${escapeHTML(stageDetailLabel || "영상 구조와 장면 근거를 확인하는 중")}</span>
                            </div>
                            <p>${escapeHTML(queueHintLabel || "영상 길이, 다운로드 대기, 고해상도 여부에 따라 시간이 달라질 수 있습니다.")}</p>
                        </div>
                        ${loadingSkeletonHTML}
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

    function buildAnalysisExperienceTabs({
        thumbnailHTML = "",
        hookHTML = "",
        structureHTML = "",
        deepDiveHTML = ""
    }) {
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
                        ${thumbnailHTML}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="hook">
                        ${hookHTML}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="structure">
                        ${structureHTML}
                    </section>
                    <section class="agent-analysis-tab-panel" data-analysis-panel="deep-dive">
                        ${deepDiveHTML}
                    </section>
                </div>
            </div>
        `;
    }

    window.AgentTestAnalysisPage = Object.freeze({
        buildAnalysisExperiencePage,
        buildAnalysisLoadingExperiencePage,
        buildAnalysisLoadingSkeleton,
        buildAnalysisExperienceTabs
    });
})();
