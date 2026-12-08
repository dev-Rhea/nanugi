package com.payment.paymentservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.payment.common.domain.Settlement;
import com.payment.common.domain.SettlementParticipant;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * CalculationService 단위 테스트.
 * 1/N 분배 로직과 사다리 나머지 배분의 정확성을 검증합니다.
 *
 * 핵심 비즈니스 규칙:
 *  - 총액 ÷ N명 = 기본금액(내림) + 나머지
 *  - 나머지는 사다리 결과 순서대로 1원씩 분배
 *  - 모든 참여자 금액 합산 == 총액 (1원도 유실 없음)
 */
class CalculationServiceTest {

    private CalculationService calculationService;

    @BeforeEach
    void setUp() {
        calculationService = new CalculationService();
    }

    // ─── calculateRemainder ────────────────────────────────────────────────

    @Test
    @DisplayName("10000원 ÷ 3명: 나머지 1원")
    void remainder_10000원_3명() {
        Settlement settlement = settlementOf("10000", 3);

        BigDecimal remainder = calculationService.calculateRemainder(settlement);

        assertThat(remainder).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("9999원 ÷ 3명: 나머지 0원 (균등 분배)")
    void remainder_9999원_3명_나머지없음() {
        Settlement settlement = settlementOf("9999", 3);

        BigDecimal remainder = calculationService.calculateRemainder(settlement);

        assertThat(remainder).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("10001원 ÷ 3명: 나머지 2원")
    void remainder_10001원_3명_나머지2원() {
        Settlement settlement = settlementOf("10001", 3);

        BigDecimal remainder = calculationService.calculateRemainder(settlement);

        assertThat(remainder).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("100원 ÷ 7명: 나머지 2원 (100 = 14×7 + 2)")
    void remainder_100원_7명() {
        Settlement settlement = settlementOf("100", 7);

        BigDecimal remainder = calculationService.calculateRemainder(settlement);

        assertThat(remainder).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("참여자 없으면 나머지 0원")
    void remainder_참여자없음() {
        Settlement settlement = mock(Settlement.class);
        when(settlement.getParticipants()).thenReturn(List.of());
        when(settlement.getTotalAmount()).thenReturn(new BigDecimal("10000"));

        BigDecimal remainder = calculationService.calculateRemainder(settlement);

        assertThat(remainder).isEqualByComparingTo("0");
    }

    // ─── applyLadderResult ─────────────────────────────────────────────────

    @Test
    @DisplayName("10000원 ÷ 3명: 사다리 1순위 uuid_A가 3334원, 나머지는 3333원")
    void applyLadder_나머지1원이_1순위에게_배분() {
        SettlementParticipant pA = participant("uuid_A");
        SettlementParticipant pB = participant("uuid_B");
        SettlementParticipant pC = participant("uuid_C");
        Settlement settlement = settlementOf("10000", pA, pB, pC);

        List<String> ladderOrder = List.of("uuid_A", "uuid_B", "uuid_C");
        calculationService.applyLadderResult(settlement, ladderOrder, BigDecimal.ONE);

        assertThat(pA.getTotalAmount()).isEqualByComparingTo("3334"); // 3333 + 1
        assertThat(pB.getTotalAmount()).isEqualByComparingTo("3333");
        assertThat(pC.getTotalAmount()).isEqualByComparingTo("3333");
    }

    @Test
    @DisplayName("사다리 순서 변경 시 나머지는 새 1순위가 받는다")
    void applyLadder_순서변경시_다른참여자가_나머지를받는다() {
        SettlementParticipant pA = participant("uuid_A");
        SettlementParticipant pB = participant("uuid_B");
        SettlementParticipant pC = participant("uuid_C");
        Settlement settlement = settlementOf("10000", pA, pB, pC);

        // B가 1순위
        List<String> ladderOrder = List.of("uuid_B", "uuid_A", "uuid_C");
        calculationService.applyLadderResult(settlement, ladderOrder, BigDecimal.ONE);

        assertThat(pA.getTotalAmount()).isEqualByComparingTo("3333");
        assertThat(pB.getTotalAmount()).isEqualByComparingTo("3334"); // 나머지 수령
        assertThat(pC.getTotalAmount()).isEqualByComparingTo("3333");
    }

    @Test
    @DisplayName("나머지 0원이면 모든 참여자 금액이 동일하다")
    void applyLadder_나머지없으면_동일금액() {
        SettlementParticipant pA = participant("uuid_A");
        SettlementParticipant pB = participant("uuid_B");
        SettlementParticipant pC = participant("uuid_C");
        Settlement settlement = settlementOf("9999", pA, pB, pC);

        List<String> ladderOrder = List.of("uuid_A", "uuid_B", "uuid_C");
        calculationService.applyLadderResult(settlement, ladderOrder, BigDecimal.ZERO);

        assertThat(pA.getTotalAmount()).isEqualByComparingTo("3333");
        assertThat(pB.getTotalAmount()).isEqualByComparingTo("3333");
        assertThat(pC.getTotalAmount()).isEqualByComparingTo("3333");
    }

    @Test
    @DisplayName("나머지 2원은 1·2순위가 각각 1원씩 더 받는다")
    void applyLadder_나머지2원이_상위2명에게배분() {
        SettlementParticipant pA = participant("uuid_A");
        SettlementParticipant pB = participant("uuid_B");
        SettlementParticipant pC = participant("uuid_C");
        Settlement settlement = settlementOf("10001", pA, pB, pC);

        List<String> ladderOrder = List.of("uuid_A", "uuid_B", "uuid_C");
        // 10001 ÷ 3 = 3333 base, remainder 2
        calculationService.applyLadderResult(settlement, ladderOrder, new BigDecimal("2"));

        assertThat(pA.getTotalAmount()).isEqualByComparingTo("3334");
        assertThat(pB.getTotalAmount()).isEqualByComparingTo("3334");
        assertThat(pC.getTotalAmount()).isEqualByComparingTo("3333");
    }

    @Test
    @DisplayName("모든 참여자 금액 합산이 총액과 정확히 일치한다 (1원 유실 없음)")
    void applyLadder_합산이총액과일치() {
        SettlementParticipant pA = participant("uuid_A");
        SettlementParticipant pB = participant("uuid_B");
        SettlementParticipant pC = participant("uuid_C");
        BigDecimal totalAmount = new BigDecimal("10000");
        Settlement settlement = settlementOf("10000", pA, pB, pC);

        List<String> ladderOrder = List.of("uuid_A", "uuid_B", "uuid_C");
        calculationService.applyLadderResult(settlement, ladderOrder, BigDecimal.ONE);

        BigDecimal sum = pA.getTotalAmount()
            .add(pB.getTotalAmount())
            .add(pC.getTotalAmount());
        assertThat(sum).isEqualByComparingTo(totalAmount);
    }

    @Test
    @DisplayName("7명 분배 시 나머지 2원이 정확히 2명에게만 배분된다")
    void applyLadder_7명_나머지2원() {
        List<SettlementParticipant> parts = List.of(
            participant("u1"), participant("u2"), participant("u3"),
            participant("u4"), participant("u5"), participant("u6"), participant("u7")
        );
        Settlement settlement = settlementOf("100",
            parts.get(0), parts.get(1), parts.get(2),
            parts.get(3), parts.get(4), parts.get(5), parts.get(6));

        List<String> ladderOrder = List.of("u1","u2","u3","u4","u5","u6","u7");
        // 100 ÷ 7 = 14 base, remainder 2
        calculationService.applyLadderResult(settlement, ladderOrder, new BigDecimal("2"));

        // u1, u2 → 15원 (14+1), u3~u7 → 14원
        assertThat(parts.get(0).getTotalAmount()).isEqualByComparingTo("15");
        assertThat(parts.get(1).getTotalAmount()).isEqualByComparingTo("15");
        for (int i = 2; i < 7; i++) {
            assertThat(parts.get(i).getTotalAmount()).isEqualByComparingTo("14");
        }

        // 전체 합산 = 100
        BigDecimal sum = parts.stream()
            .map(SettlementParticipant::getTotalAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("100");
    }

    // ─── helpers ──────────────────────────────────────────────────────────

    private Settlement settlementOf(String amount, int participantCount) {
        Settlement settlement = mock(Settlement.class);
        when(settlement.getTotalAmount()).thenReturn(new BigDecimal(amount));
        List<SettlementParticipant> parts = new java.util.ArrayList<>();
        for (int i = 0; i < participantCount; i++) {
            parts.add(participant("uuid_" + i));
        }
        when(settlement.getParticipants()).thenReturn(parts);
        return settlement;
    }

    private Settlement settlementOf(String amount, SettlementParticipant... participants) {
        Settlement settlement = mock(Settlement.class);
        when(settlement.getTotalAmount()).thenReturn(new BigDecimal(amount));
        when(settlement.getParticipants()).thenReturn(List.of(participants));
        return settlement;
    }

    private SettlementParticipant participant(String uuid) {
        Settlement dummySettlement = mock(Settlement.class);
        return SettlementParticipant.builder()
            .settlement(dummySettlement)
            .kakaoUuid(uuid)
            .nickname("닉네임_" + uuid)
            .build();
    }
}
