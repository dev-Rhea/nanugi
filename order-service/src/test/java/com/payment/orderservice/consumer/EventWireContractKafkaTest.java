package com.payment.orderservice.consumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payment.orderservice.config.KafkaConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.*;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.mockito.Mockito.*;
@SpringJUnitConfig(classes={ KafkaConfig.class, PaymentResultConsumer.class, EventWireContractKafkaTest.Beans.class })
@EmbeddedKafka(partitions=1, topics={"group-buy.payment.success"})
@TestPropertySource(properties={"spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}", "spring.kafka.consumer.group-id=audit", "kafka.consumer.retry-interval-ms=10", "kafka.consumer.max-retries=1"})
class EventWireContractKafkaTest {
    static class Beans {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().registerModule(new JavaTimeModule()); }

        @Bean com.payment.orderservice.repository.GroupBuyRepository repository() { return mock(com.payment.orderservice.repository.GroupBuyRepository.class); }
        @Bean com.payment.orderservice.event.OrderEventPublisher publisher() { return mock(com.payment.orderservice.event.OrderEventPublisher.class); }

    }
    @Autowired EmbeddedKafkaBroker broker;

    @Autowired com.payment.orderservice.repository.GroupBuyRepository repository;
    @Autowired com.payment.orderservice.event.OrderEventPublisher publisher;
    @Test void headerlessPaymentAndMalformedMessageCanBeConsumedInSequence() {
        var group = com.payment.common.domain.GroupBuy.builder().productName("물").productPrice(java.math.BigDecimal.TEN).build();
        group.updateStatus(com.payment.common.domain.GroupBuyStatus.CONFIRMED);
        when(repository.findByIdWithParticipants(42L)).thenReturn(java.util.Optional.of(group));
        send("group-buy.payment.success", "not-json", false);
        send("group-buy.payment.success", "{\"groupBuyId\":42,\"completedAt\":\"2026-12-08T12:00:00\"}", false);
        verify(publisher, timeout(15000)).publishGroupBuyCompleted(group);
        org.assertj.core.api.Assertions.assertThat(group.getStatus()).isEqualTo(com.payment.common.domain.GroupBuyStatus.PAID);
    }

    void send(String topic, String body, boolean foreignHeader) {
        var props=KafkaTestUtils.producerProps(broker);
        props.put("key.serializer", org.apache.kafka.common.serialization.StringSerializer.class);
        props.put("value.serializer", org.apache.kafka.common.serialization.StringSerializer.class);
        var factory = new DefaultKafkaProducerFactory<String,String>(props);
        var template = new KafkaTemplate<>(factory);
        try {
            var record=new org.apache.kafka.clients.producer.ProducerRecord<String,String>(topic,"42",body);
            if(foreignHeader) record.headers().add("__TypeId__", "foreign.service.UnavailableEvent".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            template.send(record); template.flush();
        } finally { factory.destroy(); }
    }
}
