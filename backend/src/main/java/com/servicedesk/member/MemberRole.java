package com.servicedesk.member;

public enum MemberRole {
    /** 고객사 직원: 요청 등록, 자기 회사 요청 조회 */
    CUSTOMER,
    /** 운영 담당자: 모든 요청 처리 */
    AGENT,
    /** 관리자: 담당자 권한 + 다른 담당자에게 배정 */
    ADMIN;

    public boolean isStaff() {
        return this == AGENT || this == ADMIN;
    }
}
