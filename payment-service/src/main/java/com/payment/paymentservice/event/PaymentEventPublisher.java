package com.payment.paymentservice.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentOutbox;
import com.payment.paymentservice.domain.PaymentOutbox.PaymentEventType;
import com.payment.paymentservice.repository.PaymentOutboxRepository;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 결제 이벤트를 PaymentOutbox 테이블에 저장합니다.
 * Payment 처리와 동일 트랜잭션 내에서 호출되어야 합니다.
 * Message Relay가 Outbox를 감시하며 Kafka로 발행합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private final PaymentOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRIES = 5;

    @Transactional
    public void publishPaymentSuccess(PaymentBatchItem item) {
        saveToOutbox(item, PaymentEventType.PAYMENT_SUCCESS);
    }

    @Transactional
    public void publishPaymentFailed(PaymentBatchItem item) {
        saveToOutbox(item, PaymentEventType.PAYMENT_FAILED);
    }

    private void saveToOutbox(PaymentBatchItem item, PaymentEventType eventType) {
        String idempotencyKey = buildIdempotencyKey(item);

        if (outboxRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.info("Duplicate outbox entry skipped: idempotencyKey={}", idempotencyKey);
            return;
        }

        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                "groupBuyId", item.getGroupBuyId(),
                "participantId", item.getParticipantId(),
                "orderId", item.getOrderId() != null ? item.getOrderId() : "",
                "paymentKey", item.getPaymentKey() != null ? item.getPaymentKey() : "",
                "amount", item.getAmount(),
                "status", item.getStatus().name()
            ));

            PaymentOutbox outbox = PaymentOutbox.builder()
                .groupBuyId(item.getGroupBuyId())
                .participantId(item.getParticipantId())
                .orderId(item.getOrderId())
                .idempotencyKey(idempotencyKey)
                .eventType(eventType)
                .payload(payload)
                .maxRetries(MAX_RETRIES)
                .build();

            outboxRepository.save(outbox);
            log.info("Payment event saved to outbox: idempotencyKey={}, eventType={}", idempotencyKey, eventType);
        } catch (DataIntegrityViolationException e) {
            // unique constraint 위반 = 동시 요청으로 인한 중복 — 정상적인 멱등성 처리
            log.info("Duplicate outbox entry by constraint: idempotencyKey={}", idempotencyKey);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("결제 이벤트 직렬화 실패: " + idempotencyKey, e);
        }
    }

    private String buildIdempotencyKey(PaymentBatchItem item) {
        return item.getOrderId() != null
            ? item.getOrderId()
            : "GB" + item.getGroupBuyId() + "_P" + item.getParticipantId();
    }
}
