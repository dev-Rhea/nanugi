package com.payment.notificationservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.dto.SettlementNotificationEvent;
import com.payment.notificationservice.service.KakaoAlimTalkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * 정산 알림 이벤트 Kafka 컨슈머.
 * settlement.notification 토픽에서 이벤트를 수신하여 카카오 메시지를 발송합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SettlementNotificationConsumer {

    private final KakaoAlimTalkService kakaoAlimTalkService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
        topics = "${kafka.topic.settlement-notification}",
        groupId = "notification-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void consume(ConsumerRecord<String, String> record, Acknowledgment ack) {
        SettlementNotificationEvent event;
        try {
            event = objectMapper.readValue(record.value(), SettlementNotificationEvent.class);
        } catch (Exception e) {
            log.error("Failed to deserialize settlement notification, skipping: error={}", e.getClass().getSimpleName());
            ack.acknowledge(); // 역직렬화 실패는 재시도 불가, 스킵
            return;
        }

        event.useLegacyEventId(record.topic() + ":" + record.partition() + ":" + record.offset());

        try {
            log.info("Received settlement notification event: settlementId={}", event.getSettlementId());
            kakaoAlimTalkService.sendSettlementRequest(event);
            ack.acknowledge();
            log.info("Settlement notification processed: settlementId={}", event.getSettlementId());
        } catch (Exception e) {
            // ack 안 함 → Kafka가 재전달 (at-least-once)
            log.error("Failed to process settlement notification: settlementId={}, error={}",
                event.getSettlementId(), e.getClass().getSimpleName());
            throw new IllegalStateException("Settlement notification delivery failed", e);
        }
    }
}
