package com.payment.orderservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.OrderEventOutbox;
import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.orderservice.repository.OrderEventOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderOutboxService {
    private final OrderEventOutboxRepository events;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher publisher;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String topic, Long groupBuyId, Object payload) {
        if (events.findByDedupKey(topic + ":" + groupBuyId).isPresent()) return;
        String json;
        try {
            json = mapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Event serialization failed");
        }
        var row = events.save(new OrderEventOutbox(topic, groupBuyId, json));
        publisher.publishEvent(new Queued(row.getId()));
    }

    @Transactional
    public void reset(Long id) {
        var event = events.findByIdForUpdate(id)
            .orElseThrow(() -> new CustomException(CustomErrorCode.NOT_FOUND));
        if (event.getStatus() == OrderEventOutbox.Status.SUCCESS)
            throw new CustomException(CustomErrorCode.INVALID_REQUEST);
        event.reset();
    }

    public record Queued(Long id) {}
}
