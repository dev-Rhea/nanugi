package com.payment.orderservice.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.test.util.ReflectionTestUtils;

/** 결제 요청 등 order-service가 발행하는 이벤트가 브로커 재전송으로 중복 적재되지 않게 한다. */
class KafkaConfigTest {

    @Test
    void 프로듀서는_멱등성과_전체_복제_확인을_켠다() {
        KafkaConfig config = new KafkaConfig();
        ReflectionTestUtils.setField(config, "bootstrapServers", "localhost:9092");

        Map<String, Object> props =
            ((DefaultKafkaProducerFactory<String, Object>) config.producerFactory()).getConfigurationProperties();

        assertThat(props)
            .containsEntry(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true)
            .containsEntry(ProducerConfig.ACKS_CONFIG, "all");
    }
}
