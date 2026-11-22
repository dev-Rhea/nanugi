package com.payment.orderservice.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payment.common.domain.GroupBuy;
import com.payment.common.domain.GroupBuyParticipant;
import com.payment.orderservice.event.OrderEventPublisher.PaymentRequestEvent;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 결제 요청 이벤트는 모집 확정 트랜잭션이 커밋된 뒤에만 나가야 한다. 커밋 전에 나가면
 * 확정이 롤백돼도 payment-service가 참가자 카드를 결제한다. 또 빌링키는 이벤트에 싣지 않는다.
 */
class OrderEventPublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);

    private OrderEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OrderEventPublisher(kafkaTemplate);
        ReflectionTestUtils.setField(publisher, "paymentRequestTopic", "group-buy.payment.request");
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 트랜잭션_안에서는_커밋_후에_발행한다() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishPaymentRequest(groupBuy());

        verify(kafkaTemplate, never()).send(anyString(), anyString(), any());

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(TransactionSynchronization::afterCommit);

        verify(kafkaTemplate).send(eq("group-buy.payment.request"), eq("7"), any(PaymentRequestEvent.class));
    }

    @Test
    void 롤백되면_발행하지_않는다() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishPaymentRequest(groupBuy());
        TransactionSynchronizationManager.getSynchronizations()
            .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(kafkaTemplate, never()).send(anyString(), anyString(), any());
    }

    @Test
    void 이벤트에는_빌링키를_싣지_않는다() throws Exception {
        publisher.publishPaymentRequest(groupBuy());

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(kafkaTemplate).send(eq("group-buy.payment.request"), eq("7"), event.capture());

        String json = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(event.getValue());
        assertThat(json).contains("\"participantId\":1").doesNotContain("billingKey").doesNotContain("bk_secret");
    }

    private static GroupBuy groupBuy() {
        GroupBuyParticipant participant = mock(GroupBuyParticipant.class);
        when(participant.getId()).thenReturn(1L);
        when(participant.getKakaoUuid()).thenReturn("u1");
        when(participant.getNickname()).thenReturn("철수");
        when(participant.getBillingKey()).thenReturn("bk_secret");

        GroupBuy groupBuy = mock(GroupBuy.class);
        when(groupBuy.getId()).thenReturn(7L);
        when(groupBuy.getProductName()).thenReturn("생수");
        when(groupBuy.getPricePerPerson()).thenReturn(new BigDecimal("4500"));
        when(groupBuy.getParticipants()).thenReturn(List.of(participant));
        return groupBuy;
    }
}
