package com.payment.orderservice.event;

import com.payment.common.domain.OrderEventOutbox;
import com.payment.orderservice.repository.OrderEventOutboxRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class OrderOutboxRelay {
    private final OrderEventOutboxRepository events;
    private final OrderOutboxDispatcher dispatcher;

    @TransactionalEventListener
    public void queued(OrderOutboxService.Queued event) {
        try {
            dispatcher.dispatch(event.id());
        } catch (RuntimeException ignored) {
            // 커밋된 행은 다음 스케줄에서 다시 조회한다.
        }
    }

    @Scheduled(fixedDelayString = "${order.outbox.interval-ms:5000}")
    public void relay() {
        var pending = events.findByStatusAndNextAttemptAtLessThanEqualOrderById(
            OrderEventOutbox.Status.PENDING, LocalDateTime.now(), PageRequest.of(0, 100));
        for (var event : pending) {
            try {
                dispatcher.dispatch(event.getId());
            } catch (RuntimeException ignored) {
                // 한 행의 실패가 나머지 발행을 막지 않는다.
            }
        }
    }
}
