package com.payment.notificationservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.dto.SettlementReminderEvent;
import com.payment.notificationservice.service.KakaoAlimTalkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * 미입금 독촉 이벤트 Kafka 컨슈머.
 * settlement.reminder 토픽에서 이벤트를 수신하여 독촉 메시지를 발송합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SettlementReminderConsumer {

    private final KakaoAlimTalkService kakaoAlimTalkService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
        topics = "${kafka.topic.settlement-reminder}",
        groupId = "notification-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void consume(ConsumerRecord<String, String> record, Acknowledgment ack) {
        SettlementReminderEvent event;
        try {
            event = objectMapper.readValue(record.value(), SettlementReminderEvent.class);
        } catch (Exception e) {
            log.error("Failed to deserialize settlement reminder, skipping: error={}", e.getClass().getSimpleName());
            ack.acknowledge();
            return;
        }

        event.useLegacyEventId(record.topic() + ":" + record.partition() + ":" + record.offset());

        try {
            log.info("Received settlement reminder event: settlementId={}", event.getSettlementId());
            kakaoAlimTalkService.sendPaymentReminder(event);
            ack.acknowledge();
            log.info("Settlement reminder processed: settlementId={}", event.getSettlementId());
        } catch (Exception e) {
            log.error("Failed to process settlement reminder: settlementId={}, error={}",
                event.getSettlementId(), e.getClass().getSimpleName());
            throw new IllegalStateException("Settlement notification delivery failed", e);
        }
    }
}
