package com.servicedesk.demo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.servicedesk.customer.Customer;
import com.servicedesk.customer.CustomerRepository;
import com.servicedesk.member.Member;
import com.servicedesk.member.MemberRepository;
import com.servicedesk.member.MemberRole;
import com.servicedesk.ticket.Ticket;
import com.servicedesk.ticket.TicketCreatedEvent;
import com.servicedesk.ticket.TicketHistory;
import com.servicedesk.ticket.TicketHistoryRepository;
import com.servicedesk.ticket.TicketNumbers;
import com.servicedesk.ticket.TicketPriority;
import com.servicedesk.ticket.TicketRepository;
import com.servicedesk.ticket.sla.BusinessCalendar;
import com.servicedesk.ticket.sla.SlaProperties;

/**
 * 시연용 가상 데이터. DB가 비어 있을 때 한 번만 넣는다.
 * 고객사·사람 이름은 모두 지어낸 것이다. 비밀번호는 README의 시연 계정 표 참고.
 */
@Component
@ConditionalOnProperty(name = "servicedesk.demo-data.enabled", havingValue = "true")
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);
    static final String DEMO_PASSWORD = "demo1234!";

    private final CustomerRepository customerRepository;
    private final MemberRepository memberRepository;
    private final TicketRepository ticketRepository;
    private final TicketHistoryRepository historyRepository;
    private final PasswordEncoder passwordEncoder;
    private final BusinessCalendar calendar;
    private final SlaProperties slaProperties;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public DemoDataInitializer(CustomerRepository customerRepository, MemberRepository memberRepository,
            TicketRepository ticketRepository, TicketHistoryRepository historyRepository,
            PasswordEncoder passwordEncoder, BusinessCalendar calendar, SlaProperties slaProperties,
            ApplicationEventPublisher events, Clock clock) {
        this.customerRepository = customerRepository;
        this.memberRepository = memberRepository;
        this.ticketRepository = ticketRepository;
        this.historyRepository = historyRepository;
        this.passwordEncoder = passwordEncoder;
        this.calendar = calendar;
        this.slaProperties = slaProperties;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (customerRepository.count() > 0) {
            return;
        }
        Instant now = clock.instant();
        String hash = passwordEncoder.encode(DEMO_PASSWORD);

        Customer hanbit = customerRepository.save(new Customer("HANBIT", "한빛유통", now));
        Customer daehan = customerRepository.save(new Customer("DAEHAN", "대한물산", now));
        Customer seojin = customerRepository.save(new Customer("SEOJIN", "서진건설", now));

        Member hanbitUser = memberRepository.save(Member.customerUser("customer@hanbit.demo", hash, "이서연", hanbit, now));
        Member daehanUser = memberRepository.save(Member.customerUser("customer@daehan.demo", hash, "김도윤", daehan, now));
        Member seojinUser = memberRepository.save(Member.customerUser("customer@seojin.demo", hash, "박하은", seojin, now));
        memberRepository.saveAll(List.of(
                Member.staff("agent1@servicedesk.demo", hash, "박지훈", MemberRole.AGENT, now),
                Member.staff("agent2@servicedesk.demo", hash, "최유나", MemberRole.AGENT, now),
                Member.staff("admin@servicedesk.demo", hash, "정민수", MemberRole.ADMIN, now)));

        createTicket(hanbitUser, "결제 완료 후 주문 상태가 '결제 대기'로 남아 있습니다",
                "오늘 오전부터 카드 결제가 끝난 주문이 계속 '결제 대기'로 보입니다. 고객들은 결제 문자를 받았는데 주문 내역에는 대기로 떠서 항의 전화가 계속 오고 있습니다. 확인된 주문만 30건이 넘습니다.",
                now.minus(Duration.ofHours(3)));
        createTicket(daehanUser, "월말 정산 엑셀 다운로드 시 금액 합계가 맞지 않음",
                "정산 화면 합계와 엑셀로 받은 파일의 합계가 12,000원 차이 납니다. 반품 건이 빠지는 것 같습니다.",
                now.minus(Duration.ofHours(20)));
        createTicket(seojinUser, "신규 직원 계정 일괄 등록 방법 문의",
                "다음 달 신규 입사자 15명의 계정을 한 번에 만들 수 있는 방법이 있을까요?",
                now.minus(Duration.ofDays(1)));
        createTicket(hanbitUser, "같은 문제로 세 번째 문의합니다. 아직도 알림 메일이 안 옵니다",
                "지난주에도 말씀드렸는데 주문 알림 메일이 여전히 오지 않습니다. 언제 해결되나요?",
                now.minus(Duration.ofDays(2)));
        log.info("시연용 데이터를 넣었습니다: 고객사 3곳, 계정 6개, 요청 4건");
    }

    private void createTicket(Member requester, String title, String content, Instant createdAt) {
        TicketPriority priority = TicketPriority.NORMAL;
        String no = TicketNumbers.format(createdAt, slaProperties.zone(), ticketRepository.nextTicketSequence());
        Ticket ticket = ticketRepository.save(new Ticket(no, requester, title, content, priority,
                calendar.plusBusinessHours(createdAt, priority.slaBusinessHours()), createdAt));
        historyRepository.save(new TicketHistory(ticket, requester, TicketHistory.Action.CREATED,
                requester.getName() + " 요청 접수", createdAt));
        // 실제 등록과 같이, 커밋 후 AI 분류가 돌도록 한다.
        events.publishEvent(new TicketCreatedEvent(ticket.getId()));
    }
}
