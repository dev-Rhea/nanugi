package com.payment.paymentservice.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.payment.paymentservice.config.TestConfig;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.PaymentBatchItemStatus;
import com.payment.paymentservice.repository.PaymentBatchItemRepository;
import com.payment.paymentservice.repository.PaymentOutboxRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 검증 대상: "결제-정산 트랜잭션 원자성 — payment_batch_items + payment_outbox 동일 트랜잭션"
 *
 * ParticipantPaymentWriter.write() 내부의 batchItemRepository.save()와
 * PaymentEventPublisher.publishPaymentSuccess()→outboxRepository.save()가
 * 동일 트랜잭션 내에서 원자적으로 처리되는지 검증합니다.
 *
 * Spring Batch의 청크 트랜잭션은 TransactionTemplate으로 시뮬레이션합니다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestConfig.class)
class OutboxAtomicityTest {

    @Autowired
    private ParticipantPaymentWriter writer;

    @Autowired
    private PaymentBatchItemRepository batchItemRepository;

    @MockitoSpyBean
    private PaymentOutboxRepository outboxRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.payment.paymentservice.repository.GroupBuyParticipantRepository sharedParticipants;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.when(sharedParticipants.findByIdAndGroupBuy_Id(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong()))
            .thenAnswer(call -> java.util.Optional.of(com.payment.common.domain.GroupBuyParticipant.builder()
                .nickname("participant").kakaoUuid("uuid").build()));
        outboxRepository.deleteAll();
        batchItemRepository.deleteAll();
    }

    @Test
    @DisplayName("결제 성공 시 payment_batch_items와 payment_outbox가 동시에 저장")
    void write_success_bothTablesHaveRecords() {
        // given
        PaymentBatchItem successItem = successItem(1L);

        // when: TransactionTemplate으로 Spring Batch 청크 트랜잭션 시뮬레이션
        transactionTemplate.executeWithoutResult(status ->
            invokeWriter(writer, successItem)
        );

        // then: 두 테이블 모두 1건 저장
        assertThat(batchItemRepository.findByGroupBuyId(1L)).hasSize(1);
        assertThat(outboxRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("payment_outbox 저장 실패 시 payment_batch_items도 함께 롤백")
    void write_outboxSaveFails_paymentItemAlsoRolledBack() {
        // given: outboxRepository.save() 호출 시 강제 예외
        doThrow(new RuntimeException("outbox save failed — simulated Kafka infra error"))
            .when(outboxRepository).save(any());

        PaymentBatchItem successItem = successItem(2L);

        // when: 트랜잭션 내에서 실행 → outbox save 실패로 RuntimeException 전파
        assertThatThrownBy(() ->
            transactionTemplate.executeWithoutResult(status ->
                invokeWriter(writer, successItem)
            )
        ).hasMessageContaining("outbox save failed");

        // then: payment_batch_items도 롤백 — 두 테이블 모두 빈 상태
        assertThat(batchItemRepository.findByGroupBuyId(2L))
            .as("Outbox 실패로 청크 트랜잭션 전체가 롤백되어 결제 항목도 없어야 합니다")
            .isEmpty();
    }

    @Test
    @DisplayName("결제 실패(FAILED) 항목도 outbox에 저장 — 알림 이벤트 발행을 위해")
    void write_failedItem_alsoSavesOutboxEvent() {
        // given: billingKey가 FAIL로 시작하면 MockPaymentGateway가 실패 처리
        PaymentBatchItem failedItem = failedItem(3L);

        // when
        transactionTemplate.executeWithoutResult(status ->
            invokeWriter(writer, failedItem)
        );

        // then: payment_batch_items에 FAILED 상태로 저장, outbox에도 PAYMENT_FAILED 이벤트 저장
        List<PaymentBatchItem> items = batchItemRepository.findByGroupBuyId(3L);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getStatus()).isEqualTo(PaymentBatchItemStatus.FAILED);
        assertThat(outboxRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("청크 내 여러 항목 처리 시 모두 원자적으로 저장")
    void write_multipleItems_allPersistedAtomically() {
        // given
        PaymentBatchItem item1 = successItem(4L, 1L);
        PaymentBatchItem item2 = successItem(4L, 2L);
        PaymentBatchItem item3 = successItem(4L, 3L);

        // when
        transactionTemplate.executeWithoutResult(status ->
            invokeWriter(writer, item1, item2, item3)
        );

        // then: 3건 모두 저장
        assertThat(batchItemRepository.findByGroupBuyId(4L)).hasSize(3);
        assertThat(outboxRepository.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("청크 중간 실패 시 청크 전체 롤백 (부분 저장 없음)")
    void write_failsOnThirdItem_entireChunkRolledBack() {
        // given: 3번째 outbox.save() 호출 시 예외
        AtomicCountingAnswer<RuntimeException> countingAnswer =
            new AtomicCountingAnswer<>(3, new RuntimeException("3번째 항목 처리 중 오류"));
        org.mockito.Mockito.doAnswer(countingAnswer).when(outboxRepository).save(any());

        PaymentBatchItem item1 = successItem(5L, 1L);
        PaymentBatchItem item2 = successItem(5L, 2L);
        PaymentBatchItem item3 = successItem(5L, 3L);

        // when
        assertThatThrownBy(() ->
            transactionTemplate.executeWithoutResult(status ->
                invokeWriter(writer, item1, item2, item3)
            )
        );

        // then: 청크 트랜잭션 전체 롤백 → 1, 2번 항목도 저장되지 않아야 함
        assertThat(batchItemRepository.findByGroupBuyId(5L))
            .as("청크 내 부분 저장 없음 — 전체 롤백")
            .isEmpty();
    }

    // ─── helpers ─────────────────────────────────────────────────────────

    private static PaymentBatchItem successItem(Long groupBuyId) {
        return successItem(groupBuyId, 1L);
    }

    private static PaymentBatchItem successItem(Long groupBuyId, Long participantId) {
        PaymentBatchItem item = PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(participantId)
            .nickname("테스트유저" + participantId)
            .billingKey("BILLING_KEY_" + participantId)
            .amount(BigDecimal.valueOf(50000))
            .build();
        item.assignOrderId("ORDER_" + groupBuyId + "_" + participantId);
        item.markSuccess("PK_TEST_" + participantId, null);
        return item;
    }

    private static PaymentBatchItem failedItem(Long groupBuyId) {
        PaymentBatchItem item = PaymentBatchItem.builder()
            .groupBuyId(groupBuyId)
            .participantId(1L)
            .nickname("실패유저")
            .billingKey("BILLING_KEY_FAIL")
            .amount(BigDecimal.valueOf(50000))
            .build();
        item.assignOrderId("ORDER_FAIL_" + groupBuyId);
        item.markFailed("MOCK_ERROR: 결제 실패");
        return item;
    }

    @SafeVarargs
    private static void invokeWriter(ParticipantPaymentWriter writer, PaymentBatchItem... items) {
        try {
            writer.write(new Chunk<>(List.of(items)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * N번째 호출에서만 예외를 던지는 Mockito Answer 헬퍼.
     * 청크 중간 실패 시나리오 시뮬레이션에 사용합니다.
     */
    static class AtomicCountingAnswer<T extends Throwable> implements org.mockito.stubbing.Answer<Object> {
        private final int failOnCallNumber;
        private final T throwable;
        private final java.util.concurrent.atomic.AtomicInteger callCount = new java.util.concurrent.atomic.AtomicInteger(0);

        AtomicCountingAnswer(int failOnCallNumber, T throwable) {
            this.failOnCallNumber = failOnCallNumber;
            this.throwable = throwable;
        }

        @Override
        public Object answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
            if (callCount.incrementAndGet() == failOnCallNumber) {
                throw throwable;
            }
            return invocation.callRealMethod();
        }
    }
}
