package com.payment.paymentservice.event;

import com.payment.paymentservice.domain.PaymentOutbox;
import com.payment.paymentservice.domain.PaymentOutbox.PaymentEventType;
import com.payment.paymentservice.repository.PaymentOutboxRepository;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox 단건 처리 컴포넌트.
 * 별도 빈으로 분리하여 @Transactional self-invocation 문제를 방지합니다.
 * REQUIRES_NEW로 각 항목을 독립 트랜잭션으로 처리합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentOutboxItemProcessor {

    private final PaymentOutboxRepository outboxRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${kafka.topic.participant-payment-success:participant.payment.success}")
    private String paymentSuccessTopic;

    @Value("${kafka.topic.participant-payment-failed:participant.payment.failed}")
    private String paymentFailedTopic;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean process(PaymentOutbox outbox) {
        outbox.markProcessing();
        outboxRepository.save(outbox);

        try {
            String topic = outbox.getEventType() == PaymentEventType.PAYMENT_SUCCESS
                ? paymentSuccessTopic : paymentFailedTopic;

            kafkaTemplate.send(topic, outbox.getGroupBuyId().toString(), outbox.getPayload())
                .get(30, TimeUnit.SECONDS);

            outbox.markSuccess();
            outboxRepository.save(outbox);
            log.info("Payment outbox relayed: id={}, topic={}", outbox.getId(), topic);
            return true;
        } catch (Exception e) {
            outbox.markFailed(e.getMessage());
            outboxRepository.save(outbox);
            log.warn("Payment outbox relay failed: id={}, error={}", outbox.getId(), e.getMessage());
            return false;
        }
    }
}
