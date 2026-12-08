package com.payment.common.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "order_event_outbox", uniqueConstraints = @UniqueConstraint(name = "uk_order_event_dedup", columnNames = "dedup_key"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderEventOutbox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String dedupKey;
    @Column(nullable = false)
    private String topic;
    @Column(nullable = false)
    private Long groupBuyId;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    private int attempts;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
    private LocalDateTime processedAt;

    public OrderEventOutbox(String topic, Long groupBuyId, String payload) {
        this.topic = topic;
        this.groupBuyId = groupBuyId;
        this.payload = payload;
        this.dedupKey = topic + ":" + groupBuyId;
        this.status = Status.PENDING;
        this.createdAt = LocalDateTime.now();
        this.nextAttemptAt = createdAt;
    }

    public void succeeded() {
        status = Status.SUCCESS;
        processedAt = LocalDateTime.now();
    }

    public void failed() {
        attempts++;
        status = attempts >= 5 ? Status.FAILED : Status.PENDING;
        nextAttemptAt = LocalDateTime.now().plusMinutes(1L << Math.min(attempts - 1, 6));
    }

    public void reset() {
        status = Status.PENDING;
        attempts = 0;
        processedAt = null;
        nextAttemptAt = LocalDateTime.now();
    }

    public enum Status { PENDING, SUCCESS, FAILED }
}
