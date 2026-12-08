package com.payment.orderservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.OrderEventOutbox;
import com.payment.orderservice.repository.OrderEventOutboxRepository;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderOutboxDispatcher {
    private final OrderEventOutboxRepository events;
    private final ObjectMapper mapper;
    private final KafkaTemplate<String, Object> kafka;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatch(Long id) {
        var event = events.findByIdForUpdate(id).orElse(null);
        if (event == null || event.getStatus() != OrderEventOutbox.Status.PENDING) return;
        try {
            kafka.send(event.getTopic(), event.getGroupBuyId().toString(), mapper.readTree(event.getPayload()))
                .get(10, TimeUnit.SECONDS);
            event.succeeded();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            event.failed();
        } catch (Exception e) {
            event.failed();
        }
    }
}
