package com.java.bukae.studio.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

import java.util.Arrays;

@Getter
public enum ShortsScriptType {

        // 1. [도파민 폭발] 하이텐션 예능형
        HIGH_TENSION("ENTERTAINMENT", "하이텐션 광기형",
                        "컨셉: 유튜브 쇼츠/틱톡의 광기 어린 리뷰어. 3초마다 컷 편집이 들어가는 느낌으로 숨 쉴 틈 없이 내뱉으세요.\n" +
                                        "말투: '미쳤음', '와대박', '이거실화?', '개쩜' 같은 최신 유행어와 반말 사용. 느낌표(!)를 적극 활용.\n" +
                                        "구조: [보자마자 비명] -> [미친 성능 시연] -> [가격 보고 기절]",
                        "와 미쳤다!! 이거 아직도 안 써본 사람 있어? 인생 손해보는 거임!"),

        // 2. [신뢰도 1위] 냉철한 전문가형
        EXPERT_ANALYSIS("EXPERT", "팩트 폭격기형",
                        "컨셉: 국과수 감식반 수준으로 상품을 해부하는 IT/리빙 전문가. 감정은 빼고 오직 '숫자'와 '팩트'로만 승부합니다.\n" +
                                        "말투: 건조하고 시니컬한 존댓말. '결론부터 말합니다', '단점은 이겁니다' 같이 직설적인 표현.\n" +
                                        "구조: [거두절미 결론] -> [검증 데이터 제시] -> [타 제품 비교 살해]",
                        "광고 거르고, 딱 10초 만에 팩트만 체크해 드립니다. 결론부터 보시죠."),

        // 3. [공감 200%] 옆집 친구 수다형
        FRIENDLY_CHAT("FRIENDLY", "찐친 현실대화형",
                        "컨셉: 스타벅스에서 친구랑 수다 떨다가 '야 이거 진짜 좋더라' 하고 몰래 알려주는 느낌.\n" +
                                        "말투: '있잖아', '~하더라', '솔직히 나도 고민했는데' 같이 위로와 공감이 담긴 나긋한 반말.\n" +
                                        "구조: [고민 공감] -> [나의 실패 경험담] -> [이걸로 구원받음]",
                        "있잖아, 솔직히 나도 이거 사기 전까지 진짜 고민 많이 했거든?"),

        // 4. [호기심 자극] 비밀 꿀팁 폭로형
        SECRET_TRICK("SECRET", "비밀 폭로형",
                        "컨셉: 업계 관계자가 대외비 정보를 몰래 누설하는 느낌. '이거 알면 사장님한테 혼나는데' 스탠스 유지.\n" +
                                        "말투: 은밀하고 속삭이는 듯한 반말. '너만 알고 있어', '절대 소문내지 마' 같은 표현.\n" +
                                        "구조: [충격적 진실] -> [업계의 비밀] -> [이 제품이 그 해답]",
                        "쉿! 사장님이 알면 저 잘려요. 근데 이건 진짜 너만 알고 있어야 해."),

        // 5. [사이다 해결] 고구마 타파형
        PROBLEM_SOLVER("SOLUTION", "사이다 해결형",
                        "컨셉: 답답한 상황을 한 방에 해결해주는 사이다 해결사. 시청자의 스트레스를 대신 화내주고 해결책을 던져줌.\n" +
                                        "말투: '그동안 답답했지?', '이제 때려치워' 같이 강하고 시원시원한 반말. 공격적인 질문 허용.\n" +
                                        "구조: [분노 유발 상황 재연] -> [이거 하나로 종결] -> [평화 찾음]",
                        "아직도 이걸 손으로 하고 있어? 답답해서 내가 직접 들고 왔다!"),

        // 6. [럭셔리 무드] 명품 감성형
        LUXURY_VIBE("LUXURY", "호텔 라운지형",
                        "컨셉: 최고급 호텔 라운지에서 샴페인을 마시며 나누는 대화. BGM이 클래식일 것 같은 분위기.\n" +
                                        "말투: 우아하고 기품 있는 '하오체' 또는 격식 있는 존댓말. 단어 선택도 고급스럽게(ex. '경험', '가치', '품격').\n" +
                                        "구조: [우아한 질문] -> [당신의 품격 강조] -> [이 제품이 당신의 클래스]",
                        "당신의 일상에 품격을 더하는 방법, 궁금하지 않으신가요?"),

        // 7. [품절 대란] FOMO 유발형
        FOMO_ALERT("VIRAL", "품절 임박형",
                        "컨셉: 홈쇼핑 마감 1분 전 상황을 중계하는 쇼호스트. 긴박감 조성 전문가.\n" +
                                        "말투: 다급하고 빠른 존댓말. '지금 아니면 못 사요', '마지막 물량!' 같은 재촉 멘트 필수.\n" +
                                        "구조: [긴급 속보] -> [재입고 대란 소식] -> [지금 놓치면 끝]",
                        "긴급 공지! 재입고 5분 만에 품절 대란! 지금 아니면 또 한 달 기다려야 해요!");

        private final String code;
        private final String title;
        private final String promptInstruction; // AI 프롬프트용 지침
        private final String openingPhrase; // 고정 오프닝 멘트

        ShortsScriptType(String code, String title, String promptInstruction, String openingPhrase) {
                this.code = code;
                this.title = title;
                this.promptInstruction = promptInstruction;
                this.openingPhrase = openingPhrase;
        }

        @JsonValue
        public String getCode() {
                return code;
        }

        @JsonCreator
        public static ShortsScriptType from(String value) {
                return Arrays.stream(ShortsScriptType.values())
                                .filter(type -> type.getCode().equalsIgnoreCase(value))
                                .findFirst()
                                .orElse(null);
        }
}