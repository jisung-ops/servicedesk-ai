package com.servicedesk.ticket.ai;

import com.servicedesk.ticket.TicketClassification;

/**
 * 요청 제목·내용을 읽고 유형·업무 모듈·감정·긴급도를 정한다.
 * 구현체: Gemini(gemini 프로필) / 키워드 규칙(API 키가 없을 때).
 */
public interface TicketClassifier {

    /** 분류에 실패하면 예외를 던진다. 호출한 쪽이 FAILED로 기록하고 나중에 다시 시도한다. */
    TicketClassification classify(String title, String content);

    /** 처리 이력에 남길 분류기 이름. 예: "Gemini" */
    String name();
}
