package com.servicedesk.ticket;

/** 요청이 어느 업무 영역의 일인지. 담당 팀을 나누는 기준이 된다. AI가 분류한다. */
public enum TicketModule {
    ORDER_PAYMENT("주문·결제"),
    SETTLEMENT("정산·회계"),
    INVENTORY("재고·물류"),
    ACCOUNT("계정·권한"),
    NOTIFICATION("알림·메일"),
    REPORT("보고서·엑셀"),
    OTHER("기타");

    private final String label;

    TicketModule(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
