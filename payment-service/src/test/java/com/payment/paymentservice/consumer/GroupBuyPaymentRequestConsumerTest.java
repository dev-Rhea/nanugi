package com.payment.paymentservice.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payment.common.domain.GroupBuyParticipant;
import com.payment.common.exception.InvalidEventPayloadException;
import com.payment.paymentservice.dto.request.BatchPaymentRequest;
import com.payment.paymentservice.dto.request.BatchPaymentRequest.ParticipantPaymentInfo;
import com.payment.paymentservice.repository.GroupBuyParticipantRepository;
import com.payment.paymentservice.service.GroupBuyPaymentService;
import java.util.List;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * order-service가 모집 확정 시 발행하는 group-buy.payment.request 를 받아
 * 일괄 결제를 실행하는지 검증한다. 이전에는 이 토픽을 구독하는 쪽이 없어
 * 확정 → 결제 → PAID 흐름이 이어지지 않았다.
 */
@ExtendWith(MockitoExtension.class)
class GroupBuyPaymentRequestConsumerTest {

    @Mock
    private GroupBuyPaymentService paymentService;

    @Mock
    private GroupBuyParticipantRepository participantRepository;

    private GroupBuyPaymentRequestConsumer consumer;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        consumer = new GroupBuyPaymentRequestConsumer(paymentService, participantRepository, objectMapper);
        List<GroupBuyParticipant> registered = List.of(participant(1L, "bk_1"), participant(2L, "bk_2"));
        org.mockito.Mockito.lenient().when(participantRepository.findAllByGroupBuy_Id(7L)).thenReturn(registered);
    }

    private static GroupBuyParticipant participant(Long id, String billingKey) {
        GroupBuyParticipant participant = mock(GroupBuyParticipant.class);
        org.mockito.Mockito.lenient().when(participant.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(participant.getBillingKey()).thenReturn(billingKey);
        return participant;
    }

    @Test
    void 결제_요청_이벤트를_일괄_결제_요청으로_변환해_실행한다() {
        String payload = """
            {
              "groupBuyId": 7,
              "productName": "생수 2L 12병",
              "pricePerPerson": 4500,
              "participants": [
                {"participantId": 1, "kakaoUuid": "u1", "nickname": "철수"},
                {"participantId": 2, "kakaoUuid": "u2", "nickname": "영희"}
              ],
              "timestamp": "2026-11-22T10:00:00"
            }
            """;

        consumer.handlePaymentRequest(payload);

        ArgumentCaptor<BatchPaymentRequest> captor = ArgumentCaptor.forClass(BatchPaymentRequest.class);
        verify(paymentService).processBatchPayment(captor.capture());
        BatchPaymentRequest request = captor.getValue();

        assertThat(request.groupBuyId()).isEqualTo(7L);
        assertThat(request.productName()).isEqualTo("생수 2L 12병");
        assertThat(request.pricePerPerson()).isEqualByComparingTo(new BigDecimal("4500"));
        assertThat(request.participants())
            .extracting(ParticipantPaymentInfo::participantId, ParticipantPaymentInfo::nickname,
                ParticipantPaymentInfo::billingKey)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple(1L, "철수", "bk_1"),
                org.assertj.core.groups.Tuple.tuple(2L, "영희", "bk_2"));
    }

    @Test
    void 날짜가_배열_형식이어도_처리한다() {
        // Spring Kafka JsonSerializer 설정에 따라 LocalDateTime 이 배열로 직렬화될 수 있다.
        String payload = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 1000,
             "participants": [{"participantId": 1, "nickname": "a"}],
             "timestamp": [2026, 11, 22, 10, 0, 0]}
            """;

        consumer.handlePaymentRequest(payload);

        verify(paymentService).processBatchPayment(any());
    }

    @Test
    void JSON이_아니면_재시도하지_않는_예외를_던지고_결제하지_않는다() {
        assertThatThrownBy(() -> consumer.handlePaymentRequest("not-json"))
            .isInstanceOf(InvalidEventPayloadException.class);

        verify(paymentService, never()).processBatchPayment(any());
    }

    @Test
    void DB에_빌링키가_없는_참가자가_있으면_결제하지_않는다() {
        List<GroupBuyParticipant> oneMissing = List.of(participant(1L, "bk_1"), participant(2L, null));
        when(participantRepository.findAllByGroupBuy_Id(7L)).thenReturn(oneMissing);
        String payload = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 1000,
             "participants": [
               {"participantId": 1, "nickname": "a"},
               {"participantId": 2, "nickname": "b"}
             ]}
            """;

        assertThatThrownBy(() -> consumer.handlePaymentRequest(payload))
            .isInstanceOf(InvalidEventPayloadException.class)
            .hasMessageContaining("participantId=2");

        verify(paymentService, never()).processBatchPayment(any());
    }

    @Test
    void 참가자가_없거나_금액이_0_이하면_결제하지_않는다() {
        String noParticipants = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 1000, "participants": []}
            """;
        String zeroPrice = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 0,
             "participants": [{"participantId": 1, "nickname": "a"}]}
            """;

        assertThatThrownBy(() -> consumer.handlePaymentRequest(noParticipants))
            .isInstanceOf(InvalidEventPayloadException.class);
        assertThatThrownBy(() -> consumer.handlePaymentRequest(zeroPrice))
            .isInstanceOf(InvalidEventPayloadException.class);

        verify(paymentService, never()).processBatchPayment(any());
    }

    @Test
    void 이벤트에_빌링키가_실려_와도_무시하고_DB_값을_쓴다() {
        // 빌링키를 싣던 이전 버전의 order-service가 보낸 메시지
        String payload = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 1000,
             "participants": [{"participantId": 1, "nickname": "a", "billingKey": "stale"}]}
            """;

        consumer.handlePaymentRequest(payload);

        ArgumentCaptor<BatchPaymentRequest> captor = ArgumentCaptor.forClass(BatchPaymentRequest.class);
        verify(paymentService).processBatchPayment(captor.capture());
        assertThat(captor.getValue().participants().getFirst().billingKey()).isEqualTo("bk_1");
    }

    @Test
    void 결제_실행_중_예외는_그대로_전파해_재시도되게_한다() {
        String payload = """
            {"groupBuyId": 7, "productName": "p", "pricePerPerson": 1000,
             "participants": [{"participantId": 1, "nickname": "a"}]}
            """;
        org.mockito.Mockito.doThrow(new IllegalStateException("lock busy"))
            .when(paymentService).processBatchPayment(any());

        assertThatThrownBy(() -> consumer.handlePaymentRequest(payload))
            .isInstanceOf(IllegalStateException.class);
    }
}
