package com.servicedesk.ticket;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Page;

import com.servicedesk.member.Member;
import com.servicedesk.member.MemberRole;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 요청 API의 입력·출력 형식. 엔티티를 그대로 내보내지 않는다. */
public final class TicketDtos {

    private TicketDtos() {
    }

    // ---------- 입력 ----------

    public record CreateTicketRequest(
            @NotBlank(message = "제목을 입력해 주세요.") @Size(max = 200, message = "제목은 200자까지 입력할 수 있습니다.") String title,
            @NotBlank(message = "내용을 입력해 주세요.") @Size(max = 10_000, message = "내용은 10,000자까지 입력할 수 있습니다.") String content) {
    }

    public record AssignRequest(@NotNull Long assigneeId) {
    }

    public record ChangeStatusRequest(@NotNull TicketStatus status) {
    }

    /** 담당자가 분류를 직접 고친다. 네 항목 모두 필요하다. */
    public record UpdateClassificationRequest(
            @NotNull(message = "유형을 골라 주세요.") TicketType type,
            @NotNull(message = "업무 영역을 골라 주세요.") TicketModule module,
            @NotNull(message = "고객 감정을 골라 주세요.") Sentiment sentiment,
            @NotNull(message = "긴급도를 골라 주세요.") TicketPriority priority) {
    }

    /**
     * 댓글. 담당자는 internal(내부 메모) 또는 waitForCustomer(답변 후 고객 확인 요청)를 쓸 수 있다.
     */
    public record AddCommentRequest(
            @NotBlank(message = "내용을 입력해 주세요.") @Size(max = 5_000, message = "댓글은 5,000자까지 입력할 수 있습니다.") String body,
            Boolean internal,
            Boolean waitForCustomer) {

        /** 화면이 플래그를 생략하면 false로 본다. Jackson 3은 primitive 필드가 비어 있으면 실패하므로 래퍼 타입으로 받는다. */
        public AddCommentRequest {
            internal = Boolean.TRUE.equals(internal);
            waitForCustomer = Boolean.TRUE.equals(waitForCustomer);
        }
    }

    /** 목록 검색 조건. 고객사 직원에게는 서버가 자기 회사 조건을 강제로 붙인다. */
    public record TicketSearchCondition(TicketStatus status, Boolean unassigned, Boolean mine, Boolean dueSoon, String q) {
    }

    // ---------- 출력 ----------

    public record PersonResponse(Long id, String name, MemberRole role) {
        static PersonResponse of(Member m) {
            return m == null ? null : new PersonResponse(m.getId(), m.getName(), m.getRole());
        }
    }

    public record TicketSummaryResponse(
            Long id, String ticketNo, String customerName, String title,
            TicketStatus status, TicketPriority priority, TicketType type, TicketModule module, Sentiment sentiment,
            PersonResponse assignee, Instant dueAt, long remainingBusinessMinutes, boolean overdue, Instant createdAt) {
    }

    public record CommentResponse(Long id, PersonResponse author, String body, boolean internal, Instant createdAt) {
        static CommentResponse of(TicketComment c) {
            return new CommentResponse(c.getId(), PersonResponse.of(c.getAuthor()), c.getBody(), c.isInternal(),
                    c.getCreatedAt());
        }
    }

    public record HistoryResponse(PersonResponse actor, TicketHistory.Action action, String detail, Instant createdAt) {
        static HistoryResponse of(TicketHistory h) {
            return new HistoryResponse(PersonResponse.of(h.getActor()), h.getAction(), h.getDetail(), h.getCreatedAt());
        }
    }

    /** 상세. history는 담당자에게만 채운다(고객에게는 null). */
    public record TicketDetailResponse(
            TicketSummaryResponse summary, String content, PersonResponse requester,
            ClassificationStatus classificationStatus, Set<TicketStatus> nextStatuses, Instant resolvedAt, long version,
            List<CommentResponse> comments, List<HistoryResponse> history) {
    }

    public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
        public static <T> PageResponse<T> of(Page<T> page) {
            return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
                    page.getTotalPages());
        }
    }
}
