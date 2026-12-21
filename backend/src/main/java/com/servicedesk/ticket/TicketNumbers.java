package com.servicedesk.ticket;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** 요청 번호 형식: SR-연월(yyMM)-일련번호(4자리 이상). 예) SR-2612-0087 */
public final class TicketNumbers {

    private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("yyMM");

    private TicketNumbers() {
    }

    public static String format(Instant createdAt, ZoneId zone, long sequence) {
        if (sequence <= 0) {
            throw new IllegalArgumentException("일련번호는 1 이상이어야 합니다.");
        }
        return "SR-%s-%04d".formatted(YEAR_MONTH.format(createdAt.atZone(zone)), sequence);
    }
}
