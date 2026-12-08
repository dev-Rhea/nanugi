package com.payment.paymentservice.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.payment.paymentservice.config.TestConfig;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentOutbox;
import com.payment.paymentservice.domain.PaymentOutbox.PaymentEventType;
import com.payment.paymentservice.repository.PaymentOutboxRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * PaymentEventPublisher 멱등성(Idempotency) 통합 테스트.
 *
 * 검증 포인트:
 *  1. 동일 orderId 중복 발행 → 소프트체크(existsByIdempotencyKey)로 1건만 저장
 *  2. orderId가 없는 경우 → GB+groupBuyId_P+participantId 키로 멱등성 처리
 *  3. 서로 다른 orderId → 각각 별도 저장 (격리성 확인)
 *  4. SUCCESS와 FAILED 이벤트의 eventType이 정확히 매핑되는지
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestConfig.class)
class PaymentEventPublisherIdempotencyTest {

    @Autowired
    private PaymentEventPublisher eventPublisher;

    @Autowired
    private PaymentOutboxRepository outboxRepository;

    @BeforeEach
    void setUp() {
        outboxRepository.deleteAll();
    }

    @Test
    @DisplayName("동일 orderId로 publishPaymentSuccess를 2번 호출하면 outbox에 1건만 저장된다")
    void publishSuccess_duplicateOrderId_onlyOneSaved() {
        PaymentBatchItem item = successItem(1L, 1L, "ORDER_IDEM_001");

        eventPublisher.publishPaymentSuccess(item);
        eventPublisher.publishPaymentSuccess(item); // 두 번째 호출 — 무시되어야 함

        assertThat(outboxRepository.count()).isEqualTo(1L);
        assertThat(outboxRepository.findAll())
            .extracting(PaymentOutbox::getIdempotencyKey)
            .containsExactly("ORDER_IDEM_001");
    }

    @Test
    @DisplayName("동일 orderId로 publishPaymentFailed를 2번 호출해도 1건만 저장된다")
    void publishFailed_duplicateOrderId_onlyOneSaved() {
        PaymentBatchItem item = failedItem(2L, 1L, "ORDER_IDEM_002");

        eventPublisher.publishPaymentFailed(item);
        eventPublisher.publishPaymentFailed(item);

        assertThat(outboxRepository.count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("orderId 없으면 GB+groupBuyId_P+participantId 키로 멱등성 처리된다")
    void publishSuccess_noOrderId_fallbackKeyDeduplication() {
        PaymentBatchItem item = pendingItem(3L, 5L); // orderId = null

        eventPublisher.publishPaymentSuccess(item);
        eventPublisher.publishPaymentSuccess(item);

        assertThat(outboxRepository.count()).isEqualTo(1L);
        assertThat(outboxRepository.findAll())
            .extracting(PaymentOutbox::getIdempotencyKey)
            .containsExactly("GB3_P5"); // buildIdempotencyKey 규칙
    }

    @Test
    @DisplayName("서로 다른 orderId는 각각 독립적으로 저장된다")
    void publish_differentOrderIds_allSaved() {
        PaymentBatchItem item1 = successItem(4L, 1L, "ORDER_A");
        PaymentBatchItem item2 = successItem(4L, 2L, "ORDER_B");
        PaymentBatchItem item3 = successItem(4L, 3L, "ORDER_C");

        eventPublisher.publishPaymentSuccess(item1);
        eventPublisher.publishPaymentSuccess(item2);
        eventPublisher.publishPaymentSuccess(item3);

        assertThat(outboxRepository.count()).isEqualTo(3L);
    }

    @Test
    @DisplayName("publishPaymentSuccess는 PAYMENT_SUCCESS eventType으로 저장된다")
    void publishSuccess_eventTypeIsPaymentSuccess() {
        PaymentBatchItem item = successItem(5L, 1L, "ORDER_TYPE_TEST");

        eventPublisher.publishPaymentSuccess(item);

        List<PaymentOutbox> all = outboxRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getEventType()).isEqualTo(PaymentEventType.PAYMENT_SUCCESS);
    }

    @Test
    @DisplayName("publishPaymentFailed는 PAYMENT_FAILED eventType으로 저장된다")
    void publishFailed_eventTypeIsPaymentFailed() {
        PaymentBatchItem item = failedItem(6L, 1L, "ORDER_FAIL_TYPE_TEST");

        eventPublisher.publishPaymentFailed(item);

        List<PaymentOutbox> all = outboxRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getEventType()).isEqualTo(PaymentEventType.PAYMENT_FAILED);
    }

    @Test
    @DisplayName("Outbox payload에 groupBuyId, participantId, amount가 포함된다")
    void publishSuccess_payloadContainsRequiredFields() {
        PaymentBatchItem item = successItem(7L, 2L, "ORDER_PAYLOAD_TEST");

        eventPublisher.publishPaymentSuccess(item);

        PaymentOutbox outbox = outboxRepository.findAll().get(0);
        assertThat(outbox.getPayload())
            .contains("\"groupBuyId\"")
            .contains("\"participantId\"")
            .contains("\"amount\"")
            .contains("\"status\"");
    }

    // ─── helpers ──────────────────────────────────────────────────────────

    private PaymentBatchItem successItem(Long groupBuyId, Long participantId, String orderId) {
        PaymentBatchItem item = PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(participantId)
            .nickname("테스트유저")
            .billingKey("BILLING_KEY_" + participantId)
            .amount(BigDecimal.valueOf(50000))
            .build();
        item.assignOrderId(orderId);
        item.markSuccess("PK_TEST", null);
        return item;
    }

    private PaymentBatchItem failedItem(Long groupBuyId, Long participantId, String orderId) {
        PaymentBatchItem item = PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(participantId)
            .nickname("실패유저")
            .billingKey("BILLING_KEY_FAIL")
            .amount(BigDecimal.valueOf(50000))
            .build();
        item.assignOrderId(orderId);
        item.markFailed("PG 결제 실패");
        return item;
    }

    private PaymentBatchItem pendingItem(Long groupBuyId, Long participantId) {
        PaymentBatchItem item = PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(participantId)
            .nickname("대기유저")
            .billingKey("BILLING_KEY_PENDING")
            .amount(BigDecimal.valueOf(30000))
            .build();
        // orderId = null (PENDING 상태)
        item.assignOrderId(null);
        item.markSuccess(null, null);
        return item;
    }
}