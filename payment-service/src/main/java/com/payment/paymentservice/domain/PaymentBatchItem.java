package com.payment.paymentservice.domain;

import com.payment.common.domain.BaseEntity;
import com.payment.paymentservice.config.AesEncryptionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(
    name = "payment_batch_items",
    uniqueConstraints = @UniqueConstraint(columnNames = {"group_buy_id", "participant_id"})
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentBatchItem extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_buy_id", nullable = false)
    private Long groupBuyId;

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Column(nullable = false)
    private String nickname;

    @Convert(converter = AesEncryptionConverter.class)
    @Column(nullable = false, length = 512)
    private String billingKey;

    @Column(nullable = false, precision = 15, scale = 0)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BatchItemStatus status;

    private String orderId;

    private String paymentKey;

    private String errorMessage;

    private LocalDateTime processedAt;

    @Builder
    public PaymentBatchItem(Long groupBuyId, Long participantId, String nickname,
                            String billingKey, BigDecimal amount) {
        this.groupBuyId = groupBuyId;
        this.participantId = participantId;
        this.nickname = nickname;
        this.billingKey = billingKey;
        this.amount = amount;
        this.status = BatchItemStatus.PENDING;
    }

    public void markSuccess(String orderId, String paymentKey) {
        this.orderId = orderId;
        this.paymentKey = paymentKey;
        this.status = BatchItemStatus.SUCCESS;
        this.processedAt = LocalDateTime.now();
    }

    public void markFailed(String orderId, String errorMessage) {
        this.orderId = orderId;
        this.errorMessage = errorMessage;
        this.status = BatchItemStatus.FAILED;
        this.processedAt = LocalDateTime.now();
    }

    public enum BatchItemStatus {
        PENDING,
        SUCCESS,
        FAILED
    }
}
