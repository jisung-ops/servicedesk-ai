package com.servicedesk.ticket;

/** AI 분류 진행 상태. AI가 실패해도 요청 접수는 정상 처리되고 PENDING/FAILED로 남아 나중에 다시 분류한다. */
public enum ClassificationStatus {
    PENDING,
    DONE,
    FAILED,
    /** 담당자가 분류를 직접 고침 — AI가 다시 덮어쓰지 않는다. */
    MANUAL
}
