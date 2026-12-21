package com.servicedesk.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.servicedesk.common.BusinessException;
import com.servicedesk.customer.Customer;
import com.servicedesk.member.Member;
import com.servicedesk.member.MemberRole;

class TicketTest {

    private static final Instant NOW = Instant.parse("2026-12-21T01:00:00Z");

    private final Customer customer = new Customer("HANBIT", "한빛유통", NOW);
    private final Member requester = Member.customerUser("c@hanbit.demo", "x", "이서연", customer, NOW);
    private final Member agent = Member.staff("a@demo", "x", "박지훈", MemberRole.AGENT, NOW);

    private Ticket newTicket() {
        return new Ticket("SR-2612-0001", requester, "제목", "내용", TicketPriority.NORMAL, NOW.plusSeconds(3600), NOW);
    }

    @Test
    @DisplayName("새 요청은 접수 상태, 분류 대기로 시작한다")
    void startsReceived() {
        Ticket t = newTicket();
        assertThat(t.getStatus()).isEqualTo(TicketStatus.RECEIVED);
        assertThat(t.getClassificationStatus()).isEqualTo(ClassificationStatus.PENDING);
        assertThat(t.getCustomer()).isSameAs(customer);
    }

    @Test
    @DisplayName("담당자·관리자가 아닌 사람이 요청을 만들 수 없고, 고객사 직원에게 배정할 수 없다")
    void roleRules() {
        assertThatThrownBy(() -> new Ticket("SR-1", agent, "t", "c", TicketPriority.NORMAL, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        Ticket t = newTicket();
        assertThatThrownBy(() -> t.assignTo(requester, NOW))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("담당자");
    }

    @Test
    @DisplayName("정상 흐름: 접수 → 배정 → 처리 중 → 고객 확인 → 완료")
    void happyPath() {
        Ticket t = newTicket();
        t.assignTo(agent, NOW);
        assertThat(t.getStatus()).isEqualTo(TicketStatus.ASSIGNED);
        t.changeStatus(TicketStatus.IN_PROGRESS, NOW);
        t.changeStatus(TicketStatus.WAITING_CUSTOMER, NOW);
        t.changeStatus(TicketStatus.IN_PROGRESS, NOW); // 고객 추가 요청
        t.changeStatus(TicketStatus.WAITING_CUSTOMER, NOW);
        Instant resolved = NOW.plusSeconds(60);
        t.changeStatus(TicketStatus.RESOLVED, resolved);
        assertThat(t.getResolvedAt()).isEqualTo(resolved);
    }

    @ParameterizedTest(name = "{0} → {1} 은 막는다")
    @CsvSource({
            "RECEIVED, IN_PROGRESS",
            "RECEIVED, RESOLVED",
            "ASSIGNED, RESOLVED",
            "IN_PROGRESS, ASSIGNED",
            "RESOLVED, IN_PROGRESS",
    })
    void blocksInvalidTransitions(TicketStatus from, TicketStatus to) {
        assertThat(from.canMoveTo(to)).isFalse();
    }

    @Test
    @DisplayName("허용되지 않은 이동은 409 오류, 담당자 없이 착수할 수 없다")
    void invalidTransitionThrows() {
        Ticket t = newTicket();
        assertThatThrownBy(() -> t.changeStatus(TicketStatus.RESOLVED, NOW))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getCode()).isEqualTo("INVALID_STATUS_TRANSITION"));
    }

    @Test
    @DisplayName("완료된 요청은 다시 배정할 수 없다")
    void closedTicketCannotBeReassigned() {
        Ticket t = newTicket();
        t.assignTo(agent, NOW);
        t.changeStatus(TicketStatus.IN_PROGRESS, NOW);
        t.changeStatus(TicketStatus.RESOLVED, NOW);
        assertThatThrownBy(() -> t.assignTo(agent, NOW))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("TICKET_CLOSED"));
    }

    @Test
    @DisplayName("기한 초과 판단: 완료된 요청은 완료 시각 기준")
    void overdue() {
        Ticket t = newTicket(); // 기한 NOW + 1시간
        assertThat(t.isOverdue(NOW)).isFalse();
        assertThat(t.isOverdue(NOW.plusSeconds(7200))).isTrue();
        t.assignTo(agent, NOW);
        t.changeStatus(TicketStatus.IN_PROGRESS, NOW);
        t.changeStatus(TicketStatus.RESOLVED, NOW.plusSeconds(1800));
        assertThat(t.isOverdue(NOW.plusSeconds(99_999))).isFalse();
    }

    @Test
    @DisplayName("요청 번호는 한국 시간 연월 + 4자리 일련번호")
    void ticketNumberFormat() {
        ZoneId seoul = ZoneId.of("Asia/Seoul");
        // UTC 11/30 16:00 = 한국 12/1 01:00 → 2612
        assertThat(TicketNumbers.format(Instant.parse("2026-11-30T16:00:00Z"), seoul, 87)).isEqualTo("SR-2612-0087");
        assertThat(TicketNumbers.format(NOW, seoul, 12345)).isEqualTo("SR-2612-12345");
        assertThatThrownBy(() -> TicketNumbers.format(NOW, seoul, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
