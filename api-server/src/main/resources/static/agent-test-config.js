(() => {
    const ASSET_BASE = "/assets/agent-test";
    const SPACE_BACKGROUND_IMAGE = `${ASSET_BASE}/backgrounds/space-odyssey.webp`;

    const CATEGORY_OPTIONS = [
        "PRODUCT_PROMOTION",
        "REVIEW",
        "INFORMATION_TUTORIAL",
        "DAILY_VLOG",
        "PERSONAL_BRANDING",
        "EVENT_PROMOTION",
        "ENTERTAINMENT"
    ];

    window.AgentTestConfig = Object.freeze({
        AGENT_TEST_PAGE_FLOW: [
            { page: "hub", label: "시작", path: "/", hint: "시작 · 세션 · 토큰" },
            { page: "url", label: "벤치마크", path: "/agent-test-url.html", hint: "URL · 프로젝트" },
            { page: "analysis", label: "분석", path: "/agent-test-analysis.html", hint: "결과 읽기" },
            { page: "intake", label: "기획 설정", path: "/agent-test-intake.html", hint: "고정 입력 · 아이디어" },
            { page: "chat", label: "기획", path: "/agent-test-chat.html", hint: "기획 각도 · 브리프" },
            { page: "guide", label: "생성", path: "/agent-test-guide.html", hint: "생성 · 미리보기" }
        ],
        AGENT_TEST_SPACE_BACKGROUND_IMAGE: SPACE_BACKGROUND_IMAGE,
        URL_HERO_BACKGROUND_IMAGE: SPACE_BACKGROUND_IMAGE,
        ANALYSIS_PAGE_BACKGROUND_IMAGE: SPACE_BACKGROUND_IMAGE,
        AGENT_TEST_ASSET_BASE: ASSET_BASE,
        AGENT_TEST_LOGO_IMAGE: `${ASSET_BASE}/logo/bukae.svg`,
        AGENT_TEST_ICON_IMAGES: {
            account: `${ASSET_BASE}/icons/material-symbols-light_account-circle.svg`,
            analysis: `${ASSET_BASE}/icons/oui_nav-reports.svg`,
            preset: `${ASSET_BASE}/icons/material-symbols-light_settings-voice-outline.svg`,
            planning: `${ASSET_BASE}/icons/material-symbols-light_voice-chat-outline-sharp.svg`,
            guide: `${ASSET_BASE}/icons/mdi-light_camera.svg`,
            report: `${ASSET_BASE}/icons/mdi-light_information.svg`,
            thumbnail: `${ASSET_BASE}/icons/mdi-light_eye.svg`,
            hook: `${ASSET_BASE}/icons/game-icons_pirate-hook.svg`,
            structure: `${ASSET_BASE}/icons/material-symbols-light_split-scene-outline-rounded.svg`,
            deepDive: `${ASSET_BASE}/icons/material-symbols_star.svg`,
            heart: `${ASSET_BASE}/icons/mdi-light_heart.svg`,
            timer: `${ASSET_BASE}/icons/weui_time-outlined.svg`,
            cut: `${ASSET_BASE}/icons/fluent_cut-32-light.svg`,
            send: `${ASSET_BASE}/icons/fluent_send-48-regular.svg`,
            plus: `${ASSET_BASE}/icons/mdi-light_plus.svg`,
            visual: `${ASSET_BASE}/icons/healthicons_video-outline.svg`,
            subtitle: `${ASSET_BASE}/icons/material-symbols-light_rate-review-outline-sharp.svg`,
            audio: `${ASSET_BASE}/icons/ph_speaker-simple-high-light.svg`,
            refresh: `${ASSET_BASE}/icons/material-symbols-light_reply.svg`,
            edit: `${ASSET_BASE}/icons/fluent_cut-32-light.svg`,
            confirm: `${ASSET_BASE}/icons/material-symbols-light_face-nod-outline-rounded.svg`,
            arrow: `${ASSET_BASE}/icons/carbon_arrow-right.svg`,
            arrowLeft: `${ASSET_BASE}/icons/carbon_arrow-right-1.svg`,
            hand: `${ASSET_BASE}/icons/material-symbols-light_back-hand-outline.svg`,
            face: `${ASSET_BASE}/icons/material-symbols-light_face-outline.svg`,
            me: `${ASSET_BASE}/icons/weui_me-outlined.svg`,
            source: `${ASSET_BASE}/icons/material-symbols-light_hide-source-outline-rounded.svg`,
            computer: `${ASSET_BASE}/icons/material-symbols-light_computer-outline.svg`,
            nearMe: `${ASSET_BASE}/icons/material-symbols-light_near-me-outline.svg`,
            smiley: `${ASSET_BASE}/icons/guidance_smiley.svg`,
            education: `${ASSET_BASE}/icons/qlementine-icons_education-24.svg`,
            play: `${ASSET_BASE}/icons/mdi-light_play.svg`
        },
        AGENT_TEST_PAGE_META: {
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
        },
        REFERENCE_DIMENSION_LABELS: {
            structure: "구조",
            edit_style: "편집 리듬",
            subtitle_style: "자막 스타일",
            tone: "톤",
            hook_idea: "훅 아이디어",
            demo_style: "시연 방식",
            overall_feel: "전체 무드"
        },
        CATEGORY_LABELS: {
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
        },
        CATEGORY_OPTIONS,
        SUPPORTED_INTAKE_CATEGORIES: CATEGORY_OPTIONS,
        FACE_EXPOSURE_OPTIONS: [
            { value: "face-cam", label: "얼굴 포함 직접 출연" },
            { value: "part-shot", label: "손/신체 일부만 등장" },
            { value: "voiceover", label: "목소리만" },
            { value: "no-face", label: "화면 녹화/자료 위주" }
        ],
        DURATION_BUCKET_OPTIONS: [
            { value: "15", label: "15초 이내" },
            { value: "30", label: "15~30초" },
            { value: "45", label: "30~45초" },
            { value: "60", label: "45~60초" }
        ],
        PLATFORM_OPTIONS: [
            { value: "YOUTUBE", label: "유튜브" },
            { value: "INSTAGRAM", label: "인스타그램" },
            { value: "TIKTOK", label: "틱톡" }
        ],
        AGENT_TEST_STEP_SEQUENCE: [
            { step: "PROJECT_CREATED", title: "프로젝트 생성", description: "세션, JWT, benchmark 입력 준비" },
            { step: "BENCHMARK_INPUT", title: "벤치마크 입력", description: "실제 URL을 제출하고 분석을 시작" },
            { step: "BENCHMARK_ANALYSIS", title: "벤치마크 분석", description: "훅, 구조, 편집, CTA 근거 확인" },
            { step: "REFERENCE_SELECTION", title: "분석 근거 확인", description: "가져올 원리와 피할 요소를 읽기" },
            { step: "CATEGORY_SELECTION", title: "카테고리 선택", description: "만들 영상의 목적 확정" },
            { step: "INTAKE_FORM", title: "기획 설정", description: "고정 입력과 초기 아이디어 seed 수집" },
            { step: "PLANNING", title: "기획", description: "각도 비교, 기획 메시지, 브리프 검토" },
            { step: "BRIEF_REVIEW", title: "브리프 검토", description: "승인 또는 수정 요청" },
            { step: "GENERATION", title: "생성", description: "가이드, 스크립트, 산출물을 생성" },
            { step: "RESULT", title: "결과", description: "생성 완료와 산출물 미리보기 확인" }
        ]
    });
})();
