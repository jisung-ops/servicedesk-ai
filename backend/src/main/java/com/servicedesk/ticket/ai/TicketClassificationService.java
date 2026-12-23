package com.servicedesk.ticket.ai;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.servicedesk.common.BusinessException;
import com.servicedesk.ticket.ClassificationStatus;
import com.servicedesk.ticket.Ticket;
import com.servicedesk.ticket.TicketClassification;
import com.servicedesk.ticket.TicketCreatedEvent;
import com.servicedesk.ticket.TicketHistory;
import com.servicedesk.ticket.TicketHistory.Action;
import com.servicedesk.ticket.TicketHistoryRepository;
import com.servicedesk.ticket.TicketPriority;
import com.servicedesk.ticket.TicketRepository;
import com.servicedesk.ticket.sla.BusinessCalendar;

/**
 * 요청 AI 분류.
 *
 * 흐름: 요청 등록이 커밋되면 → 별도 스레드에서 분류 → 결과 저장(유형·모듈·감정·긴급도, 긴급도에 맞춰 처리 기한 재계산).
 * - AI가 실패해도 요청 접수는 이미 끝났다. FAILED로 남기고 주기 작업이 다시 시도한다.
 * - 모델 응답을 기다리는 동안에는 트랜잭션을 열지 않는다(DB 연결을 몇 초씩 붙잡지 않도록).
 * - 그사이 담당자가 요청을 고쳤으면 버전 충돌이 나므로, 최신 상태를 다시 읽어 반영한다.
 * - 담당자가 직접 고친 분류(MANUAL)는 덮어쓰지 않는다.
 */
@Service
public class TicketClassificationService {

    private static final Logger log = LoggerFactory.getLogger(TicketClassificationService.class);

    /** 버전 충돌 시 다시 읽어 반영하는 횟수. */
    private static final int SAVE_RETRIES = 3;
    /** 주기 작업 한 번에 다시 분류하는 최대 건수. */
    private static final int RETRY_BATCH = 20;

    private final TicketRepository ticketRepository;
    private final TicketHistoryRepository historyRepository;
    private final TicketClassifier classifier;
    private final BusinessCalendar calendar;
    private final ClassificationProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TicketClassificationService(TicketRepository ticketRepository, TicketHistoryRepository historyRepository,
            TicketClassifier classifier, BusinessCalendar calendar, ClassificationProperties properties, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.ticketRepository = ticketRepository;
        this.historyRepository = historyRepository;
        this.classifier = classifier;
        this.calendar = calendar;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** 요청 등록이 커밋된 뒤 백그라운드에서 분류한다. 등록 API는 분류를 기다리지 않는다. */
    @Async("classificationExecutor")
    @TransactionalEventListener
    public void onTicketCreated(TicketCreatedEvent event) {
        if (properties.auto()) {
            classify(event.ticketId());
        }
    }

    /** 실패했거나 멈춘 분류를 주기적으로 다시 시도한다. */
    @Scheduled(initialDelayString = "${servicedesk.ai.classification.retry-interval:PT5M}",
            fixedDelayString = "${servicedesk.ai.classification.retry-interval:PT5M}")
    public void retryUnfinished() {
        if (!properties.auto()) {
            return;
        }
        Instant staleBefore = clock.instant().minus(properties.retryInterval());
        List<Long> ids = ticketRepository.findIdsToReclassify(properties.maxAttempts(), staleBefore,
                PageRequest.of(0, RETRY_BATCH));
        if (!ids.isEmpty()) {
            log.info("분류를 다시 시도합니다: {}건", ids.size());
            ids.forEach(this::classify);
        }
    }

    /** 담당자가 요청한 재분류. 직접 고친 분류였더라도 AI 결과로 바꾼다. 결과를 기다렸다가 돌려준다. */
    public ClassificationStatus reclassify(Long ticketId) {
        tx.executeWithoutResult(status -> loadTicket(ticketId).requestReclassification());
        return classify(ticketId);
    }

    /** 요청 한 건을 분류하고 저장한다. 분류 후 상태를 돌려준다. */
    public ClassificationStatus classify(Long ticketId) {
        Input input = tx.execute(status -> ticketRepository.findById(ticketId)
                .filter(t -> t.getClassificationStatus() != ClassificationStatus.MANUAL)
                .map(t -> new Input(t.getTitle(), t.getContent()))
                .orElse(null));
        if (input == null) {
            return ClassificationStatus.MANUAL;
        }

        TicketClassification result;
        try {
            result = classifier.classify(input.title(), input.content());
        } catch (RuntimeException e) {
            // 고객 글이 로그에 남지 않도록 예외 종류와 메시지만 남긴다. 가장 깊은 원인(예: 429 사용량 초과)도 함께 남긴다.
            log.warn("요청 {} 분류 실패({}): {} / 원인: {}", ticketId, classifier.name(), e.toString(),
                    NestedExceptionUtils.getMostSpecificCause(e).toString());
            return saveWithRetry(ticketId, ticket -> {
                ticket.markClassificationFailed();
                record(ticket, Action.CLASSIFY_FAILED,
                        classifier.name() + " 분류 실패 (" + ticket.getClassificationAttempts() + "회째)");
                return ticket.getClassificationStatus();
            });
        }

        return saveWithRetry(ticketId, ticket -> {
            TicketPriority before = ticket.getPriority();
            Instant newDueAt = calendar.plusBusinessHours(ticket.getCreatedAt(), result.priority().slaBusinessHours());
            if (ticket.applyAiClassification(result, newDueAt, clock.instant())) {
                record(ticket, Action.CLASSIFIED, describe(result, before));
            }
            return ticket.getClassificationStatus();
        });
    }

    // ---------- 내부 도우미 ----------

    private interface TicketUpdate {
        ClassificationStatus apply(Ticket ticket);
    }

    private record Input(String title, String content) {
    }

    /** 최신 상태를 읽어 고치고 저장한다. 그사이 누가 고쳐 버전이 바뀌었으면 다시 읽어서 한다. */
    private ClassificationStatus saveWithRetry(Long ticketId, TicketUpdate update) {
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(status -> update.apply(loadTicket(ticketId)));
            } catch (OptimisticLockingFailureException e) {
                if (attempt >= SAVE_RETRIES) {
                    throw e;
                }
                log.debug("요청 {} 분류 저장 중 버전 충돌, 다시 시도합니다({}회째).", ticketId, attempt);
            }
        }
    }

    private Ticket loadTicket(Long ticketId) {
        return ticketRepository.findById(ticketId).orElseThrow(() -> BusinessException.notFound("요청"));
    }

    private String describe(TicketClassification result, TicketPriority before) {
        StringBuilder sb = new StringBuilder(classifier.name()).append(" 분류: ").append(result.summary());
        if (before != result.priority()) {
            sb.append(" (긴급도 ").append(before.label()).append(" → ").append(result.priority().label())
                    .append(", 처리 기한 다시 계산)");
        }
        if (!result.reason().isEmpty()) {
            sb.append(" — ").append(result.reason());
        }
        return sb.toString();
    }

    /** actor 없이 남긴다: 시스템(AI)이 한 일. */
    private void record(Ticket ticket, Action action, String detail) {
        historyRepository.save(new TicketHistory(ticket, null, action, detail, clock.instant()));
    }
}
