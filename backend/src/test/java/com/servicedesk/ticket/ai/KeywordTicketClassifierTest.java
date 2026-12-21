package com.servicedesk.ticket.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.servicedesk.ticket.Sentiment;
import com.servicedesk.ticket.TicketClassification;
import com.servicedesk.ticket.TicketModule;
import com.servicedesk.ticket.TicketPriority;
import com.servicedesk.ticket.TicketType;

/** API 키 없이 쓰는 키워드 분류기. 시연 데이터의 요청들이 그럴듯하게 분류되는지 확인한다. */
class KeywordTicketClassifierTest {

    private final KeywordTicketClassifier classifier = new KeywordTicketClassifier();

    @Test
    @DisplayName("결제 오류가 여러 건에 퍼졌으면: 오류 · 주문·결제 · 불만 · 긴급")
    void widespreadPaymentBug() {
        TicketClassification c = classifier.classify("결제 완료 후 주문 상태가 '결제 대기'로 남아 있습니다",
                "카드 결제가 끝난 주문이 계속 '결제 대기'로 보입니다. 항의 전화가 계속 오고 있습니다. 확인된 주문만 30건이 넘습니다.");
        assertThat(c).extracting(TicketClassification::type, TicketClassification::module,
                        TicketClassification::sentiment, TicketClassification::priority)
                .containsExactly(TicketType.BUG, TicketModule.ORDER_PAYMENT, Sentiment.NEGATIVE, TicketPriority.URGENT);
    }

    @Test
    @DisplayName("정산 엑셀 합계 차이: 제목에 정산 단서가 더 많으면 보고서가 아니라 정산·회계")
    void settlementOverReport() {
        TicketClassification c = classifier.classify("월말 정산 엑셀 다운로드 시 금액 합계가 맞지 않음",
                "정산 화면 합계와 엑셀로 받은 파일의 합계가 12,000원 차이 납니다.");
        assertThat(c.type()).isEqualTo(TicketType.BUG);
        assertThat(c.module()).isEqualTo(TicketModule.SETTLEMENT);
        assertThat(c.priority()).isEqualTo(TicketPriority.NORMAL);
    }

    @Test
    @DisplayName("같은 문제로 반복 문의하면 불만 · 높음. 띄어쓰기가 달라도 같은 단어로 본다")
    void repeatedComplaint() {
        TicketClassification c = classifier.classify("같은 문제로 세 번째 문의합니다. 아직도 알림 메일이 안옵니다",
                "지난주에도 말씀드렸는데 주문 알림 메일이 여전히 오지 않습니다.");
        assertThat(c.type()).isEqualTo(TicketType.COMPLAINT);
        assertThat(c.module()).isEqualTo(TicketModule.NOTIFICATION);
        assertThat(c.sentiment()).isEqualTo(Sentiment.NEGATIVE);
        assertThat(c.priority()).isEqualTo(TicketPriority.HIGH);
    }

    @Test
    @DisplayName("사용법 문의는 문의 · 보통, 개선 제안은 기능 요청 · 낮음")
    void questionAndFeature() {
        TicketClassification question = classifier.classify("신규 직원 계정 일괄 등록 방법 문의",
                "신규 입사자 15명의 계정을 한 번에 만들 수 있는 방법이 있을까요?");
        assertThat(question.type()).isEqualTo(TicketType.QUESTION);
        assertThat(question.module()).isEqualTo(TicketModule.ACCOUNT);
        assertThat(question.priority()).isEqualTo(TicketPriority.NORMAL);

        TicketClassification feature = classifier.classify("재고 화면에 창고별 필터 추가 요청",
                "창고별로 볼 수 있는 필터를 추가해 주시면 좋겠습니다. 감사합니다.");
        assertThat(feature.type()).isEqualTo(TicketType.FEATURE_REQUEST);
        assertThat(feature.module()).isEqualTo(TicketModule.INVENTORY);
        assertThat(feature.sentiment()).isEqualTo(Sentiment.POSITIVE);
        assertThat(feature.priority()).isEqualTo(TicketPriority.LOW);
    }

    @Test
    @DisplayName("고객이 '긴급'이라고 써도 내용상 피해가 없으면 긴급으로 올리지 않는다")
    void customerCannotSelfEscalate() {
        TicketClassification c = classifier.classify("[긴급] 긴급으로 처리해 주세요",
                "보고서 글꼴을 바꾸는 방법을 알려 주세요.");
        assertThat(c.priority()).isNotEqualTo(TicketPriority.URGENT);
    }

    @Test
    @DisplayName("단서가 없으면 기타 · 문의")
    void fallback() {
        TicketClassification c = classifier.classify("안녕하세요", "확인 부탁드립니다.");
        assertThat(c.module()).isEqualTo(TicketModule.OTHER);
        assertThat(c.type()).isEqualTo(TicketType.QUESTION);
    }
}
