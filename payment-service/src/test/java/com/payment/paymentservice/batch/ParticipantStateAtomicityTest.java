package com.payment.paymentservice.batch;

import com.payment.common.domain.*;
import com.payment.paymentservice.config.TestConfig;
import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.repository.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest @ActiveProfiles("test") @Import(TestConfig.class)
class ParticipantStateAtomicityTest {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired ParticipantPaymentWriter writer;
    @Autowired GroupBuyParticipantRepository participants;
    @MockitoSpyBean PaymentOutboxRepository outboxes;
    @MockitoSpyBean PaymentEventOutboxRepository completionEvents;

    @Test void successfulBatchUpdatesParticipantPaymentDetails() {
        var item = fixture("paid");
        item.assignOrderId("ORDER_PAID"); item.markSuccess("payment-key", "https://receipt.example");
        tx.executeWithoutResult(status -> writer.write(new Chunk<>(List.of(item))));
        var participant = participants.findById(item.getParticipantId()).orElseThrow();
        assertThat(participant.getPaymentStatus()).isEqualTo(GroupBuyParticipant.ParticipantPaymentStatus.PAID);
        assertThat(participant.getPaymentAmount()).isEqualByComparingTo("10000");
        assertThat(participant.getPaymentKey()).isEqualTo("payment-key");
        assertThat(participant.getReceiptUrl()).isEqualTo("https://receipt.example");
        assertThat(completionEvents.findByGroupBuyId(item.getGroupBuyId())).hasSize(1);
        assertThat(completionEvents.findByGroupBuyId(item.getGroupBuyId()).getFirst().getPayload())
            .contains("\"groupBuyId\":" + item.getGroupBuyId());
    }

    @Test void outboxFailureRollsBackParticipantStatusToo() {
        var item = fixture("rollback"); item.markSuccess("payment-key", null);
        doThrow(new IllegalStateException("outbox unavailable")).when(outboxes).save(any());
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> writer.write(new Chunk<>(List.of(item)))))
            .isInstanceOf(RuntimeException.class);
        assertThat(participants.findById(item.getParticipantId()).orElseThrow().getPaymentStatus())
            .isEqualTo(GroupBuyParticipant.ParticipantPaymentStatus.PAYMENT_RESERVED);
    }

    @Test void aggregateOutboxFailureRollsBackTheFinalChunk() {
        var item=fixture("aggregate-rollback"); item.markSuccess("approved-key",null);
        doThrow(new IllegalStateException("aggregate outbox unavailable")).when(completionEvents).save(any());
        assertThatThrownBy(()->tx.executeWithoutResult(status->writer.write(new Chunk<>(List.of(item))))).isInstanceOf(RuntimeException.class);
        assertThat(participants.findById(item.getParticipantId()).orElseThrow().getPaymentStatus())
            .isEqualTo(GroupBuyParticipant.ParticipantPaymentStatus.PAYMENT_RESERVED);
        assertThat(completionEvents.findByGroupBuyId(item.getGroupBuyId())).isEmpty();
    }

    PaymentBatchItem fixture(String suffix) {
        return tx.execute(status -> {
            var host=Member.builder().name("host").kakaoId("batch-state-"+suffix).build(); em.persist(host);
            var group=GroupBuy.builder().host(host).productName("식사").productPrice(new BigDecimal("10000"))
                .minParticipants(1).maxParticipants(3).recruitmentDeadline(LocalDateTime.now().plusDays(1)).build();
            group.updateStatus(GroupBuyStatus.CONFIRMED); em.persist(group);
            var participant=GroupBuyParticipant.builder().groupBuy(group).nickname("참가자").kakaoUuid("uuid-"+suffix).build();
            participant.registerBillingKey("billing", "card", "1234****"); em.persist(participant); em.flush();
            return PaymentBatchItem.builder().groupBuyId(group.getId()).participantId(participant.getId())
                .nickname("참가자").billingKey("billing").productName("식사").amount(new BigDecimal("10000")).build();
        });
    }
}
