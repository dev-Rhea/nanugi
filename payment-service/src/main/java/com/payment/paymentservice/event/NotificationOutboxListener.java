package com.payment.paymentservice.event;

import com.payment.paymentservice.service.NotificationRetryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutboxListener {
    private final NotificationRetryService retryService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void afterCommit(SettlementEventPublisher.NotificationQueued event) {
        try {
            retryService.dispatchById(event.outboxId());
        } catch (RuntimeException e) {
            // Outbox는 이미 커밋되어 1분 스케줄에서 다시 처리된다.
            log.warn("Immediate notification dispatch deferred: outboxId={}", event.outboxId());
        }
    }
}
