package com.payment.notificationservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.dto.SettlementNotificationEvent;
import com.payment.notificationservice.service.KakaoAlimTalkService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SettlementNotificationConsumerTest {
    final KakaoAlimTalkService service = mock(KakaoAlimTalkService.class);
    final Acknowledgment ack = mock(Acknowledgment.class);
    final SettlementNotificationConsumer consumer = new SettlementNotificationConsumer(service, new ObjectMapper());
    final ConsumerRecord<String, String> record = new ConsumerRecord<>("settlement.notification", 2, 10L, "1",
        "{\"settlementId\":1,\"hostId\":2,\"participants\":[]}");

    @Test void failureIsRethrownWithoutAcknowledgingOffset() {
        doThrow(new IllegalStateException("delivery unavailable")).when(service).sendSettlementRequest(any());
        assertThatThrownBy(() -> consumer.consume(record, ack)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(ack);
    }

    @Test void legacyRecordHasStableIdentityAcrossRedelivery() {
        consumer.consume(record, ack);
        consumer.consume(record, ack);
        var event = org.mockito.ArgumentCaptor.forClass(SettlementNotificationEvent.class);
        verify(service, times(2)).sendSettlementRequest(event.capture());
        assertThat(event.getAllValues()).extracting(SettlementNotificationEvent::getEventId)
            .containsExactly("settlement.notification:2:10", "settlement.notification:2:10");
        verify(ack, times(2)).acknowledge();
    }
}
