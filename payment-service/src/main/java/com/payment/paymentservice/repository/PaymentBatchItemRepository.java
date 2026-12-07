package com.payment.paymentservice.repository;

import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.BatchItemStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentBatchItemRepository extends JpaRepository<PaymentBatchItem, Long> {

    List<PaymentBatchItem> findByGroupBuyId(Long groupBuyId);

    List<PaymentBatchItem> findByGroupBuyIdAndStatus(Long groupBuyId, BatchItemStatus status);

    boolean existsByGroupBuyIdAndParticipantId(Long groupBuyId, Long participantId);
}
