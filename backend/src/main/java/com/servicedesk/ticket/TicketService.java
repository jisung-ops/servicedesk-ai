package com.servicedesk.ticket;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.servicedesk.auth.MemberPrincipal;
import com.servicedesk.common.BusinessException;
import com.servicedesk.member.Member;
import com.servicedesk.member.MemberRepository;
import com.servicedesk.ticket.TicketDtos.AddCommentRequest;
import com.servicedesk.ticket.TicketDtos.CommentResponse;
import com.servicedesk.ticket.TicketDtos.CreateTicketRequest;
import com.servicedesk.ticket.TicketDtos.HistoryResponse;
import com.servicedesk.ticket.TicketDtos.PersonResponse;
import com.servicedesk.ticket.TicketDtos.TicketDetailResponse;
import com.servicedesk.ticket.TicketDtos.TicketSearchCondition;
import com.servicedesk.ticket.TicketDtos.TicketSummaryResponse;
import com.servicedesk.ticket.TicketDtos.UpdateClassificationRequest;
import com.servicedesk.ticket.TicketHistory.Action;
import com.servicedesk.ticket.sla.BusinessCalendar;
import com.servicedesk.ticket.sla.SlaProperties;

/**
 * 요청 처리 업무.
 * 고객사 직원은 자기 회사 요청만 볼 수 있다. 다른 회사 요청 번호를 넣어도 "없음"으로 응답해 존재 여부도 알리지 않는다.
 */
@Service
@Transactional
public class TicketService {

    /** "기한 임박" = 영업시간 기준이 아니라 실제 시각으로 24시간 안에 기한이 오는 요청. */
    private static final long DUE_SOON_HOURS = 24;

    /** 정렬 허용 항목. 임의 필드(예: 요청자 정보) 정렬로 데이터가 추측되는 것을 막는다. */
    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt", "dueAt", "priority", "status");

    private final TicketRepository ticketRepository;
    private final TicketCommentRepository commentRepository;
    private final TicketHistoryRepository historyRepository;
    private final MemberRepository memberRepository;
    private final BusinessCalendar calendar;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final ZoneId zone;

    public TicketService(TicketRepository ticketRepository, TicketCommentRepository commentRepository,
            TicketHistoryRepository historyRepository, MemberRepository memberRepository, BusinessCalendar calendar,
            SlaProperties slaProperties, ApplicationEventPublisher events, Clock clock) {
        this.ticketRepository = ticketRepository;
        this.commentRepository = commentRepository;
        this.historyRepository = historyRepository;
        this.memberRepository = memberRepository;
        this.calendar = calendar;
        this.events = events;
        this.clock = clock;
        this.zone = slaProperties.zone();
    }

    // ---------- 고객사 직원 ----------

    public TicketDetailResponse create(MemberPrincipal principal, CreateTicketRequest request) {
        if (principal.isStaff()) {
            throw BusinessException.forbidden("요청 등록은 고객사 직원만 할 수 있습니다.");
        }
        Member requester = loadMember(principal.id());
        Instant now = clock.instant();
        TicketPriority priority = TicketPriority.NORMAL; // AI 분류 전 기본값. 분류되면 긴급도와 기한을 다시 계산한다.
        Instant dueAt = calendar.plusBusinessHours(now, priority.slaBusinessHours());
        String ticketNo = TicketNumbers.format(now, zone, ticketRepository.nextTicketSequence());

        Ticket ticket = ticketRepository.save(new Ticket(ticketNo, requester, request.title().strip(),
                request.content().strip(), priority, dueAt, now));
        record(ticket, requester, Action.CREATED, requester.getName() + " 요청 접수", now);
        // 커밋된 뒤 AI 분류가 시작된다(TicketClassificationService). 등록 응답은 분류를 기다리지 않는다.
        events.publishEvent(new TicketCreatedEvent(ticket.getId()));
        return detail(ticket, principal);
    }

    /** 고객이 담당자 답변을 확인하고 요청을 닫는다. */
    public TicketDetailResponse confirmResolved(MemberPrincipal principal, Long ticketId) {
        Ticket ticket = loadVisible(principal, ticketId);
        if (principal.isStaff()) {
            throw BusinessException.forbidden("고객 확인은 요청한 고객사 직원만 할 수 있습니다.");
        }
        if (ticket.getStatus() != TicketStatus.WAITING_CUSTOMER) {
            throw BusinessException.conflict("NOT_WAITING_CUSTOMER", "확인을 기다리는 요청이 아닙니다.");
        }
        Instant now = clock.instant();
        changeStatusInternal(ticket, loadMember(principal.id()), TicketStatus.RESOLVED, now);
        return detail(ticket, principal);
    }

    // ---------- 조회 (공통) ----------

