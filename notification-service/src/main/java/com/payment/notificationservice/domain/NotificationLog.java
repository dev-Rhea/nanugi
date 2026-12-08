package com.payment.notificationservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "notification_logs", uniqueConstraints = @jakarta.persistence.UniqueConstraint(name="uk_notification_event_recipient",columnNames={"event_id", "recipient_uuid"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="event_id") private String eventId;
    private int attemptCount;
    private LocalDateTime updatedAt;
    @jakarta.persistence.Version private Long version;

    @Column(nullable = false)
    private Long settlementId;

    private String recipientUuid;

    private String recipientNickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationStatus status;

    private String errorMessage;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime sentAt;

    @Builder
    public NotificationLog(String eventId, Long settlementId, String recipientUuid, String recipientNickname,
                           NotificationType type) {
        this.eventId = eventId;
        this.settlementId = settlementId;
        this.recipientUuid = recipientUuid;
        this.recipientNickname = recipientNickname;
        this.type = type;
        this.status = NotificationStatus.PENDING;
        this.createdAt = LocalDateTime.now();
    }

    public void beginAttempt() {
        this.attemptCount++;
        this.status = NotificationStatus.PENDING;
        this.updatedAt = LocalDateTime.now();
    }
    public void markSent() {
        this.errorMessage = null;
        this.updatedAt = LocalDateTime.now();
        this.status = NotificationStatus.SENT;
        this.sentAt = LocalDateTime.now();
    }

    public void markFailed(String errorMessage) {
        this.updatedAt = LocalDateTime.now();
        this.status = NotificationStatus.FAILED;
        this.errorMessage = errorMessage;
    }

    public enum NotificationType {
        SETTLEMENT_REQUEST,
        PAYMENT_CONFIRMED,
        PAYMENT_REMINDER
    }

    public enum NotificationStatus {
        PENDING,
        SENT,
        FAILED
    }
}
