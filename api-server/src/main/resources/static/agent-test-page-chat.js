(function () {
    const {
        AGENT_TEST_SPACE_BACKGROUND_IMAGE,
        AGENT_TEST_LOGO_IMAGE,
    } = window.AgentTestConfig || {};

    const {
        buildAgentIcon,
        buildExperienceHeader,
        buildExperienceSidebar,
        buildExperienceNextLink,
        buildExperienceNextButton,
    } = window.AgentTestViewCommon || {};

    function buildPlanningExperiencePage({
        planning = {},
        angles = [],
        selectedIndex = 0,
        selectedAngle = null,
        messages = [],
        brief = null,
        briefs = [],
        showWorkspace = false,
        processing = false,
        loadingActive = false,
        loadingAction = "",
        planningFailureHTML = "",
        intakeHref = "/agent-test-intake.html",
        guideHref = "/agent-test-guide.html",
        project = {},
        draft = {},
    } = {}) {
        const isEnteringWorkspace = processing && loadingAction === "planning-enter-workspace";
        const isWorkspace = Boolean(showWorkspace) && !isEnteringWorkspace;
        const pt1Questions = buildPlanningBridgeQuestions(planning, draft);
        const canEnterWorkspace = getPlanningPt1CanProceed(planning, pt1Questions, draft);
        const title = isWorkspace ? "AI 기획 pt.2" : "AI 기획 pt.1";
        const subtitle = "레퍼런스 영상분석을 바탕으로 질문에 답해주세요. AI가 다음 영상의 기획 방향을 제안해 드릴게요.";
        const contentHTML = isWorkspace
            ? buildPlanningChatExperience({ selectedAngle, messages, brief, draft })
            : buildPlanningPresetBridge({ questions: pt1Questions, canEnterWorkspace });
        const overlayHTML = processing ? buildPlanningExperienceLoadingOverlay() : "";

        return `
            <div class="agent-planning-experience-page ${processing ? "is-processing" : ""}">
                <div class="agent-planning-experience-page__image">
                    <img src="${escapeAttribute(AGENT_TEST_SPACE_BACKGROUND_IMAGE)}" alt="" aria-hidden="true">
                </div>
                <div class="agent-planning-experience-page__veil" aria-hidden="true"></div>
                ${buildPlanningExperienceHeader()}
                ${buildPlanningExperienceSidebar(intakeHref)}
                ${buildPlanningExperienceNextRail({
                    isWorkspace,
                    guideHref,
                    canEnterWorkspace,
                    loadingActive
                })}
                <main class="agent-planning-experience-main ${isWorkspace ? "is-workspace" : ""}">
                    <div class="agent-planning-experience-heading">
                        <h1>${escapeHTML(title)}</h1>
                        <p>${escapeHTML(subtitle)}</p>
                    </div>
                    <div class="agent-planning-experience-divider"></div>
                    ${planningFailureHTML || ""}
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

    function buildPlanningExperienceNextRail({ isWorkspace, guideHref, canEnterWorkspace = false, loadingActive = false } = {}) {
        const nextBody = isWorkspace
            ? buildExperienceNextLink("agent-planning-experience", guideHref)
            : buildExperienceNextButton("agent-planning-experience", "planning-enter-workspace", "다음 단계", "", canEnterWorkspace && !loadingActive ? "" : " disabled");
        return `
            <aside class="agent-planning-experience-next">
                ${nextBody}
            </aside>
        `;
    }

    function buildPlanningPresetBridge({ questions, canEnterWorkspace = false }) {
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

    function buildPlanningBridgeQuestions(planning, draft = {}) {
        const answers = draft?.planningPt1Answers || {};
        const clarifyingQuestions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions.slice(0, 6) : [];
        const mappedQuestions = clarifyingQuestions.map((question, index) => {
            const meta = getPlanningQuestionMeta(question, index);
            const questionId = meta.questionId;
            const slotKey = meta.slotKey;
            const questionTitle = meta.title;
            const questionText = String(question.question || question.question_text || question.questionText || questionTitle || "").trim();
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
                questionText,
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

    function getPlanningPt1CanProceed(planning, questions, draft = {}) {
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
            const filledRequiredCount = requiredSlots.filter((slot) => isPlanningSlotFilled(canonicalSlotState, slot, items, draft)).length;
            const priorityFilled = prioritySlots.every((slot) => isPlanningSlotFilled(canonicalSlotState, slot, items, draft));
            return filledRequiredCount >= Math.min(3, requiredSlots.length) && priorityFilled;
        }
        const answers = draft?.planningPt1Answers || {};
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

    function isPlanningSlotFilled(canonicalSlotState, slot, questions, draft = {}) {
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
        const answers = draft?.planningPt1Answers || {};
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
                    ${(question.options || []).map((option, optionIndex) => `
                        <button
                            type="button"
                            class="agent-planning-bridge-option ${option.active ? "is-active" : ""}"
                            data-planning-question-id="${escapeAttribute(option.questionId || question.questionId || "")}"
                            data-planning-slot-key="${escapeAttribute(option.slotKey || question.slotKey || "")}"
                            data-planning-question-title="${escapeAttribute(option.questionTitle || question.title || "")}"
                            data-planning-option-id="${escapeAttribute(option.optionId || "")}"
                            data-planning-option-label="${escapeAttribute(option.label || "")}"
                            data-planning-option-value="${escapeAttribute(option.value || option.label || "")}"
                        >
                            <span>${escapeHTML(optionLetters[optionIndex] || `${optionIndex + 1}.`)}</span>
                            <strong>${escapeHTML(option.label || "선택지")}</strong>
                        </button>
                    `).join("")}
                </div>
                ${question.allowCustom ? buildPlanningCustomAnswerField(question) : ""}
            `;
        return `
            <article class="agent-planning-bridge-question">
                <div class="agent-planning-bridge-question__head">
                    <strong>${escapeHTML(question.eyebrow || `Q${index + 1}`)}</strong>
                    <span>${escapeHTML(question.questionText || question.title || "기획 질문")}</span>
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
                <div class="agent-planning-loading-mark" aria-hidden="true">
                    <img class="agent-planning-loading-mark__icon" src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="">
                </div>
                <p>AI 분석 중...</p>
            </div>
        `;
    }

    function buildPlanningChatExperience({ selectedAngle, messages, brief, draft = {} }) {
        const transcriptMessages = getVisiblePlanningMessages(messages);
        const chatMessages = buildPlanningExperienceMessages({ selectedAngle, transcriptMessages, brief, draft });
        return `
            <section class="agent-planning-chat-experience">
                <div class="agent-planning-chat-thread">
                    ${chatMessages.map((message) => buildPlanningExperienceBubble(message)).join("")}
                </div>
                ${buildPlanningExperienceComposer({ brief, draft })}
                <div class="agent-planning-chat-spacer" aria-hidden="true"></div>
            </section>
        `;
    }

    function buildPlanningExperienceMessages({ selectedAngle, transcriptMessages, brief, draft = {} }) {
        const baseMessages = [{
            role: "assistant",
            html: `
                <p>좋아요. 먼저 만들고 싶은 영상 종류를 알아야 다음 질문을 정확히 고를 수 있어요.</p>
                <p><strong>${escapeHTML(selectedAngle?.title || "선택한 기획 방향")}</strong>을 기준으로 이어서 기획을 맞춰볼게요.</p>
            `,
        }];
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
                html: `<p>${escapeHTML(draft.planningMessage || "브이로그성 영상을 제작하고 싶어.")}</p>`,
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
                html: "<p>브리프 초안이 준비됐어요. 다음 단계로 이동하기 전에 필요한 수정이 있으면 아래 입력창에 남겨주세요.</p>",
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

    function buildPlanningExperienceComposer({ brief, draft = {} }) {
        return `
            <section class="agent-planning-composer agent-planning-experience-composer">
                <label class="sr-only" for="agent-planning-message">입력</label>
                <textarea id="agent-planning-message" rows="1" placeholder="입력">${escapeHTML(draft.planningMessage || "")}</textarea>
                <label class="sr-only" for="agent-brief-revision-note">브리프 수정 메모</label>
                <textarea id="agent-brief-revision-note" rows="1" hidden>${escapeHTML(draft.briefRevisionNote || "")}</textarea>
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

    function getVisiblePlanningMessages(messages) {
        const source = Array.isArray(messages) ? messages : [];
        const hiddenTypes = new Set(["planning_summary", "candidate_angles", "system_summary", "refresh_request", "pt1_complete", "workspace_entered"]);
        return source.filter((message) => !hiddenTypes.has(String(message?.messageType || "").toLowerCase()));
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

    window.AgentTestChatPage = {
        buildPlanningExperiencePage
    };
})();
