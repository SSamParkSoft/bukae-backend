(function () {
    function buildAnalysisExperienceTabs({ tabs = {}, benchmark = {}, submission = {}, currentStep = "", sceneRows = [], sceneCount = 0, sourceMetadata = {} } = {}) {
        return window.AgentTestAnalysisPage.buildAnalysisExperienceTabs({
            thumbnailHTML: buildThumbnailAnalysisTab(tabs.thumbnail || {}),
            hookHTML: buildHookAnalysisTab(tabs.hook || {}, { sourceMetadata, sceneCount }),
            structureHTML: buildStructureAnalysisTab(tabs.structure || {}, sceneRows),
            deepDiveHTML: buildDeepDiveAnalysisTab({ benchmark, submission, currentStep, sceneRows })
        });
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

    function buildHookAnalysisTab(tab, { sourceMetadata = {}, sceneCount = 0 } = {}) {
        const core = tab.coreCard || {};
        const insight = tab.insightBox || {};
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
                                    <span class="agent-analysis-hook-metric__icon">${window.AgentTestViewCommon.buildAgentIcon(item.icon, "agent-analysis-hook-metric__asset")}</span>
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

    function buildStructureAnalysisTab(tab, sceneRows = []) {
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

    function buildDeepDiveAnalysisTab({ benchmark = {}, submission = {}, currentStep = "", sceneRows = [] } = {}) {
        const deepDive = getDeepDiveAnalysis(benchmark) || {};
        const finalDeepDive = deepDive.final_deep_dive || {};
        const intrinsic = deepDive.intrinsic_analysis || {};
        const grounding = deepDive.grounding || {};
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

    function getDeepDiveAnalysis(benchmark) {
        return benchmark?.analysisRawPayload?.deep_dive_analysis
            || benchmark?.deepDiveAnalysis
            || benchmark?.rawAnalysis?.deep_dive_analysis
            || null;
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
                    ${window.AgentTestViewCommon.buildAgentIcon("deepDive", "agent-analysis-key-callout__icon")}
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

    function compactNumber(value) {
        const number = Number(value || 0);
        if (!Number.isFinite(number) || number <= 0) {
            return "0";
        }
        if (number >= 100000000) {
            return `${(number / 100000000).toFixed(1)}억`;
        }
        if (number >= 10000) {
            return `${(number / 10000).toFixed(1)}만`;
        }
        return number.toLocaleString("ko-KR");
    }

    window.AgentTestAnalysisTabs = {
        buildAnalysisExperienceTabs
    };
})();
