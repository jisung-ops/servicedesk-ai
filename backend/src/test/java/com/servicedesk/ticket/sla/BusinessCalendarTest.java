package com.servicedesk.ticket.sla;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BusinessCalendarTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // 2026-12-25(금)은 성탄절 공휴일
    private final BusinessCalendar calendar = new BusinessCalendar(SEOUL, LocalTime.of(9, 0), LocalTime.of(18, 0),
            Set.of(LocalDate.of(2026, 12, 25)));

    private static Instant kst(int month, int day, int hour, int minute) {
        return LocalDateTime.of(2026, month, day, hour, minute).atZone(SEOUL).toInstant();
    }

    @Test
    @DisplayName("영업시간 안에서는 그대로 더한다")
    void withinSameDay() {
        // 12/21(월) 10:00 + 3시간 = 13:00
        assertThat(calendar.plusBusinessHours(kst(12, 21, 10, 0), 3)).isEqualTo(kst(12, 21, 13, 0));
    }

    @Test
    @DisplayName("퇴근 시각을 넘으면 다음 영업일 아침으로 이어진다")
    void overflowsToNextDay() {
        // 12/21(월) 17:00 + 2시간 = 1시간(당일) + 1시간(12/22 09~10시)
        assertThat(calendar.plusBusinessHours(kst(12, 21, 17, 0), 2)).isEqualTo(kst(12, 22, 10, 0));
    }

    @Test
    @DisplayName("주말을 건너뛴다")
    void skipsWeekend() {
        // 12/18(금) 17:00 + 2시간 → 12/21(월) 10:00
        assertThat(calendar.plusBusinessHours(kst(12, 18, 17, 0), 2)).isEqualTo(kst(12, 21, 10, 0));
    }

    @Test
    @DisplayName("공휴일과 이어지는 주말을 모두 건너뛴다")
    void skipsHolidayAndWeekend() {
        // 12/24(목) 17:00 + 2시간 → 12/25(금, 성탄절)·주말 건너뛰고 12/28(월) 10:00
        assertThat(calendar.plusBusinessHours(kst(12, 24, 17, 0), 2)).isEqualTo(kst(12, 28, 10, 0));
    }

    @Test
    @DisplayName("영업시간 전·후·주말에 접수되면 다음 영업 시작부터 센다")
    void startsFromNextBusinessMoment() {
        assertThat(calendar.plusBusinessHours(kst(12, 21, 7, 30), 1)).isEqualTo(kst(12, 21, 10, 0));
        assertThat(calendar.plusBusinessHours(kst(12, 21, 20, 0), 1)).isEqualTo(kst(12, 22, 10, 0));
        assertThat(calendar.plusBusinessHours(kst(12, 19, 11, 0), 1)).isEqualTo(kst(12, 21, 10, 0)); // 토요일
    }

    @Test
    @DisplayName("하루치(9시간)를 정확히 채우면 그날 퇴근 시각이 기한이다")
    void exactlyOneBusinessDay() {
        assertThat(calendar.plusBusinessHours(kst(12, 21, 9, 0), 9)).isEqualTo(kst(12, 21, 18, 0));
    }

    @Test
    @DisplayName("남은 영업시간: 밤·주말은 세지 않는다")
    void businessMinutesBetween() {
        // 12/18(금) 16:00 ~ 12/21(월) 11:00 = 금 2시간 + 월 2시간 = 240분
        assertThat(calendar.businessMinutesBetween(kst(12, 18, 16, 0), kst(12, 21, 11, 0))).isEqualTo(240);
        // 기한이 지났으면 0
        assertThat(calendar.businessMinutesBetween(kst(12, 21, 11, 0), kst(12, 21, 10, 0))).isZero();
    }

    @Test
    @DisplayName("잘못된 입력은 거부한다")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> calendar.plusBusinessHours(kst(12, 21, 10, 0), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BusinessCalendar(SEOUL, LocalTime.of(18, 0), LocalTime.of(9, 0), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
