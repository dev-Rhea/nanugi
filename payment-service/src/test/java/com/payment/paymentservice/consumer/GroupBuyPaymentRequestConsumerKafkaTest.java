package com.payment.paymentservice.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.payment.common.domain.GroupBuyParticipant;
import com.payment.paymentservice.config.JacksonConfig;
import com.payment.paymentservice.config.KafkaConfig;
import com.payment.paymentservice.dto.request.BatchPaymentRequest;
import com.payment.paymentservice.repository.GroupBuyParticipantRepository;
import com.payment.paymentservice.service.GroupBuyPaymentService;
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
 * 실제 브로커(Embedded Kafka)에 order-service와 같은 모양의 JSON을 넣었을 때
 * 리스너 컨테이너가 토픽을 구독해 일괄 결제를 호출하는지, 잘못된 메시지가 뒤 메시지를
 * 막지 않는지 확인한다.
 */
@SpringJUnitConfig(classes = {KafkaConfig.class, JacksonConfig.class, GroupBuyPaymentRequestConsumer.class, GroupBuyPaymentRequestConsumerKafkaTest.TestBeans.class})
@EmbeddedKafka(partitions = 1, topics = "group-buy.payment.request")
@TestPropertySource(properties = {
    "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
    "kafka.topic.group-buy-payment-request=group-buy.payment.request",
    "kafka.consumer.retry-interval-ms=100",
    "kafka.consumer.max-retries=1"
})
class GroupBuyPaymentRequestConsumerKafkaTest {

    /**
     * @Configuration을 붙이지 않는다. 붙이면 같은 패키지를 스캔하는 @SpringBootTest 컨텍스트에
     * 이 mock 빈들이 섞여 들어가 실제 빈을 덮어쓴다.
     */
    static class TestBeans {

        @Bean
        GroupBuyPaymentService groupBuyPaymentService() {
            return mock(GroupBuyPaymentService.class);
        }

        @Bean
        GroupBuyParticipantRepository groupBuyParticipantRepository() {
            GroupBuyParticipant participant = mock(GroupBuyParticipant.class);
            when(participant.getId()).thenReturn(1L);
            when(participant.getBillingKey()).thenReturn("bk_1");
            GroupBuyParticipantRepository repository = mock(GroupBuyParticipantRepository.class);
            when(repository.findAllByGroupBuy_Id(42L)).thenReturn(List.of(participant));
            return repository;
        }
    }

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private GroupBuyPaymentService paymentService;

    @Test
    void 결제_요청_토픽의_메시지로_일괄_결제를_실행하고_잘못된_메시지는_건너뛴다() {
        KafkaTemplate<String, String> template = stringTemplate();

        template.send("group-buy.payment.request", "41", "not-json");
        template.send("group-buy.payment.request", "42", """
            {"groupBuyId": 42, "productName": "생수", "pricePerPerson": 4500,
             "participants": [{"participantId": 1, "kakaoUuid": "u1", "nickname": "철수"}],
             "timestamp": [2026, 11, 22, 10, 0, 0]}
            """);
        template.flush();

        verify(paymentService, timeout(15_000))
            .processBatchPayment(argThat((BatchPaymentRequest r) -> r.groupBuyId().equals(42L)));
        // 해석할 수 없는 메시지(41)로는 결제를 시도하지 않는다
        verify(paymentService, after(500).times(1)).processBatchPayment(any());
        assertThat(broker.getTopics()).contains("group-buy.payment.request");
    }

    private KafkaTemplate<String, String> stringTemplate() {
        Map<String, Object> props = KafkaTestUtils.producerProps(broker);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    }
}
