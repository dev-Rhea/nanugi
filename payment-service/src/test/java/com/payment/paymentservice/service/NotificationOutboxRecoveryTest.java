package com.payment.paymentservice.service;

import com.payment.common.domain.*;
import com.payment.paymentservice.event.SettlementEventPublisher;
import com.payment.paymentservice.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class NotificationOutboxRecoveryTest {
    @Test void manualResetStartsANewRetryBudget() {
        NotificationOutbox outbox = NotificationOutbox.builder().settlementId(1L)
            .notificationType(NotificationOutbox.NotificationType.SETTLEMENT_NOTIFICATION)
            .payload("{}").maxRetries(2).build();
        outbox.markFailed("first"); outbox.markFailed("second");
        assertThat(outbox.getStatus()).isEqualTo(NotificationOutbox.OutboxStatus.FAILED);
        outbox.resetForRetry(); outbox.markFailed("temporary failure");
        assertThat(outbox.getRetryCount()).isEqualTo(1);
        assertThat(outbox.getStatus()).isEqualTo(NotificationOutbox.OutboxStatus.PENDING);
    }

    @SuppressWarnings("unchecked")
    @Test void failedPublishPersistsStableEventAndReservesParticipants() throws Exception {
        KafkaTemplate<String,Object> kafka = mock(KafkaTemplate.class);
        SettlementRepository settlements = mock(SettlementRepository.class);
        NotificationOutboxRepository outboxes = mock(NotificationOutboxRepository.class);
        ObjectMapper mapper = new ObjectMapper();
        Member host = Member.builder().nickname("방장").build();
        ReflectionTestUtils.setField(host, "id", 7L);
        Settlement settlement = Settlement.builder().host(host).title("저녁").totalAmount(new BigDecimal("10000"))
            .receiverBank(Bank.KAKA).receiverAccountNumber("123456789").build();
        settlement.updateStatus(SettlementStatus.IN_PROGRESS);
        SettlementParticipant friend = SettlementParticipant.builder().settlement(settlement).kakaoUuid("friend").nickname("친구").build();
        friend.setAmounts(new BigDecimal("10000"), BigDecimal.ZERO);
        settlement.addParticipant(friend);
        settlement.updateNotificationSummary("선택한 안내문");
        when(settlements.findByIdForNotification(1L)).thenReturn(Optional.of(settlement));
        when(kafka.send(anyString(), anyString(), any())).thenAnswer(invocation -> {
            verify(outboxes).save(any(NotificationOutbox.class));
            return CompletableFuture.failedFuture(new IllegalStateException("Kafka unavailable"));
        });
        var publisher = new SettlementEventPublisher(kafka, settlements, mock(SettlementParticipantRepository.class),
            outboxes, RetryTemplate.builder().maxAttempts(2).fixedBackoff(1).build(), mapper,
            mock(org.springframework.context.ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(publisher, "notificationTopic", "settlement.notification");
        ReflectionTestUtils.setField(publisher, "sendTimeoutSeconds", 1L);
        ReflectionTestUtils.setField(publisher, "maxOutboxRetries", 5);
        publisher.publishNotification(1L, 7L);
        var captor = org.mockito.ArgumentCaptor.forClass(NotificationOutbox.class);
        verify(outboxes).save(captor.capture());
        var outbox = captor.getValue();
        var event = mapper.readTree(outbox.getPayload());
        assertThat(event.path("eventId").asText()).isNotBlank();
        assertThat(event.path("bank").asText()).isEqualTo("KAKA");
        assertThat(event.path("accountNumber").asText()).isEqualTo("123456789");
        assertThat(event.path("summary").asText()).isEqualTo("선택한 안내문");
        assertThat(friend.isMessageSent()).isTrue();
        assertThat(outbox.getStatus()).isEqualTo(NotificationOutbox.OutboxStatus.PENDING);
        when(outboxes.findByIdForUpdate(10L)).thenReturn(Optional.of(outbox));
        var retry = new NotificationRetryService(outboxes, publisher);
        retry.dispatchById(10L);
        assertThat(outbox.getRetryCount()).isEqualTo(1);
        var sentEvents = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(kafka, times(2)).send(eq("settlement.notification"), eq("1"), sentEvents.capture());
        assertThat(mapper.readTree(mapper.writeValueAsString(sentEvents.getValue())).path("eventId").asText())
            .isEqualTo(event.path("eventId").asText());
        clearInvocations(kafka, outboxes);
        publisher.publishNotification(1L, 7L);
        verifyNoInteractions(kafka, outboxes);
    }
}
