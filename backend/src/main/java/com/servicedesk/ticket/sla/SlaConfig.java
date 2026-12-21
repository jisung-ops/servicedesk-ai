package com.servicedesk.ticket.sla;

import java.util.HashSet;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SlaProperties.class)
public class SlaConfig {

    @Bean
    BusinessCalendar businessCalendar(SlaProperties properties) {
        return new BusinessCalendar(properties.zone(), properties.businessStart(), properties.businessEnd(),
                new HashSet<>(properties.holidays()));
    }
}
