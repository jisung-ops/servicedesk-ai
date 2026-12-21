package com.servicedesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.servicedesk.auth.MemberPrincipal;
import com.servicedesk.member.MemberRepository;
import com.servicedesk.ticket.ClassificationStatus;
import com.servicedesk.ticket.Sentiment;
import com.servicedesk.ticket.Ticket;
import com.servicedesk.ticket.TicketDtos.CreateTicketRequest;
import com.servicedesk.ticket.TicketDtos.TicketDetailResponse;
import com.servicedesk.ticket.TicketDtos.UpdateClassificationRequest;
import com.servicedesk.ticket.TicketHistory.Action;
import com.servicedesk.ticket.TicketModule;
import com.servicedesk.ticket.TicketPriority;
import com.servicedesk.ticket.TicketRepository;
import com.servicedesk.ticket.TicketService;
import com.servicedesk.ticket.TicketType;
import com.servicedesk.ticket.ai.TicketClassificationService;
import com.servicedesk.ticket.ai.TicketClassifier;
import com.servicedesk.ticket.sla.BusinessCalendar;

/**
 * 요청 등록 → (커밋 후 백그라운드) 분류 → 결과 반영까지 실제 PostgreSQL로 확인한다.
 * API 키가 없는 테스트 환경이라 키워드 분류기가 쓰인다. Docker가 없으면 건너뛴다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class ClassificationIntegrationTest {

    private static final String FAILING_TITLE = "분류 실패 테스트";

    @Autowired
    TicketService ticketService;

    @Autowired
    TicketClassificationService classificationService;

    @Autowired
    TicketRepository ticketRepository;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    BusinessCalendar calendar;

    @MockitoSpyBean
    TicketClassifier classifier;

    private MemberPrincipal principal(String email) {
        return MemberPrincipal.from(memberRepository.findByEmail(email).orElseThrow());
    }

    private Long create(String title, String content) {
        return ticketService.create(principal("customer@hanbit.demo"), new CreateTicketRequest(title, content))
                .summary().id();
    }

    /** 백그라운드 분류가 끝날 때까지 기다린다(최대 10초). */
    private Ticket awaitClassification(Long id, ClassificationStatus expected) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            Ticket t = ticketRepository.findById(id).orElseThrow();
            if (t.getClassificationStatus() == expected) {
                return t;
            }
            Thread.sleep(100);
        }
        return fail("요청 %d가 10초 안에 %s 상태가 되지 않았습니다.", id, expected);
    }

    @Test
    @DisplayName("등록하면 커밋 후 자동 분류되고, 긴급도에 맞춰 처리 기한이 다시 계산된다")
    void classifiesAfterCreate() throws Exception {
        Long id = create("결제 시스템 전체 장애", "모든 주문에서 결제가 실패합니다. 빨리 해결해 주세요.");

        Ticket t = awaitClassification(id, ClassificationStatus.DONE);

        assertThat(t.getType()).isEqualTo(TicketType.BUG);
        assertThat(t.getModule()).isEqualTo(TicketModule.ORDER_PAYMENT);
        assertThat(t.getPriority()).isEqualTo(TicketPriority.URGENT);
        assertThat(t.getDueAt()).isEqualTo(
                calendar.plusBusinessHours(t.getCreatedAt(), TicketPriority.URGENT.slaBusinessHours()));
        assertThat(t.getClassificationAttempts()).isEqualTo(1);

        TicketDetailResponse staffView = ticketService.get(principal("agent1@servicedesk.demo"), id);
        assertThat(staffView.history()).anySatisfy(h -> {
            assertThat(h.action()).isEqualTo(Action.CLASSIFIED);
            assertThat(h.actor()).isNull(); // 시스템이 한 일
            assertThat(h.detail()).contains("긴급도 보통 → 긴급");
        });
        assertThat(staffView.summary().sentiment()).isEqualTo(Sentiment.NEGATIVE);
        // 고객 감정은 담당자용 정보: 고객에게는 보내지 않는다.
        assertThat(ticketService.get(principal("customer@hanbit.demo"), id).summary().sentiment()).isNull();
    }

    @Test
    @DisplayName("분류가 실패해도 요청은 접수되고 FAILED로 남으며, 주기 작업이 다시 시도해 분류한다")
    void failureIsRetried() throws Exception {
        doThrow(new IllegalStateException("모델 응답 시간 초과"))
                .when(classifier).classify(eq(FAILING_TITLE), anyString());
        Long id = create(FAILING_TITLE, "알림 메일이 오지 않습니다.");

        Ticket failed = awaitClassification(id, ClassificationStatus.FAILED);
        assertThat(failed.getClassificationAttempts()).isEqualTo(1);
        assertThat(failed.getType()).isNull();

        // 모델이 회복된 뒤 주기 작업이 돈다.
        reset(classifier);
        classificationService.retryUnfinished();

        Ticket retried = ticketRepository.findById(id).orElseThrow();
        assertThat(retried.getClassificationStatus()).isEqualTo(ClassificationStatus.DONE);
        assertThat(retried.getModule()).isEqualTo(TicketModule.NOTIFICATION);
        assertThat(retried.getClassificationAttempts()).isEqualTo(2);
        assertThat(ticketService.get(principal("agent1@servicedesk.demo"), id).history())
                .extracting(h -> h.action())
                .containsSubsequence(Action.CREATED, Action.CLASSIFY_FAILED, Action.CLASSIFIED);
    }

    @Test
    @DisplayName("담당자가 고친 분류는 자동 분류가 덮어쓰지 않고, 담당자가 재분류를 요청하면 다시 AI 결과로 바뀐다")
    void manualClassificationIsKept() throws Exception {
        MemberPrincipal agent = principal("agent1@servicedesk.demo");
        Long id = create("정산 금액 합계 오류", "정산 합계가 맞지 않습니다.");
        awaitClassification(id, ClassificationStatus.DONE);

        long version = ticketService.get(agent, id).version();
        TicketDetailResponse edited = ticketService.updateClassification(agent, id,
                new UpdateClassificationRequest(TicketType.QUESTION, TicketModule.REPORT, Sentiment.NEUTRAL,
                        TicketPriority.LOW), version);
        assertThat(edited.classificationStatus()).isEqualTo(ClassificationStatus.MANUAL);
        assertThat(edited.summary().priority()).isEqualTo(TicketPriority.LOW);

        assertThat(classificationService.classify(id)).isEqualTo(ClassificationStatus.MANUAL);
        assertThat(ticketRepository.findById(id).orElseThrow().getModule()).isEqualTo(TicketModule.REPORT);

        assertThat(classificationService.reclassify(id)).isEqualTo(ClassificationStatus.DONE);
        Ticket after = ticketRepository.findById(id).orElseThrow();
        assertThat(after.getModule()).isEqualTo(TicketModule.SETTLEMENT);
        assertThat(after.getType()).isEqualTo(TicketType.BUG);
    }
}
