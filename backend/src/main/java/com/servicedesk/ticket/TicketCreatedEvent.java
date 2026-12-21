package com.servicedesk.ticket;

/** 요청이 등록됐다. 등록 트랜잭션이 커밋된 뒤 AI 분류가 이 이벤트를 받아 시작한다. */
public record TicketCreatedEvent(Long ticketId) {
}
