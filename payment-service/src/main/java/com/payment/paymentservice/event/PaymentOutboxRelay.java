package com.payment.paymentservice.event;

import com.payment.paymentservice.domain.PaymentOutbox;
import com.payment.paymentservice.domain.PaymentOutbox.OutboxStatus;
import com.payment.paymentservice.lock.DistributedLock;
import com.payment.paymentservice.repository.PaymentOutboxRepository;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * PaymentOutbox 테이블을 감시하여 PENDING 항목을 Kafka로 발행합니다.
 * 분산 락으로 다중 인스턴스 중복 처리를 방지합니다.
 * 각 항목 처리는 PaymentOutboxItemProcessor(별도 빈)에 위임하여
 * self-invocation 없이 독립 트랜잭션이 보장됩니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOutboxRelay {

    private final PaymentOutboxRepository outboxRepository;
    private final PaymentOutboxItemProcessor itemProcessor;

    @Scheduled(fixedDelayString = "${payment.outbox.relay-interval-ms:5000}")
    @DistributedLock(key = "'lock:payment-outbox-relay'", waitTime = 0, throwOnFailure = false)
    public void relay() {
        List<PaymentOutbox> pendingItems = outboxRepository
            .findByStatusAndNextRetryAtBeforeOrderByCreatedAtAsc(OutboxStatus.PENDING, LocalDateTime.now());

        if (pendingItems.isEmpty()) {
            return;
        }

        log.info("Relaying {} pending payment outbox items", pendingItems.size());
        int successCount = 0;
        int failCount = 0;

        for (PaymentOutbox outbox : pendingItems) {
            if (itemProcessor.process(outbox)) successCount++;
            else failCount++;
        }

        log.info("Payment outbox relay completed: success={}, failed={}", successCount, failCount);
    }
}
