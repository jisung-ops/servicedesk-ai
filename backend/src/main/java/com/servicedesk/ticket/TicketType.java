package com.servicedesk.ticket;

/** 요청 유형. 고객은 고르지 않고 AI가 분류한다(분류 전에는 비어 있음). */
public enum TicketType {
    BUG("오류"),
    FEATURE_REQUEST("기능 요청"),
    QUESTION("문의"),
    COMPLAINT("불만");

    private final String label;

    TicketType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