    @Transactional(readOnly = true)
    public Page<TicketSummaryResponse> search(MemberPrincipal principal, TicketSearchCondition condition,
            Pageable pageable) {
        Instant now = clock.instant();
        Specification<Ticket> spec = Specification.allOf(
                TicketSpecifications.hasStatus(condition.status()),
                TicketSpecifications.keyword(condition.q()),
                TicketSpecifications.dueBefore(condition.dueSoon(), now.plusSeconds(DUE_SOON_HOURS * 3600)));
        if (principal.isStaff()) {
            spec = spec.and(TicketSpecifications.unassigned(condition.unassigned()))
                    .and(TicketSpecifications.assignedTo(condition.mine(), principal.id()));
        } else {
            spec = spec.and(TicketSpecifications.ofCustomer(principal.customerId()));
        }
        boolean staff = principal.isStaff();
        return ticketRepository.findAll(spec, safePageable(pageable)).map(t -> summary(t, now, staff));
    }

    @Transactional(readOnly = true)
    public TicketDetailResponse get(MemberPrincipal principal, Long ticketId) {
        return detail(loadVisible(principal, ticketId), principal);
    }

    // ---------- 담당자 ----------

    /** 아직 아무도 맡지 않은 요청을 내가 맡는다. 동시에 누르면 한 명만 성공한다. */
    public TicketDetailResponse claim(MemberPrincipal principal, Long ticketId) {
        requireStaff(principal);
        Member agent = loadMember(principal.id());
        Instant now = clock.instant();
        int updated = ticketRepository.claimIfUnassigned(ticketId, agent, now);
        Ticket ticket = loadTicket(ticketId);
        if (updated == 0) {
            throw BusinessException.conflict("ALREADY_ASSIGNED", "이미 다른 담당자가 맡은 요청입니다.");
        }
        record(ticket, agent, Action.ASSIGNED, agent.getName() + "이(가) 직접 맡음", now);
        return detail(ticket, principal);
    }

    /** 관리자가 담당자를 지정하거나 바꾼다. */
    public TicketDetailResponse assign(MemberPrincipal principal, Long ticketId, Long assigneeId, long expectedVersion) {
        requireStaff(principal);
        Ticket ticket = loadTicket(ticketId);
        checkVersion(ticket, expectedVersion);
        Member actor = loadMember(principal.id());
        Member assignee = memberRepository.findById(assigneeId)
                .orElseThrow(() -> BusinessException.notFound("담당자"));
        Instant now = clock.instant();
        ticket.assignTo(assignee, now);
        record(ticket, actor, Action.ASSIGNED, assignee.getName() + " 배정", now);
        return detail(ticket, principal);
    }

    public TicketDetailResponse changeStatus(MemberPrincipal principal, Long ticketId, TicketStatus next,
            long expectedVersion) {
        requireStaff(principal);
        Ticket ticket = loadTicket(ticketId);
        checkVersion(ticket, expectedVersion);
        changeStatusInternal(ticket, loadMember(principal.id()), next, clock.instant());
        return detail(ticket, principal);
    }

    /**
     * 담당자가 분류를 직접 고친다(AI가 틀렸을 때). 이후 AI가 자동으로 덮어쓰지 않는다.
     * 긴급도가 바뀌면 접수 시각 기준으로 처리 기한을 다시 계산한다.
     */
    public TicketDetailResponse updateClassification(MemberPrincipal principal, Long ticketId,
            UpdateClassificationRequest request, long expectedVersion) {
        requireStaff(principal);
        Ticket ticket = loadTicket(ticketId);
        checkVersion(ticket, expectedVersion);
        Member actor = loadMember(principal.id());
        Instant now = clock.instant();
        TicketClassification result = new TicketClassification(request.type(), request.module(), request.sentiment(),
                request.priority(), null);
        TicketPriority before = ticket.getPriority();
        ticket.classifyManually(result,
                calendar.plusBusinessHours(ticket.getCreatedAt(), result.priority().slaBusinessHours()), now);
        String detail = "분류 직접 수정: " + result.summary()
                + (before != result.priority() ? " (긴급도 " + before.label() + " → " + result.priority().label() + ")" : "");
        record(ticket, actor, Action.CLASSIFIED, detail, now);
        return detail(ticket, principal);
    }

    // ---------- 댓글 (공통) ----------

