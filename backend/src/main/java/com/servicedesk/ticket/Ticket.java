package com.servicedesk.ticket;

import java.time.Instant;

import com.servicedesk.common.BusinessException;
import com.servicedesk.customer.Customer;
import com.servicedesk.member.Member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;

/**
 * 고객 요청(SR). 상태 변경은 반드시 이 클래스의 메서드로만 한다(허용되지 않은 이동은 예외).
 * version: 두 담당자가 같은 요청을 동시에 고치면 나중 사람이 409를 받는다(낙관적 락).
 */
@Entity
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String ticketNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requester_id")
    private Member requester;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private Member assignee;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TicketStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TicketPriority priority;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private TicketType type;

    @Column(length = 50)
    private String module;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Sentiment sentiment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ClassificationStatus classificationStatus;

    @Column(nullable = false)
    private Instant dueAt;

    private Instant resolvedAt;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Ticket() {
    }

    public Ticket(String ticketNo, Member requester, String title, String content, TicketPriority priority,
            Instant dueAt, Instant now) {
        if (requester.getCustomer() == null) {
            throw new IllegalArgumentException("요청은 고객사 직원만 등록할 수 있습니다.");
        }
        this.ticketNo = ticketNo;
        this.customer = requester.getCustomer();
        this.requester = requester;
        this.title = title;
        this.content = content;
        this.status = TicketStatus.RECEIVED;
        this.priority = priority;
        this.classificationStatus = ClassificationStatus.PENDING;
        this.dueAt = dueAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** 담당자 지정. 접수 상태였다면 '배정'으로 넘어간다. 완료된 요청은 바꿀 수 없다. */
    public void assignTo(Member agent, Instant now) {
        if (!agent.isStaff()) {
            throw BusinessException.badRequest("INVALID_ASSIGNEE", "담당자·관리자에게만 배정할 수 있습니다.");
        }
        if (!status.isOpen()) {
            throw BusinessException.conflict("TICKET_CLOSED", "완료된 요청은 담당자를 바꿀 수 없습니다.");
        }
        this.assignee = agent;
        if (status == TicketStatus.RECEIVED) {
            this.status = TicketStatus.ASSIGNED;
        }
        this.updatedAt = now;
    }

    public void changeStatus(TicketStatus next, Instant now) {
        if (!status.canMoveTo(next)) {
            throw BusinessException.conflict("INVALID_STATUS_TRANSITION",
                    "'" + status.label() + "'에서 '" + next.label() + "'(으)로 바꿀 수 없습니다.");
        }
        if (next != TicketStatus.ASSIGNED && assignee == null) {
            throw BusinessException.conflict("NO_ASSIGNEE", "담당자를 먼저 배정해 주세요.");
        }
        this.status = next;
        this.resolvedAt = next == TicketStatus.RESOLVED ? now : null;
        this.updatedAt = now;
    }

    public boolean isOverdue(Instant now) {
        Instant end = resolvedAt != null ? resolvedAt : now;
        return end.isAfter(dueAt);
    }

    public boolean belongsTo(Long customerId) {
        return customer.getId().equals(customerId);
    }

    public Long getId() {
        return id;
    }

    public String getTicketNo() {
        return ticketNo;
    }

    public Customer getCustomer() {
        return customer;
    }

    public Member getRequester() {
        return requester;
    }

    public Member getAssignee() {
        return assignee;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public TicketPriority getPriority() {
        return priority;
    }

    public TicketType getType() {
        return type;
    }

    public String getModule() {
        return module;
    }

    public Sentiment getSentiment() {
        return sentiment;
    }

    public ClassificationStatus getClassificationStatus() {
        return classificationStatus;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
