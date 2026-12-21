package com.servicedesk.ticket;

/** 요청 글에서 읽히는 고객 감정. */
public enum Sentiment {
    POSITIVE("긍정"),
    NEUTRAL("보통"),
    NEGATIVE("불만");

    private final String label;

    Sentiment(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
