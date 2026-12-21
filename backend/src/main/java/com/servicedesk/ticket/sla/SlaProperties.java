package com.servicedesk.ticket.sla;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** application.yml의 servicedesk.sla 설정. */
@ConfigurationProperties("servicedesk.sla")
public record SlaProperties(ZoneId zone, LocalTime businessStart, LocalTime businessEnd, List<LocalDate> holidays) {

    public SlaProperties {
        holidays = holidays == null ? List.of() : List.copyOf(holidays);
    }
}
