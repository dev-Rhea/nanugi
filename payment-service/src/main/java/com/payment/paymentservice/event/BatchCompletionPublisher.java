package com.payment.paymentservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.GroupBuyParticipant.ParticipantPaymentStatus;
import com.payment.common.domain.PaymentEventOutbox;
import com.payment.common.domain.PaymentEventOutbox.PaymentEventType;
import com.payment.paymentservice.repository.GroupBuyParticipantRepository;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import com.payment.paymentservice.repository.PaymentEventOutboxRepository;
import com.payment.paymentservice.service.GroupBuyPaymentService.PaymentSuccessEvent;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class BatchCompletionPublisher {
    private final PaymentEventOutboxRepository events;
    private final PaymentBatchItemRepository items;
    private final GroupBuyParticipantRepository participants;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher publisher;

    @Transactional
    public void enqueueIfComplete(Long groupBuyId) {
        if (events.existsByGroupBuyIdAndEventType(groupBuyId, PaymentEventType.PAYMENT_SUCCESS)) return;
        var batch = items.findByGroupBuyId(groupBuyId);
        var people = participants.findAllByGroupBuy_Id(groupBuyId);
        if (batch.isEmpty() || batch.size() != people.size() || batch.stream().anyMatch(i -> !i.isSuccessful())
            || people.stream().anyMatch(p -> p.getPaymentStatus() != ParticipantPaymentStatus.PAID)) return;
        String payload;
        try {
            payload = mapper.writeValueAsString(new PaymentSuccessEvent(groupBuyId, LocalDateTime.now()));
        } catch (Exception e) {
            throw new IllegalStateException("Payment completion serialization failed");
        }
        var event = events.save(PaymentEventOutbox.builder().groupBuyId(groupBuyId)
            .eventType(PaymentEventType.PAYMENT_SUCCESS).payload(payload).maxRetries(5).build());
        publisher.publishEvent(new Queued(event.getId()));
    }

    public record Queued(Long id) {}
}
