package com.payment.paymentservice.dto.response;

import com.payment.common.domain.NotificationOutbox;
import java.time.LocalDateTime;

public record NotificationOutboxResponse(Long id, Long settlementId,
    NotificationOutbox.NotificationType notificationType, NotificationOutbox.OutboxStatus status,
    int retryCount, int maxRetries, LocalDateTime nextRetryAt, LocalDateTime processedAt) {
    public static NotificationOutboxResponse from(NotificationOutbox o) {
        return new NotificationOutboxResponse(o.getId(), o.getSettlementId(), o.getNotificationType(),
            o.getStatus(), o.getRetryCount(), o.getMaxRetries(), o.getNextRetryAt(), o.getProcessedAt());
    }
}
