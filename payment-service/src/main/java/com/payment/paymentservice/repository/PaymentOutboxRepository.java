package com.payment.paymentservice.repository;

import com.payment.paymentservice.domain.PaymentOutbox;
import com.payment.paymentservice.domain.PaymentOutbox.OutboxStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOutboxRepository extends JpaRepository<PaymentOutbox, Long> {

    List<PaymentOutbox> findByStatusAndNextRetryAtBeforeOrderByCreatedAtAsc(
        OutboxStatus status, LocalDateTime now);

    boolean existsByIdempotencyKey(String idempotencyKey);

    long countByStatus(OutboxStatus status);
}
