package com.payment.orderservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payment.common.domain.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class OrderEventPublisherTest {
    @Test @SuppressWarnings("unchecked")
    void paymentRequestIsPersistedWithoutBillingCredentialsAndIsNotSentDirectly() throws Exception {
        KafkaTemplate<String,Object> kafka=mock(KafkaTemplate.class);
        var outbox=mock(OrderOutboxService.class);
        var publisher=new OrderEventPublisher(kafka,outbox);
        ReflectionTestUtils.setField(publisher,"paymentRequestTopic","group-buy.payment.request");
        var participant=mock(GroupBuyParticipant.class);
        when(participant.getId()).thenReturn(1L);when(participant.getKakaoUuid()).thenReturn("u1");when(participant.getNickname()).thenReturn("철수");
        var group=mock(GroupBuy.class);
        when(group.getId()).thenReturn(7L);when(group.getProductName()).thenReturn("물");
        when(group.getPricePerPerson()).thenReturn(new BigDecimal("4500"));when(group.getParticipants()).thenReturn(List.of(participant));
        publisher.publishPaymentRequest(group);
        var payload=org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(outbox).enqueue(eq("group-buy.payment.request"),eq(7L),payload.capture());
        String json=new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(payload.getValue());
        assertThat(json).contains("\"participantId\":1").doesNotContain("billingKey","customerKey");
        verifyNoInteractions(kafka);
    }
}
