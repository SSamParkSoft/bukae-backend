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
        processingTitle = "",
        processingDescription = "",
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
        const canFinalizePlanning = getPlanningCanFinalize(planning, pt1Questions, draft);
        const finalPlanningBrief = getFinalPlanningBrief(brief);
        const title = isWorkspace ? "AI 기획 pt.2" : "AI 기획 pt.1";
        const subtitle = "레퍼런스 영상분석을 바탕으로 질문에 답해주세요. AI가 다음 영상의 기획 방향을 제안해 드릴게요.";
        if (typeof window.agentTestTraceFlow === "function") {
            window.agentTestTraceFlow("planning:render-decision", {
                showWorkspace: Boolean(showWorkspace),
                isWorkspace,
                isEnteringWorkspace,
                pt1QuestionCount: pt1Questions.length,
                canEnterWorkspace,
                canFinalizePlanning,
                incomingBriefStatus: brief?.status || null,
                finalPlanningBriefStatus: finalPlanningBrief?.status || null,
                messageCount: Array.isArray(messages) ? messages.length : 0,
                loadingAction
            });
        }
        const contentHTML = isWorkspace
            ? buildPlanningChatExperience({ planning, selectedAngle, messages, brief: finalPlanningBrief, draft, canFinalizePlanning })
            : buildPlanningPresetBridge({ questions: pt1Questions, canEnterWorkspace, canFinalizePlanning, readyForApproval: planning?.readyForApproval === true });
        const overlayHTML = processing ? buildPlanningExperienceLoadingOverlay({
            title: processingTitle,
            description: processingDescription,
            loadingAction
        }) : "";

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
                    brief: finalPlanningBrief,
                    project,
                    canEnterWorkspace,
                    canFinalizePlanning,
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

    function getFinalPlanningBrief(brief) {
        const status = String(brief?.status || "");
        return status === "REVIEW_READY" || status === "APPROVED" ? brief : null;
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

    function buildPlanningExperienceNextRail({ isWorkspace, guideHref, brief = null, project = {}, canEnterWorkspace = false, canFinalizePlanning = false, loadingActive = false } = {}) {
        const canOpenGuide = isProjectReadyForGeneration(project);
        const nextBody = canFinalizePlanning
            ? buildExperienceNextButton("agent-planning-experience", "planning-finalize", "다음 단계", "", !loadingActive ? "" : " disabled")
            : isWorkspace
            ? canOpenGuide
                ? buildExperienceNextLink("agent-planning-experience", guideHref, "촬영가이드로 이동")
                : buildExperienceNextButton("agent-planning-experience", "planning-finalize", "다음 단계", "", " disabled")
            : buildExperienceNextButton("agent-planning-experience", "planning-enter-workspace", "다음 단계", "", canEnterWorkspace && !loadingActive ? "" : " disabled");
        return `
            <aside class="agent-planning-experience-next">
                ${nextBody}
            </aside>
        `;
    }

    function buildPlanningPresetBridge({ questions, canEnterWorkspace = false, canFinalizePlanning = false, readyForApproval = false }) {
        if (!questions.length) {
            if (canEnterWorkspace || canFinalizePlanning) {
                return `
                    <section class="agent-planning-bridge-grid agent-planning-bridge-grid--loading">
                        <article class="agent-planning-bridge-question">
                            <div class="agent-planning-bridge-question__head">
                                <strong>READY</strong>
                                <span>${canFinalizePlanning || readyForApproval ? "최종 기획 생성을 진행할 수 있습니다" : "PT.2로 넘어갈 준비가 됐습니다"}</span>
                                <p>${canFinalizePlanning || readyForApproval ? "수집된 정보를 바탕으로 최종 기획안 생성을 시작합니다. 오른쪽의 다음 단계 버튼을 눌러 주세요." : "필수 정보가 충분히 모였습니다. 오른쪽의 다음 단계 버튼을 눌러 AI 기획 대화를 시작하세요."}</p>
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
        const customAnswers = draft?.planningPt1CustomAnswers || {};
        const fieldAnswers = draft?.planningPt1FieldValues || {};
        const clarifyingQuestions = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions : [];
        const mappedQuestions = clarifyingQuestions.map((question, index) => {
            const meta = getPlanningQuestionMeta(question, index);
            const questionId = meta.questionId;
            const slotKey = meta.slotKey;
            const questionTitle = meta.title;
            const questionText = String(question.question || question.question_text || question.questionText || questionTitle || "").trim();
            const summary = question.referenceInsight || question.rationale || question.context || "선택지를 누르면 아래 입력창에 답변 초안이 들어갑니다.";
            const fields = normalizePlanningFormFields(question.fields).map((field) => ({
                ...field,
                value: String(fieldAnswers?.[questionId]?.[field.fieldKey] ?? field.value ?? "")
            }));
            const responseType = fields.length
                ? "form"
                : String(question.responseType || question.response_type || question.questionType || question.question_type || "single_select_with_custom");
            const rawAllowCustom = question.allowCustom === true || question.allow_custom === true;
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
            const allowCustom = rawAllowCustom || (!fields.length && !options.length);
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
                customValue: String(customAnswers?.[questionId] || ""),
                customPlaceholder: question.customPlaceholder || question.custom_placeholder || "직접 답변을 입력해 주세요.",
                options,
            };
        }).filter((question) => (question.responseType === "form" && question.fields.length) || question.options.length || question.allowCustom);
        return mappedQuestions;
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
        if (getPlanningCanFinalize(planning, questions, draft)) {
            return true;
        }
        const items = Array.isArray(questions) ? questions : [];
        if (!items.length) {
            return false;
        }
        const answers = draft?.planningPt1Answers || {};
        return items.every((question) => {
            const key = String(question.questionId || "");
            return Boolean(key && String(answers[key] || "").trim());
        });
    }

    function getPlanningCanFinalize(planning, questions = [], draft = {}) {
        if (planning?.readyForApproval) {
            return false;
        }
        const items = Array.isArray(questions) ? questions : [];
        if (items.length) {
            return false;
        }
        if (planning?.ready_to_finalize === true || planning?.readyToFinalize === true) {
            return true;
        }
        const artifacts = planning?.planningArtifacts || {};
        const surface = planning?.planningSurface || {};
        const pt1Context = artifacts.pt1_question_context || artifacts.pt1QuestionContext || {};
        const detailGapState = artifacts.detail_gap_state || artifacts.detailGapState || surface.detail_gap_state || surface.detailGapState || {};
        if (
            surface.ready_to_finalize === true
            || surface.readyToFinalize === true
            || artifacts.ready_to_finalize === true
            || artifacts.readyToFinalize === true
        ) {
            return true;
        }
        if (pt1Context.ready_to_finalize === true || pt1Context.readyToFinalize === true) {
            return true;
        }
        if (detailGapState.is_sufficient === true || detailGapState.isSufficient === true) {
            return true;
        }
        return false;
    }

    function isProjectReadyForGeneration(project = {}) {
        return String(project?.status || "") === "BRIEF_APPROVED"
            && String(project?.currentStep || "") === "GENERATION"
            && Boolean(String(project?.activeBriefVersionId || "").trim());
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
                        const inputId = buildPlanningInputId(question.questionId, field.fieldKey);
                        const commonAttrs = `
                            id="${escapeAttribute(inputId)}"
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
                            <label class="agent-planning-bridge-form__field" for="${escapeAttribute(inputId)}">
                                <span>${escapeHTML(field.label || "입력 항목")}${field.required ? " *" : ""}</span>
                                ${field.inputType === "textarea"
                                    ? `<textarea ${commonAttrs} rows="3">${escapeHTML(field.value || "")}</textarea>`
                                    : `<input ${commonAttrs} type="${escapeAttribute(field.inputType || "text")}" value="${escapeAttribute(field.value || "")}">`}
                            </label>
                        `;
                    }).join("")}
                </div>
            </div>
        `;
    }

    function buildPlanningCustomAnswerField(question) {
        return `
            <div class="agent-planning-bridge-custom">
                <input
                    id="${escapeAttribute(buildPlanningInputId(question.questionId, "custom"))}"
                    type="text"
                    class="agent-planning-bridge-custom__input"
                    data-planning-custom-input="${escapeAttribute(question.questionId || "")}"
                    data-planning-question-id="${escapeAttribute(question.questionId || "")}"
                    data-planning-slot-key="${escapeAttribute(question.slotKey || question.questionId || "")}"
                    data-planning-question-title="${escapeAttribute(question.title || "")}"
                    value="${escapeAttribute(question.customValue || "")}"
                    placeholder="${escapeAttribute(question.customPlaceholder || "직접 답변을 입력해 주세요.")}"
                    aria-label="${escapeAttribute(`${question.title || "기획 질문"} 직접 입력`)}"
                >
            </div>
        `;
    }

    function buildPlanningInputId(questionId, fieldKey) {
        const safeQuestion = String(questionId || "question").replace(/[^a-zA-Z0-9_-]+/g, "_");
        const safeField = String(fieldKey || "answer").replace(/[^a-zA-Z0-9_-]+/g, "_");
        return `agent-planning-pt1-${safeQuestion}-${safeField}`;
    }

    function buildPlanningExperienceLoadingOverlay({ title = "", description = "", loadingAction = "" } = {}) {
        const resolvedTitle = title || (
            loadingAction === "planning-finalize"
                ? "최종 기획안 생성 중..."
                : "AI 기획 pt.2 준비 중..."
        );
        const resolvedDescription = description || (
            loadingAction === "planning-finalize"
                ? "수집된 답변을 바탕으로 최종 기획안을 정리하고 있습니다."
                : "PT1 답변을 정리하고 다음 질문 화면을 준비하고 있습니다."
        );
        return `
            <div class="agent-planning-loading-overlay" role="status" aria-live="polite">
                <div class="agent-planning-loading-card">
                    <div class="agent-planning-loading-mark" aria-hidden="true">
                        <img class="agent-planning-loading-mark__icon" src="${escapeAttribute(AGENT_TEST_LOGO_IMAGE)}" alt="">
                    </div>
                    <div class="agent-planning-loading-copy">
                        <strong>${escapeHTML(resolvedTitle)}</strong>
                        <p>${escapeHTML(resolvedDescription)}</p>
                    </div>
                </div>
            </div>
        `;
    }

    function buildPlanningChatExperience({ planning = {}, selectedAngle, messages, brief, draft = {}, canFinalizePlanning = false }) {
        const transcriptMessages = getVisiblePlanningMessages(messages);
        const chatMessages = buildPlanningExperienceMessages({ planning, selectedAngle, transcriptMessages, brief, draft, canFinalizePlanning });
        return `
            <section class="agent-planning-chat-experience">
                <div class="agent-planning-chat-thread">
                    ${chatMessages.map((message) => buildPlanningExperienceBubble(message)).join("")}
                </div>
                ${buildPlanningBriefPreview(brief)}
                ${buildPlanningExperienceComposer({ brief, draft, canFinalizePlanning })}
                <div class="agent-planning-chat-spacer" aria-hidden="true"></div>
            </section>
        `;
    }

    function buildPlanningExperienceMessages({ planning = {}, selectedAngle, transcriptMessages, brief, draft = {}, canFinalizePlanning = false }) {
        const baseMessages = [];
        const nextQuestion = Array.isArray(planning?.clarifyingQuestions) ? planning.clarifyingQuestions[0] : null;
        const hasRenderedNextQuestion = transcriptHasQuestion(transcriptMessages, nextQuestion);
        if (!transcriptMessages.length && nextQuestion?.question) {
            baseMessages.push(buildPlanningQuestionMessage(nextQuestion));
        }
        if (transcriptMessages.length) {
            transcriptMessages.forEach((message) => {
                baseMessages.push({
                    role: String(message.role || "assistant").toLowerCase() === "user" ? "user" : "assistant",
                    html: `<p>${escapeHTML(message.content || "")}</p>`,
                });
            });
        }
        if (transcriptMessages.length && nextQuestion?.question && !hasRenderedNextQuestion && !brief && !canFinalizePlanning) {
            baseMessages.push(buildPlanningQuestionMessage(nextQuestion));
        }
        if (brief) {
            baseMessages.push({
                role: "assistant",
                html: "<p>최종 기획안이 준비됐어요. 확인 후 오른쪽 버튼을 눌러 촬영가이드와 스크립트 생성으로 이동해 주세요.</p>",
            });
        } else if (canFinalizePlanning) {
            baseMessages.push({
                role: "assistant",
                html: "<p>필요한 정보가 충분히 모였어요. 이제 최종 기획안을 생성하겠습니다. 오른쪽의 다음 단계 버튼을 눌러 주세요.</p>",
            });
        }
        return baseMessages;
    }

    function buildPlanningQuestionMessage(question) {
        const reference = question.referenceInsight || question.reference_insight
            ? `<p class="agent-planning-chat-meta">${escapeHTML(question.referenceInsight || question.reference_insight)}</p>`
            : "";
        return {
            role: "assistant",
            html: `${reference}<p>${escapeHTML(question.question || "")}</p>`,
        };
    }

    function buildPlanningBriefPreview(brief) {
        if (!brief) {
            return "";
        }
        const projectBrief = brief.projectBrief && typeof brief.projectBrief === "object" ? brief.projectBrief : {};
        const briefRows = [
            ["핵심 상품", pickBriefValue(projectBrief, ["product_name", "productName", "core_subject", "coreSubject"])],
            ["타겟", pickBriefValue(projectBrief, ["target_audience", "targetAudience"])],
            ["핵심 메시지", pickBriefValue(projectBrief, ["core_message", "coreMessage"])],
            ["훅 방향", pickBriefValue(projectBrief, ["hook_direction", "hookDirection"])],
            ["CTA", pickBriefValue(projectBrief, ["cta_direction", "ctaDirection", "cta_goal", "ctaGoal"])],
        ].filter(([, value]) => value);
        const status = String(brief.status || "DRAFT");
        return `
            <section class="agent-planning-brief-preview" aria-label="최종 기획안">
                <div class="agent-planning-brief-preview__head">
                    <div>
                        <span class="agent-chip is-neutral">최종 기획안 v${escapeHTML(String(brief.versionNo || 1))} · ${escapeHTML(formatPlanningResultStatus(status))}</span>
                        <h2>${escapeHTML(brief.title || "최종 기획안")}</h2>
                    </div>
                </div>
                ${brief.planningSummary ? `<p>${escapeHTML(sanitizeBriefDisplayValue(brief.planningSummary, { maxLength: 220 }))}</p>` : ""}
                ${briefRows.length ? `
                    <div class="agent-planning-brief-preview__grid">
                        ${briefRows.map(([label, value]) => `
                            <article>
                                <strong>${escapeHTML(label)}</strong>
                                <span>${escapeHTML(value)}</span>
                            </article>
                        `).join("")}
                    </div>
                ` : ""}
            </section>
        `;
    }

    function formatPlanningResultStatus(status) {
        if (status === "REVIEW_READY") {
            return "생성 준비 완료";
        }
        if (status === "APPROVED") {
            return "확정됨";
        }
        return "작성 중";
    }

    function pickBriefValue(source, keys) {
        for (const key of keys) {
            const value = source?.[key];
            if (Array.isArray(value)) {
                const compact = value.map((item) => sanitizeBriefDisplayValue(item)).filter(Boolean).slice(0, 3).join(", ");
                if (compact) {
                    return compact;
                }
            }
            if (value && typeof value === "object") {
                const title = value.title || value.name || value.summary || value.description;
                if (title) {
                    return sanitizeBriefDisplayValue(title);
                }
            }
            const text = sanitizeBriefDisplayValue(value);
            if (text) {
                return text;
            }
        }
        return "";
    }

    function sanitizeBriefDisplayValue(value, { maxLength = 140 } = {}) {
        let text = String(value || "").trim();
        if (!text) {
            return "";
        }
        if (text.includes("사용자 답변:")) {
            text = text.split("사용자 답변:", 2)[1] || text;
            text = text.split(" / 질문 의도:", 1)[0];
            text = text.split(" / 대상 슬롯:", 1)[0];
            text = text.split(" / 질문 맥락:", 1)[0];
        }
        text = text
            .replaceAll("질문 맥락:", "")
            .replaceAll("질문 의도:", "")
            .replaceAll("대상 슬롯:", "")
            .replace(/\s+/g, " ")
            .trim();
        if (text.includes(" / ")) {
            const parts = text.split(" / ").map((part) => part.trim()).filter(Boolean);
            text = parts[parts.length - 1] || parts[0] || text;
        }
        if (text.length > maxLength) {
            return `${text.slice(0, maxLength - 1).trim()}…`;
        }
        return text;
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

    function buildPlanningExperienceComposer({ brief, draft = {}, canFinalizePlanning = false }) {
        if (brief || canFinalizePlanning) {
            return "";
        }
        return `
            <section class="agent-planning-composer agent-planning-experience-composer">
                <label class="sr-only" for="agent-planning-message">입력</label>
                <textarea id="agent-planning-message" rows="1" placeholder="입력">${escapeHTML(draft.planningMessage || "")}</textarea>
                <label class="sr-only" for="agent-brief-revision-note">최종 기획안 수정 메모</label>
                <textarea id="agent-brief-revision-note" rows="1" hidden>${escapeHTML(draft.briefRevisionNote || "")}</textarea>
                <div class="agent-planning-experience-composer__actions">
                    <button type="button" class="agent-planning-experience-icon-button" aria-label="파일 추가">
                        ${buildAgentIcon("plus", "agent-planning-experience-icon-button__asset")}
                    </button>
                    <button type="button" class="agent-planning-experience-icon-button" data-agent-action="planning-submit-message" aria-label="메시지 보내기">
                        ${buildAgentIcon("send", "agent-planning-experience-icon-button__asset")}
                    </button>
                </div>
            </section>
        `;
    }

    function getVisiblePlanningMessages(messages) {
        const source = Array.isArray(messages) ? messages : [];
        const hiddenTypes = new Set(["planning_summary", "candidate_angles", "system_summary", "refresh_request", "planning_workspace_entered", "slot_answer"]);
        return source
            .filter((message) => !shouldHidePlanningTranscriptMessage(message, hiddenTypes))
            .sort(comparePlanningMessageCreatedAt);
    }

    function shouldHidePlanningTranscriptMessage(message, hiddenTypes) {
        const type = String(message?.messageType || message?.message_type || "").toLowerCase();
        if (hiddenTypes.has(type)) {
            return true;
        }
        if (type !== "clarifying_question") {
            return false;
        }
        const payload = message?.payload || {};
        const eventType = String(payload.event_type || payload.eventType || "").toLowerCase();
        const planningMode = String(payload.planning_mode || payload.planningMode || "").toLowerCase();
        return eventType === "pt1_question_batch" || planningMode === "pt1_fast";
    }

    function transcriptHasQuestion(messages, question) {
        const questionText = normalizeTranscriptText(question?.question || "");
        if (!questionText) {
            return false;
        }
        return (Array.isArray(messages) ? messages : []).some((message) => (
            String(message?.role || "").toLowerCase() !== "user"
            && normalizeTranscriptText(message?.content || "") === questionText
        ));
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

    function normalizeTranscriptText(value) {
        return String(value || "").replace(/\s+/g, " ").trim();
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
        buildPlanningExperiencePage,
        buildPlanningBridgeQuestions,
        getPlanningPt1CanProceed,
        getPlanningCanFinalize
    };
})();
