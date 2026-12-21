package com.servicedesk.ticket.sla;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

/**
 * 영업시간 기준 시각 계산. 주말과 공휴일, 영업시간 밖은 건너뛴다.
 * 예) 금요일 17:00 접수 + 영업 2시간 → 월요일 10:00
 */
public final class BusinessCalendar {

    private final ZoneId zone;
    private final LocalTime start;
    private final LocalTime end;
    private final Set<LocalDate> holidays;

    public BusinessCalendar(ZoneId zone, LocalTime start, LocalTime end, Set<LocalDate> holidays) {
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("영업 시작 시각은 종료 시각보다 빨라야 합니다.");
        }
        this.zone = zone;
        this.start = start;
        this.end = end;
        this.holidays = Set.copyOf(holidays);
    }

    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY && !holidays.contains(date);
    }

    /** from 시각에서 영업시간 hours만큼 지난 시각. */
    public Instant plusBusinessHours(Instant from, int hours) {
        if (hours < 0) {
            throw new IllegalArgumentException("시간은 0 이상이어야 합니다.");
        }
        ZonedDateTime cursor = nextBusinessMoment(from.atZone(zone));
        long remainingMinutes = hours * 60L;
        while (true) {
            ZonedDateTime dayEnd = cursor.with(end);
            long available = Duration.between(cursor, dayEnd).toMinutes();
            if (remainingMinutes <= available) {
                return cursor.plusMinutes(remainingMinutes).toInstant();
            }
            remainingMinutes -= available;
            cursor = startOfNextBusinessDay(cursor.toLocalDate());
        }
    }

    /** 지금부터 기한까지 남은 영업시간(분). 기한이 지났으면 음수가 아닌 0. */
    public long businessMinutesBetween(Instant from, Instant to) {
        if (!to.isAfter(from)) {
            return 0;
        }
        ZonedDateTime cursor = nextBusinessMoment(from.atZone(zone));
        ZonedDateTime target = to.atZone(zone);
        long minutes = 0;
        while (cursor.isBefore(target)) {
            ZonedDateTime dayEnd = cursor.with(end);
            ZonedDateTime stop = target.isBefore(dayEnd) ? target : dayEnd;
            if (stop.isAfter(cursor)) {
                minutes += Duration.between(cursor, stop).toMinutes();
            }
            cursor = startOfNextBusinessDay(cursor.toLocalDate());
        }
        return minutes;
    }

    private ZonedDateTime nextBusinessMoment(ZonedDateTime t) {
        LocalDate date = t.toLocalDate();
        LocalTime time = t.toLocalTime();
        if (isBusinessDay(date)) {
            if (time.isBefore(start)) {
                return date.atTime(start).atZone(zone);
            }
            if (time.isBefore(end)) {
                return t.withNano(0).withSecond(0);
            }
        }
        return startOfNextBusinessDay(date);
    }

    private ZonedDateTime startOfNextBusinessDay(LocalDate date) {
        LocalDate next = date.plusDays(1);
        while (!isBusinessDay(next)) {
            next = next.plusDays(1);
        }
        return next.atTime(start).atZone(zone);
    }
}
