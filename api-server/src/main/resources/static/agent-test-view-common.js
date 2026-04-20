(() => {
    const {
        AGENT_TEST_SPACE_BACKGROUND_IMAGE,
        AGENT_TEST_LOGO_IMAGE,
        AGENT_TEST_ICON_IMAGES
    } = window.AgentTestConfig || {};

    function pageHref(path) {
        return window.agentTestModernPageHref?.(path) || path;
    }

    function buildAgentIcon(name, className = "agent-asset-icon", alt = "") {
        const src = AGENT_TEST_ICON_IMAGES?.[name];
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

    function buildExperienceStepIndex(className, number) {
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

    window.AgentTestViewCommon = Object.freeze({
        buildAgentIcon,
        buildAgentBrand,
        buildAgentProfile,
        buildExperienceStepIndex,
        buildPresetChoiceIcon,
        resolveStepIconName,
        buildGuardExperiencePage,
        buildExperienceHeader,
        buildExperienceSidebarSections,
        buildExperienceRailNav,
        buildExperienceSidebar,
        buildExperienceNextLink,
        buildExperienceNextButton
    });
})();
