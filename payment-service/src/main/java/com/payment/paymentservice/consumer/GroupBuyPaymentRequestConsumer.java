package com.payment.paymentservice.consumer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.GroupBuyParticipant;
import com.payment.common.exception.InvalidEventPayloadException;
import com.payment.paymentservice.dto.request.BatchPaymentRequest;
import com.payment.paymentservice.dto.request.BatchPaymentRequest.ParticipantPaymentInfo;
import com.payment.paymentservice.repository.GroupBuyParticipantRepository;
import com.payment.paymentservice.service.GroupBuyPaymentService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * order-service가 모집 확정 시 발행하는 결제 요청 이벤트를 받아 일괄 결제를 실행한다.
 *
 * <p>같은 이벤트가 다시 전달돼도 안전하다. {@link GroupBuyPaymentService#processBatchPayment}가
 * 공동구매 단위 분산락으로 직렬화되고, 참가자 결제 항목은 (groupBuyId, participantId) 유니크
 * 제약으로 한 번만 적재되며, 이미 완료된 Job은 Spring Batch가 다시 실행하지 않는다.
 *
 * <p>빌링키는 이벤트에 싣지 않는다(브로커에 평문이 남지 않도록). 이벤트의 참가자 ID로
 * 공유 DB의 참가자 빌링키를 읽어 결제한다.
 *
 * <p>메시지를 해석할 수 없거나 필수 값이 빠졌다면 {@link InvalidEventPayloadException}을 던져
 * 재시도 없이 넘긴다. 결제 실행 중 예외는 그대로 전파해 에러 핸들러가 재시도하게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupBuyPaymentRequestConsumer {

    private final GroupBuyPaymentService paymentService;
    private final GroupBuyParticipantRepository participantRepository;
    private final ObjectMapper objectMapper;

    @KafkaListener(
        topics = "${kafka.topic.group-buy-payment-request:group-buy.payment.request}",
        groupId = "payment-service-group",
        containerFactory = "stringKafkaListenerContainerFactory"
    )
    public void handlePaymentRequest(String payload) {
        PaymentRequestMessage message = parse(payload);
        BatchPaymentRequest request = toBatchPaymentRequest(message);

        log.info("Received payment request: groupBuyId={}, participants={}",
            request.groupBuyId(), request.participants().size());

        paymentService.processBatchPayment(request);
    }

    private PaymentRequestMessage parse(String payload) {
        try {
            return objectMapper.readValue(payload, PaymentRequestMessage.class);
        } catch (JsonProcessingException e) {
            throw new InvalidEventPayloadException("결제 요청 이벤트를 해석할 수 없습니다.", e);
        }
    }

    private BatchPaymentRequest toBatchPaymentRequest(PaymentRequestMessage message) {
        if (message.groupBuyId() == null) {
            throw new InvalidEventPayloadException("결제 요청 이벤트에 groupBuyId가 없습니다.");
        }
        if (!StringUtils.hasText(message.productName())) {
            throw invalid(message, "productName이 없습니다.");
        }
        if (message.pricePerPerson() == null || message.pricePerPerson().signum() <= 0) {
            throw invalid(message, "1인당 금액이 0 이하입니다.");
        }
        if (message.participants() == null || message.participants().isEmpty()) {
            throw invalid(message, "참가자가 없습니다.");
        }

        Map<Long, String> billingKeys = participantRepository.findAllByGroupBuy_Id(message.groupBuyId()).stream()
            .filter(p -> StringUtils.hasText(p.getBillingKey()))
            .collect(Collectors.toMap(GroupBuyParticipant::getId, GroupBuyParticipant::getBillingKey));

        List<ParticipantPaymentInfo> participants = message.participants().stream()
            .map(participant -> toParticipantPaymentInfo(message, participant, billingKeys))
            .toList();

        return new BatchPaymentRequest(
            message.groupBuyId(),
            message.productName(),
            message.pricePerPerson(),
            participants
        );
    }

    private ParticipantPaymentInfo toParticipantPaymentInfo(PaymentRequestMessage message,
        ParticipantMessage participant, Map<Long, String> billingKeys) {
        if (participant.participantId() == null) {
            throw invalid(message, "participantId가 없는 참가자가 있습니다.");
        }
        String billingKey = billingKeys.get(participant.participantId());
        if (billingKey == null) {
            throw invalid(message, "빌링키가 등록되지 않은 참가자가 있습니다: participantId=" + participant.participantId());
        }
        String nickname = StringUtils.hasText(participant.nickname())
            ? participant.nickname()
            : "참가자" + participant.participantId();
        return new ParticipantPaymentInfo(participant.participantId(), nickname, billingKey);
    }

    private InvalidEventPayloadException invalid(PaymentRequestMessage message, String reason) {
        return new InvalidEventPayloadException(
            "결제 요청 이벤트가 올바르지 않습니다(groupBuyId=" + message.groupBuyId() + "): " + reason);
    }

    /** order-service의 PaymentRequestEvent와 같은 모양. 발행 시각 등 쓰지 않는 필드는 무시한다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PaymentRequestMessage(
        Long groupBuyId,
        String productName,
        BigDecimal pricePerPerson,
        List<ParticipantMessage> participants
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ParticipantMessage(
        Long participantId,
        String nickname
    ) {}
}