    public TicketDetailResponse addComment(MemberPrincipal principal, Long ticketId, AddCommentRequest request) {
        Ticket ticket = loadVisible(principal, ticketId);
        if (!ticket.getStatus().isOpen()) {
            throw BusinessException.conflict("TICKET_CLOSED", "완료된 요청에는 댓글을 남길 수 없습니다.");
        }
        if (!principal.isStaff() && (request.internal() || request.waitForCustomer())) {
            throw BusinessException.forbidden("고객사 직원은 내부 메모나 확인 요청을 남길 수 없습니다.");
        }
        Member author = loadMember(principal.id());
        Instant now = clock.instant();
        commentRepository.save(new TicketComment(ticket, author, request.body().strip(), request.internal(), now));
        record(ticket, author, Action.COMMENTED, request.internal() ? "내부 메모 작성" : "답변 작성", now);

        if (principal.isStaff() && request.waitForCustomer()) {
            // 답변을 보내고 고객 확인을 기다린다.
            changeStatusInternal(ticket, author, TicketStatus.WAITING_CUSTOMER, now);
        } else if (!principal.isStaff() && ticket.getStatus() == TicketStatus.WAITING_CUSTOMER) {
            // 확인을 기다리던 중 고객이 추가로 요청하면 다시 처리 중으로 돌린다.
            changeStatusInternal(ticket, author, TicketStatus.IN_PROGRESS, now);
        }
        return detail(ticket, principal);
    }

    // ---------- 내부 도우미 ----------

    private static Pageable safePageable(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream().filter(o -> SORTABLE.contains(o.getProperty())).toList());
        if (sort.isUnsorted()) {
            sort = Sort.by(Sort.Direction.DESC, "createdAt");
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    private void changeStatusInternal(Ticket ticket, Member actor, TicketStatus next, Instant now) {
        TicketStatus before = ticket.getStatus();
        ticket.changeStatus(next, now);
        record(ticket, actor, Action.STATUS_CHANGED, before.label() + " → " + next.label(), now);
    }

    private Ticket loadVisible(MemberPrincipal principal, Long ticketId) {
        Ticket ticket = loadTicket(ticketId);
        if (!principal.isStaff() && !ticket.belongsTo(principal.customerId())) {
            throw BusinessException.notFound("요청");
        }
        return ticket;
    }

    private Ticket loadTicket(Long ticketId) {
        return ticketRepository.findWithPeopleById(ticketId).orElseThrow(() -> BusinessException.notFound("요청"));
    }

    private Member loadMember(Long memberId) {
        return memberRepository.findById(memberId).orElseThrow(() -> BusinessException.notFound("사용자"));
    }

    private static void requireStaff(MemberPrincipal principal) {
        if (!principal.isStaff()) {
            throw BusinessException.forbidden("담당자만 할 수 있는 작업입니다.");
        }
    }

    /** 화면이 본 버전과 지금 버전이 다르면, 그사이 다른 사람이 고친 것이다. */
    private static void checkVersion(Ticket ticket, long expectedVersion) {
        if (ticket.getVersion() != expectedVersion) {
            throw BusinessException.conflict("CONCURRENT_UPDATE", "다른 담당자가 먼저 수정했습니다. 새로고침 후 다시 시도해 주세요.");
        }
    }

    private void record(Ticket ticket, Member actor, Action action, String detail, Instant now) {
        historyRepository.save(new TicketHistory(ticket, actor, action, detail, now));
    }

    /** 고객 감정(sentiment)은 담당자용 정보라 고객사 직원에게는 비워서 보낸다. */
    private TicketSummaryResponse summary(Ticket t, Instant now, boolean staff) {
        long remaining = t.getStatus().isOpen() ? calendar.businessMinutesBetween(now, t.getDueAt()) : 0;
        return new TicketSummaryResponse(t.getId(), t.getTicketNo(), t.getCustomer().getName(), t.getTitle(),
                t.getStatus(), t.getPriority(), t.getType(), t.getModule(), staff ? t.getSentiment() : null,
                PersonResponse.of(t.getAssignee()), t.getDueAt(), remaining, t.isOverdue(now), t.getCreatedAt());
    }

    private TicketDetailResponse detail(Ticket t, MemberPrincipal viewer) {
        // 변경 내용을 먼저 DB에 반영해야 증가한 version 값을 응답에 담을 수 있다.
        ticketRepository.flush();
        Instant now = clock.instant();
        boolean staff = viewer.isStaff();
        List<CommentResponse> comments = (staff
                ? commentRepository.findByTicketIdOrderByCreatedAtAsc(t.getId())
                : commentRepository.findByTicketIdAndInternalFalseOrderByCreatedAtAsc(t.getId()))
                .stream().map(CommentResponse::of).toList();
        List<HistoryResponse> history = staff
                ? historyRepository.findByTicketIdOrderByCreatedAtAsc(t.getId()).stream().map(HistoryResponse::of).toList()
                : null;
        return new TicketDetailResponse(summary(t, now, staff), t.getContent(), PersonResponse.of(t.getRequester()),
                t.getClassificationStatus(), staff ? t.getStatus().nextStatuses() : Set.of(),
                t.getResolvedAt(), t.getVersion(), comments, history);
    }
}
