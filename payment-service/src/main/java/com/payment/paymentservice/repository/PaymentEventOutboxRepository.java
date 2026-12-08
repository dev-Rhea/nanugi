package com.payment.paymentservice.repository;

import com.payment.common.domain.PaymentEventOutbox;
import com.payment.common.domain.PaymentEventOutbox.OutboxStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentEventOutboxRepository extends JpaRepository<PaymentEventOutbox, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    List<PaymentEventOutbox> findByStatusAndNextRetryAtBeforeOrderByCreatedAtAsc(
        OutboxStatus status, LocalDateTime now);

    List<PaymentEventOutbox> findByGroupBuyId(Long groupBuyId);

    long countByStatus(OutboxStatus status);
    boolean existsByGroupBuyIdAndEventType(Long groupBuyId,PaymentEventOutbox.PaymentEventType eventType);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from PaymentEventOutbox e where e.id=:id")
    java.util.Optional<PaymentEventOutbox> findByIdForUpdate(@org.springframework.data.repository.query.Param("id")Long id);
}
