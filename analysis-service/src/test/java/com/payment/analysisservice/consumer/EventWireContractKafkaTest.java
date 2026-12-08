package com.payment.analysisservice.consumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payment.analysisservice.config.KafkaConsumerConfig;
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
@SpringJUnitConfig(classes={ KafkaConsumerConfig.class, GroupBuyEventConsumer.class, EventWireContractKafkaTest.Beans.class })
@EmbeddedKafka(partitions=1, topics={"group-buy-completed"})
@TestPropertySource(properties={"spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}", "spring.kafka.consumer.group-id=audit", "kafka.consumer.retry-interval-ms=10", "kafka.consumer.max-retries=1"})
class EventWireContractKafkaTest {
    static class Beans {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().registerModule(new JavaTimeModule()); }

        @Bean com.payment.analysisservice.repository.SpendingRecordRepository repository() { return mock(com.payment.analysisservice.repository.SpendingRecordRepository.class); }
        @Bean com.payment.analysisservice.service.SpendingAggregationService aggregation() { return mock(com.payment.analysisservice.service.SpendingAggregationService.class); }

    }
    @Autowired EmbeddedKafkaBroker broker;

    @Autowired com.payment.analysisservice.repository.SpendingRecordRepository repository;
    @Test void producerClassHeadersAreIgnoredAndMalformedMessageDoesNotBlockNextRecord() {
        send("group-buy-completed", "not-json", false);
        send("group-buy-completed", "{\"groupBuyId\":42,\"hostId\":7,\"productName\":\"물\",\"productPrice\":10000,\"pricePerPerson\":5000,\"participantCount\":2,\"completedAt\":\"2026-12-08T12:00:00\"}", true);
        var record = org.mockito.ArgumentCaptor.forClass(com.payment.common.domain.SpendingRecord.class);
        verify(repository, timeout(15000)).save(record.capture());
        org.assertj.core.api.Assertions.assertThat(record.getValue().getMemberId()).isEqualTo(7L);
        org.assertj.core.api.Assertions.assertThat(record.getValue().getTotalAmount()).isEqualTo(10000L);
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
