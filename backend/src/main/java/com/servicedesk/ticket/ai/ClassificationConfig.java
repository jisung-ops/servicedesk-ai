package com.servicedesk.ticket.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties(ClassificationProperties.class)
public class ClassificationConfig {

    private static final Logger log = LoggerFactory.getLogger(ClassificationConfig.class);

    /** Gemini가 연결돼 있으면(gemini 프로필) Gemini, 아니면 키워드 규칙으로 분류한다. */
    @Bean
    TicketClassifier ticketClassifier(ObjectProvider<ChatModel> chatModel,
            ObjectProvider<ChatClient.Builder> chatClientBuilder) {
        // ChatClient.Builder 빈은 모델이 없어도 등록돼 있어서(만들 때 실패), 모델이 있는지 먼저 본다.
        TicketClassifier classifier = chatModel.getIfAvailable() != null
                ? new GeminiTicketClassifier(chatClientBuilder.getObject())
                : new KeywordTicketClassifier();
        log.info("요청 분류기: {}", classifier.name());
        return classifier;
    }

    /**
     * 분류 전용 스레드. 무료 API 사용량 한도를 넘지 않도록 동시에 2건까지만 보낸다.
     * 대기열이 가득 차면 버린다: 요청은 PENDING으로 남고 주기 작업이 나중에 다시 분류한다.
     * (요청 등록 스레드가 AI 응답을 기다리게 되면 안 되므로 호출한 쪽에서 실행하지 않는다.)
     */
    @Bean
    ThreadPoolTaskExecutor classificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("ai-classify-");
        executor.setRejectedExecutionHandler(
                (task, pool) -> log.warn("분류 대기열이 가득 차 이번 분류를 건너뜁니다. 주기 작업에서 다시 시도합니다."));
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }
}
