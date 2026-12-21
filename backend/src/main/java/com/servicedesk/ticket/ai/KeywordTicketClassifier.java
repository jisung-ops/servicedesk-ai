package com.servicedesk.ticket.ai;

import java.util.List;
import java.util.Map;

import com.servicedesk.ticket.Sentiment;
import com.servicedesk.ticket.TicketClassification;
import com.servicedesk.ticket.TicketModule;
import com.servicedesk.ticket.TicketPriority;
import com.servicedesk.ticket.TicketType;

/**
 * 키워드 규칙으로 분류하는 간이 분류기. Gemini API 키 없이도 앱과 테스트가 돌아가게 하려고 둔다.
 * 띄어쓰기 차이("안 옵니다"/"안옵니다")를 없애려고 공백을 지운 뒤 비교한다.
 */
public class KeywordTicketClassifier implements TicketClassifier {

    /** 업무 영역별 단서. 제목에 나오면 2점, 내용에 나오면 1점. 동점이면 먼저 적힌 영역. */
    private static final Map<TicketModule, List<String>> MODULE_WORDS = Map.of(
            TicketModule.ORDER_PAYMENT, List.of("주문", "결제", "카드", "환불", "취소", "장바구니"),
            TicketModule.SETTLEMENT, List.of("정산", "회계", "세금", "계산서", "합계", "금액", "매출"),
            TicketModule.INVENTORY, List.of("재고", "입고", "출고", "배송", "물류", "창고", "반품"),
            TicketModule.ACCOUNT, List.of("계정", "로그인", "비밀번호", "권한", "가입", "아이디"),
            TicketModule.NOTIFICATION, List.of("알림", "메일", "문자", "푸시", "메시지"),
            TicketModule.REPORT, List.of("엑셀", "다운로드", "보고서", "리포트", "통계", "출력"));

    private static final List<String> REPEAT_COMPLAINT = List.of("번째문의", "아직도", "여전히", "언제해결", "몇번", "또같은");
    private static final List<String> BUG = List.of("오류", "에러", "안됩", "안되", "안옵", "안와", "맞지않", "남아있",
            "실패", "멈췄", "멈춤", "장애", "느려", "깨져");
    private static final List<String> FEATURE = List.of("추가해", "기능요청", "개선", "있으면좋", "지원해주", "만들어주");
    private static final List<String> NEGATIVE = List.of("항의", "불편", "답답", "화가", "실망", "빨리", "아직도", "여전히");
    private static final List<String> POSITIVE = List.of("감사", "고맙", "좋아요", "만족");
    /** 피해가 넓게 퍼졌다는 단서. 오류와 함께 나오면 긴급. ("긴급" 같은 고객의 표현만으로는 올리지 않는다.) */
    private static final List<String> WIDE_IMPACT = List.of("전체", "모든", "장애", "중단", "멈췄", "건이넘", "명이넘",
            "접속이안", "항의");

    @Override
    public TicketClassification classify(String title, String content) {
        String t = normalize(title);
        String all = t + normalize(content);

        TicketType type;
        if (containsAny(all, REPEAT_COMPLAINT)) {
            type = TicketType.COMPLAINT;
        } else if (containsAny(all, BUG)) {
            type = TicketType.BUG;
        } else if (containsAny(all, FEATURE)) {
            type = TicketType.FEATURE_REQUEST;
        } else {
            type = TicketType.QUESTION;
        }

        Sentiment sentiment = type == TicketType.COMPLAINT || containsAny(all, NEGATIVE) ? Sentiment.NEGATIVE
                : containsAny(all, POSITIVE) ? Sentiment.POSITIVE
                : Sentiment.NEUTRAL;

        TicketPriority priority = switch (type) {
            case BUG -> containsAny(all, WIDE_IMPACT) ? TicketPriority.URGENT
                    : sentiment == Sentiment.NEGATIVE ? TicketPriority.HIGH
                    : TicketPriority.NORMAL;
            case COMPLAINT -> TicketPriority.HIGH;
            case FEATURE_REQUEST -> TicketPriority.LOW;
            case QUESTION -> TicketPriority.NORMAL;
        };

        return new TicketClassification(type, module(t, normalize(content)), sentiment, priority,
                "키워드 규칙으로 분류했습니다(AI 미연결).");
    }

    @Override
    public String name() {
        return "키워드 규칙";
    }

    private static TicketModule module(String title, String content) {
        TicketModule best = TicketModule.OTHER;
        int bestScore = 0;
        // Map.of는 순서가 없으므로 enum 선언 순서로 돌아 동점일 때 결과가 매번 같게 한다.
        for (TicketModule m : TicketModule.values()) {
            int score = 0;
            for (String w : MODULE_WORDS.getOrDefault(m, List.of())) {
                score += (title.contains(w) ? 2 : 0) + (content.contains(w) ? 1 : 0);
            }
            if (score > bestScore) {
                best = m;
                bestScore = score;
            }
        }
        return best;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "");
    }

    private static boolean containsAny(String text, List<String> words) {
        return words.stream().anyMatch(text::contains);
    }
}
