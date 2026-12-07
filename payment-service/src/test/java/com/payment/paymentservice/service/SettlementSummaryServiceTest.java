package com.payment.paymentservice.service;

import com.payment.common.domain.*;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.ai.SettlementSummaryClient;
import com.payment.paymentservice.repository.SettlementRepository;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SettlementSummaryServiceTest {
    final SettlementRepository repository = mock(SettlementRepository.class);
    final Settlement settlement;
    final String valid = "저녁 모임 정산 안내\n총액: 30000원\n민수: 10000원\n영희: 20000원";

    SettlementSummaryServiceTest() {
        Member host = Member.builder().nickname("정산자").build();
        ReflectionTestUtils.setField(host, "id", 7L);
        settlement = Settlement.builder().title("저녁 모임").totalAmount(new BigDecimal("30000"))
            .host(host).receiverBank(Bank.KAKA).receiverAccountNumber("123456789").build();
        for (String name : new String[]{"민수", "영희"}) {
            SettlementParticipant p = SettlementParticipant.builder().settlement(settlement)
                .nickname(name).kakaoUuid(name).build();
            p.setAmounts(new BigDecimal(name.equals("민수") ? "10000" : "20000"), BigDecimal.ZERO);
            settlement.addParticipant(p);
        }
        when(repository.findByIdWithParticipants(1L)).thenReturn(Optional.of(settlement));
    }

    @Test void retriesWrongParticipantAmountsBeforeReturningVerifiedSummary() {
        AtomicInteger calls = new AtomicInteger();
        SettlementSummaryClient client = facts -> calls.incrementAndGet() == 1
            ? "저녁 모임\n총액: 30000원\n민수: 20000원\n영희: 10000원" : valid;
        var result = new SettlementSummaryService(repository, client, 3).generate(1L, 7L);
        assertThat(result.verified()).isTrue();
        assertThat(result.summary()).isEqualTo(valid);
        assertThat(result.attempts()).isEqualTo(2);
        assertThat(settlement.getNotificationSummary()).isNull();
    }

    @Test void exhaustedApiErrorsReturnNoUnverifiedText() {
        AtomicInteger calls = new AtomicInteger();
        var result = new SettlementSummaryService(repository, facts -> {
            calls.incrementAndGet(); throw new IllegalStateException("API unavailable");
        }, 3).generate(1L, 7L);
        assertThat(result.verified()).isFalse();
        assertThat(result.summary()).isNull();
        assertThat(calls).hasValue(3);
    }

    @Test void substringAmountsAndBlankResponsesAreRejected() {
        var result = new SettlementSummaryService(repository,
            facts -> "저녁 모임\n총액: 130000원\n민수: 110000원\n영희: 120000원", 3).generate(1L, 7L);
        assertThat(result.verified()).isFalse();
        assertThat(new SettlementSummaryService(repository, facts -> "  ", 3)
            .generate(1L, 7L).summary()).isNull();
    }

    @Test void extraContradictoryAmountIsRejectedEvenWhenItMatchesAnotherParticipant() {
        var result = new SettlementSummaryService(repository, facts -> valid + "\n민수: 20000원", 3)
            .generate(1L, 7L);
        assertThat(result.verified()).isFalse();
    }

    @Test void markdownEmphasisDoesNotRejectCorrectSettlementFacts() {
        String response = "# 저녁 모임 정산 안내\n\n**총액: 30,000원**\n\n민수: 10000원\n영희: 20000원";
        var result = new SettlementSummaryService(repository, facts -> response, 3).generate(1L, 7L);
        assertThat(result.verified()).isTrue();
        assertThat(result.attempts()).isEqualTo(1);
    }

    @Test void markdownEmphasisDoesNotHideIncorrectParticipantAmounts() {
        var result = new SettlementSummaryService(repository,
            facts -> "# 저녁 모임\n**총액: 30000원**\n**민수: 20000원**\n**영희: 10000원**", 3)
            .generate(1L, 7L);
        assertThat(result.verified()).isFalse();
    }

    @Test void ownerCanSelectManualTextAndOmitIt() {
        var service = new SettlementSummaryService(repository, facts -> valid, 3);
        service.select(1L, 7L, "직접 입력한 안내문");
        assertThat(settlement.getNotificationSummary()).isEqualTo("직접 입력한 안내문");
        service.select(1L, 7L, " ");
        assertThat(settlement.getNotificationSummary()).isNull();
    }

    @Test void anotherMemberCannotGenerateOrSelect() {
        var service = new SettlementSummaryService(repository, facts -> valid, 3);
        assertThatThrownBy(() -> service.generate(1L, 99L)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> service.select(1L, 99L, "text")).isInstanceOf(CustomException.class);
    }
}
