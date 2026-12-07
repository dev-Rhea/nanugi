package com.payment.authservice.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.exception.InvalidEventPayloadException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * payment-service가 발행한 정산 요청·재촉 이벤트를 받아 카카오 메시지로 보낸다.
 * 카카오 토큰(방장 계정)을 가진 auth-service가 발송을 맡는다.
 */
@Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "notification.legacy-consumer-enabled", havingValue = "true")
@Component
@RequiredArgsConstructor
public class SettlementNotificationConsumer {

    private static final String GROUP_ID = "auth-service-notification-group";

    private final SettlementKakaoNotifier notifier;
    private final ObjectMapper objectMapper;

    @KafkaListener(
        topics = "${kafka.topic.settlement-notification:settlement.notification}",
        groupId = GROUP_ID,
        containerFactory = "stringKafkaListenerContainerFactory"
    )
    public void handleSettlementNotification(String payload) {
        notifier.notifySettlementRequest(parse(payload));
    }

    @KafkaListener(
        topics = "${kafka.topic.settlement-reminder:settlement.reminder}",
        groupId = GROUP_ID,
        containerFactory = "stringKafkaListenerContainerFactory"
    )
    public void handleSettlementReminder(String payload) {
        notifier.notifySettlementReminder(parse(payload));
    }

    private SettlementNotificationMessage parse(String payload) {
        SettlementNotificationMessage message;
        try {
            message = objectMapper.readValue(payload, SettlementNotificationMessage.class);
        } catch (JsonProcessingException e) {
            throw new InvalidEventPayloadException("정산 알림 이벤트를 해석할 수 없습니다.", e);
        }
        if (message.hostId() == null) {
            throw new InvalidEventPayloadException(
                "정산 알림 이벤트에 hostId가 없습니다: settlementId=" + message.settlementId());
        }
        if (message.participants() == null || message.participants().isEmpty()) {
            throw new InvalidEventPayloadException(
                "정산 알림 이벤트에 수신자가 없습니다: settlementId=" + message.settlementId());
        }
        return message;
    }
}
