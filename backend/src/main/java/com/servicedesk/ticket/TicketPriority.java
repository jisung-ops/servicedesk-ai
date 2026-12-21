package com.servicedesk.ticket;

/** 긴급도별 처리 기한(영업시간 기준). 하루 영업시간은 9시간(09~18시). */
public enum TicketPriority {
    URGENT("긴급", 9),
    HIGH("높음", 18),
    NORMAL("보통", 27),
    LOW("낮음", 45);

    private final String label;
    private final int slaBusinessHours;

    TicketPriority(String label, int slaBusinessHours) {
        this.label = label;
        this.slaBusinessHours = slaBusinessHours;
    }

    public String label() {
        return label;
    }

    public int slaBusinessHours() {
        return slaBusinessHours;
    }
}
