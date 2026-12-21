package com.servicedesk.ticket;

import java.util.Objects;

/**
 * 요청 분류 결과. AI가 만들든 담당자가 직접 고르든 같은 형식을 쓴다.
 * reason은 AI가 왜 그렇게 봤는지 한 줄 설명(처리 이력에 남긴다). 담당자가 고친 경우 비어 있을 수 있다.
 */
public record TicketClassification(TicketType type, TicketModule module, Sentiment sentiment,
        TicketPriority priority, String reason) {

    public TicketClassification {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(sentiment, "sentiment");
        Objects.requireNonNull(priority, "priority");
        reason = reason == null ? "" : reason.strip();
    }

    /** 처리 이력에 남길 요약. 예: "오류 · 주문·결제 · 불만 · 긴급" */
    public String summary() {
        return type.label() + " · " + module.label() + " · " + sentiment.label() + " · " + priority.label();
    }
}
