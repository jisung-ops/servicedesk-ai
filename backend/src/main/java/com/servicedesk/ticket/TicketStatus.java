package com.servicedesk.ticket;

import java.util.EnumSet;
import java.util.Set;

/**
 * 요청 처리 단계와 허용된 이동.
 *
 * <pre>
 * RECEIVED ─배정→ ASSIGNED ─착수→ IN_PROGRESS ─답변 후 확인 요청→ WAITING_CUSTOMER ─고객 확인→ RESOLVED
 *                                     ↑                 │ 고객 추가 요청
 *                                     └─────────────────┘
 * IN_PROGRESS에서 담당자가 바로 RESOLVED로 닫을 수도 있다.
 * </pre>
 */
public enum TicketStatus {
    RECEIVED("접수"),
    ASSIGNED("배정"),
    IN_PROGRESS("처리 중"),
    WAITING_CUSTOMER("고객 확인"),
    RESOLVED("완료");

    private final String label;

    TicketStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public Set<TicketStatus> nextStatuses() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(ASSIGNED);
            case ASSIGNED -> EnumSet.of(IN_PROGRESS);
            case IN_PROGRESS -> EnumSet.of(WAITING_CUSTOMER, RESOLVED);
            case WAITING_CUSTOMER -> EnumSet.of(IN_PROGRESS, RESOLVED);
            case RESOLVED -> EnumSet.noneOf(TicketStatus.class);
        };
    }

    public boolean canMoveTo(TicketStatus next) {
        return nextStatuses().contains(next);
    }

    public boolean isOpen() {
        return this != RESOLVED;
    }
}
