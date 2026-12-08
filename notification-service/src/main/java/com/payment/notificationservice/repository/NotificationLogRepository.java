package com.payment.notificationservice.repository;

import com.payment.notificationservice.domain.NotificationLog;
import com.payment.notificationservice.domain.NotificationLog.NotificationType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    List<NotificationLog> findBySettlementId(Long settlementId);
    java.util.Optional<NotificationLog> findByEventIdAndRecipientUuid(String eventId, String recipientUuid);
    List<NotificationLog> findByEventId(String eventId);

    long countBySettlementIdAndType(Long settlementId, NotificationType type);
}
