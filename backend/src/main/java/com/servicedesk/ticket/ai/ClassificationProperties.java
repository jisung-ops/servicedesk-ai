package com.servicedesk.ticket.ai;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yml의 servicedesk.ai.classification 설정.
 *
 * @param auto          요청 등록 직후 자동으로 분류할지
 * @param retryInterval 실패했거나 멈춘 분류를 다시 시도하는 주기
 * @param maxAttempts   한 요청에 대한 최대 자동 시도 횟수
 */
@ConfigurationProperties("servicedesk.ai.classification")
public record ClassificationProperties(boolean auto, Duration retryInterval, int maxAttempts) {

    public ClassificationProperties {
        retryInterval = retryInterval == null ? Duration.ofMinutes(5) : retryInterval;
        maxAttempts = maxAttempts <= 0 ? 3 : maxAttempts;
    }
}
