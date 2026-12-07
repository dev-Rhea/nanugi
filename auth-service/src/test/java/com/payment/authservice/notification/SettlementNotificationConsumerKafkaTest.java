package com.payment.authservice.notification;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.authservice.config.KafkaConsumerConfig;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/**
 * payment-service가 발행하는 정산 요청·재촉 토픽을 실제 브로커(Embedded Kafka)에서
 * 구독해 알림 발송으로 이어지는지 확인한다. 이전에는 두 토픽을 구독하는 쪽이 없었다.
 */
@SpringJUnitConfig(classes = {KafkaConsumerConfig.class, SettlementNotificationConsumer.class, SettlementNotificationConsumerKafkaTest.TestBeans.class})
@EmbeddedKafka(partitions = 1, topics = {"settlement.notification", "settlement.reminder"})
@TestPropertySource(properties = {
    "notification.legacy-consumer-enabled=true",
    "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
    "kafka.topic.settlement-notification=settlement.notification",
    "kafka.topic.settlement-reminder=settlement.reminder",
    "kafka.consumer.retry-interval-ms=100",
    "kafka.consumer.max-retries=1"
})
class SettlementNotificationConsumerKafkaTest {

    /**
     * @Configuration을 붙이지 않는다. 붙이면 같은 패키지를 스캔하는 @SpringBootTest 컨텍스트에
     * 이 mock 빈들이 섞여 들어가 실제 빈을 덮어쓴다.
     */
    static class TestBeans {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        SettlementKakaoNotifier settlementKakaoNotifier() {
            SettlementKakaoNotifier notifier = mock(SettlementKakaoNotifier.class);
            NotificationResult ok = new NotificationResult(1, 0, List.of(), null);
            when(notifier.notifySettlementRequest(org.mockito.ArgumentMatchers.any())).thenReturn(ok);
            when(notifier.notifySettlementReminder(org.mockito.ArgumentMatchers.any())).thenReturn(ok);
            return notifier;
        }
    }

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private SettlementKakaoNotifier notifier;

    @Test
    void 정산_요청과_재촉_토픽을_구독해_알림을_보낸다() {
        KafkaTemplate<String, String> template = stringTemplate();

        template.send("settlement.notification", "3", """
            {"settlementId": 3, "hostId": 10, "hostName": "방장", "bank": "KAKA", "accountNumber": "3333",
             "participants": [{"uuid": "u1", "nickname": "철수", "amount": 15001}]}
            """);
        template.send("settlement.reminder", "4", """
            {"settlementId": 4, "hostId": 10, "hostName": "방장",
             "participants": [{"uuid": "u2", "nickname": "영희", "amount": 2500}]}
            """);
        template.flush();

        verify(notifier, timeout(15_000))
            .notifySettlementRequest(argThat(m -> m.settlementId().equals(3L)));
        verify(notifier, timeout(15_000))
            .notifySettlementReminder(argThat(m -> m.settlementId().equals(4L)));
    }

    private KafkaTemplate<String, String> stringTemplate() {
        Map<String, Object> props = KafkaTestUtils.producerProps(broker);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    }
}
