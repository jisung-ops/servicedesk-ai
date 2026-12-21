package com.servicedesk.ticket;

import java.time.Instant;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

/** 목록 검색 조건을 조합하는 조각들. 값이 없으면 조건을 붙이지 않는다. */
final class TicketSpecifications {

    private TicketSpecifications() {
    }

    static Specification<Ticket> ofCustomer(Long customerId) {
        return (root, query, cb) -> cb.equal(root.get("customer").get("id"), customerId);
    }

    static Specification<Ticket> hasStatus(TicketStatus status) {
        return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
    }

    static Specification<Ticket> unassigned(Boolean flag) {
        return (root, query, cb) -> Boolean.TRUE.equals(flag) ? cb.isNull(root.get("assignee")) : null;
    }

    static Specification<Ticket> assignedTo(Boolean mine, Long memberId) {
        return (root, query, cb) -> Boolean.TRUE.equals(mine) ? cb.equal(root.get("assignee").get("id"), memberId) : null;
    }

    /** 아직 열려 있고 기한이 deadline 이전인 요청. */
    static Specification<Ticket> dueBefore(Boolean flag, Instant deadline) {
        return (root, query, cb) -> Boolean.TRUE.equals(flag)
                ? cb.and(cb.notEqual(root.get("status"), TicketStatus.RESOLVED), cb.lessThan(root.get("dueAt"), deadline))
                : null;
    }

    /** 제목 또는 요청 번호에 검색어가 들어간 요청. LIKE 특수문자는 글자 그대로 찾는다. */
    static Specification<Ticket> keyword(String q) {
        return (root, query, cb) -> {
            if (q == null || q.isBlank()) {
                return null;
            }
            String escaped = q.trim().toLowerCase(Locale.ROOT)
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            String pattern = "%" + escaped + "%";
            return cb.or(
                    cb.like(cb.lower(root.get("title")), pattern, '\\'),
                    cb.like(cb.lower(root.get("ticketNo")), pattern, '\\'));
        };
    }
}
