(function () {
    const {
        AGENT_TEST_SPACE_BACKGROUND_IMAGE,
    } = window.AgentTestConfig || {};

    const {
        buildAgentIcon,
        buildExperienceHeader,
        buildExperienceSidebar,
        buildExperienceNextButton,
    } = window.AgentTestViewCommon || {};

    function buildGuideExperiencePage({
        guide = {},
        guidePreview = {},
        selectedArtifactType = "GUIDE_JSON",
        artifacts = [],
        processing = false,
        generationFailureHTML = "",
        chatHref = "/agent-test-chat.html",
        artifactPreview = null,
        projectId = "",
    } = {}) {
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
                    ${generationFailureHTML || ""}
                    ${processing ? `<div class="agent-guide-experience-banner">${buildGuideSkeleton()}</div>` : ""}
                    ${buildGuideSceneList(guidePreview)}
                    <section class="agent-guide-hidden-review" aria-label="generation review controls">
                        ${buildGenerationReviewCommandPanel({ guide, guidePreview, artifacts, selectedArtifactType, projectId })}
                        ${buildArtifactManifestPanel(artifacts)}
                    </section>
                    ${buildGuidePreviewDrawer(artifactPreview)}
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

    function buildGuideSceneList(guidePreview) {
        const scenes = deriveGuideScenes(guidePreview);
        return `
            <section class="agent-guide-scenes">
                ${scenes.map((scene, index) => buildGuideSceneRow(scene, index)).join("")}
            </section>
        `;
    }

    function deriveGuideScenes(guidePreview) {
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

    function buildGuideSkeleton() {
        return buildPanel({
            eyebrow: "처리 중",
            title: "생성 결과와 산출물을 준비하고 있습니다.",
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

    function buildGenerationReviewCommandPanel({ guide, guidePreview, artifacts, selectedArtifactType, projectId = "" }) {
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
        const chatHref = `/agent-test-chat.html${projectId ? `?projectId=${encodeURIComponent(projectId)}` : ""}`;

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
                            <a class="agent-button agent-button--ghost" href="${escapeAttribute(chatHref)}">기획 수정</a>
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
                    <textarea class="agent-textarea" id="agent-generation-review-revision-note" rows="3" placeholder="검수 항목을 눌러 수정 메모를 준비하세요"></textarea>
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

    function findArtifactByType(artifacts, artifactType) {
        return (artifacts || []).find((artifact) => String(artifact?.artifactType || "") === String(artifactType || "")) || null;
    }

    function buildGuidePreviewDrawer(artifactPreview) {
        if (!artifactPreview) {
            return "";
        }
        return `
            <section class="agent-preview-drawer reveal" style="--stagger:3;">
                <div class="agent-preview-drawer__head">
                    <div>
                        <strong>${escapeHTML(artifactPreview.artifactType || "산출물")}</strong>
                        <span>${escapeHTML(formatDateTime(artifactPreview.fetchedAt) || "")}</span>
                    </div>
                    <div class="agent-actions">
                        <button class="agent-button agent-button--secondary" type="button" id="agent-artifact-preview-copy">복사</button>
                        <button class="agent-button agent-button--secondary" type="button" id="agent-artifact-preview-download">다운로드</button>
                        <button class="agent-button agent-button--ghost" type="button" id="agent-artifact-preview-close">닫기</button>
                    </div>
                </div>
                <pre>${escapeHTML(artifactPreview.preview || "")}</pre>
            </section>
        `;
    }

    function buildPanel({ eyebrow = "", title = "", leadHTML = "", metaHTML = "", bodyHTML = "", footerHTML = "", className = "" }) {
        return `
            <section class="agent-panel reveal ${className}" style="--stagger:0;">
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

    function buildEmptyState(message) {
        return `<div class="agent-empty-state">${escapeHTML(message)}</div>`;
    }

    function formatArtifactTypeLabel(value) {
        const map = {
            GUIDE_JSON: "촬영 가이드",
            CAPTION_SCRIPT: "자막 스크립트",
            AUDIO_SCRIPT: "오디오 스크립트",
            STORYBOARD: "스토리보드",
        };
        return map[String(value || "").toUpperCase()] || String(value || "산출물");
    }

    function humanizeKey(key) {
        return String(key || "")
            .replace(/[_-]+/g, " ")
            .replace(/\s+/g, " ")
            .trim();
    }

    function guessObjectTitle(object, keys) {
        if (!object || typeof object !== "object") {
            return "";
        }
        for (const key of keys || []) {
            const value = object[key];
            if (value !== undefined && value !== null && String(value).trim()) {
                return String(value).trim();
            }
        }
        return "";
    }

    function compactValue(value) {
        if (value === null || value === undefined) {
            return "";
        }
        if (typeof value === "string") {
            return value.trim();
        }
        if (typeof value === "number" || typeof value === "boolean") {
            return String(value);
        }
        if (Array.isArray(value)) {
            return value.map((item) => compactValue(item)).filter(Boolean).join(", ");
        }
        if (typeof value === "object") {
            return Object.entries(value)
                .map(([key, item]) => `${humanizeKey(key)}: ${compactValue(item)}`)
                .filter((item) => !item.endsWith(": "))
                .join(" / ");
        }
        return String(value);
    }

    function summarizeObjectShape(value) {
        if (!value || (typeof value === "object" && !Array.isArray(value) && !Object.keys(value).length)) {
            return "없음";
        }
        if (Array.isArray(value)) {
            return `${value.length}개 항목`;
        }
        if (typeof value === "object") {
            return Object.keys(value).slice(0, 5).join(", ");
        }
        return compactValue(value) || "없음";
    }

    function formatDateTime(value) {
        if (!value) {
            return "";
        }
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) {
            return String(value);
        }
        return date.toLocaleString("ko-KR", {
            year: "numeric",
            month: "2-digit",
            day: "2-digit",
            hour: "2-digit",
            minute: "2-digit",
        });
    }

    window.AgentTestGuidePage = {
        buildGuideExperiencePage
    };
})();
