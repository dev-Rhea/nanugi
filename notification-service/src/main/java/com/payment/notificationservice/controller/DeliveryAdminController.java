package com.payment.notificationservice.controller;
import com.payment.notificationservice.domain.NotificationLog;
import com.payment.notificationservice.repository.NotificationLogRepository;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/admin/notifications/delivery") @RequiredArgsConstructor
public class DeliveryAdminController {
    private final NotificationLogRepository logs;
    @GetMapping("/settlement/{id}") @Transactional(readOnly=true)
    public List<DeliveryStatus> settlement(@PathVariable Long id) { return logs.findBySettlementId(id).stream().map(DeliveryStatus::from).toList(); }
    @GetMapping("/event/{eventId}") @Transactional(readOnly=true)
    public List<DeliveryStatus> event(@PathVariable String eventId) { return logs.findByEventId(eventId).stream().map(DeliveryStatus::from).toList(); }
    public record DeliveryStatus(Long id,String eventId,Long settlementId,String recipientUuid,NotificationLog.NotificationType type,
        NotificationLog.NotificationStatus status,int attempts,String error,LocalDateTime createdAt,LocalDateTime updatedAt,LocalDateTime sentAt) {
        static DeliveryStatus from(NotificationLog row) { return new DeliveryStatus(row.getId(),row.getEventId(),row.getSettlementId(),row.getRecipientUuid(),row.getType(),row.getStatus(),row.getAttemptCount(),row.getErrorMessage(),row.getCreatedAt(),row.getUpdatedAt(),row.getSentAt()); }
    }
}
