package com.payment.paymentservice.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 토스페이먼츠 PG 연동 구현체 (production 프로필)
 *
 * <p>테스트 시: spring.profiles.active=production + toss.payment.secret-key=test_sk_...
 * <p>실서비스: toss.payment.secret-key=live_sk_...
 *
 * <p>빌링키 결제 API: POST /v1/billing/{billingKey}
 * <p>결제 취소 API:   POST /v1/payments/{paymentKey}/cancel
 *
 * @see <a href="https://docs.tosspayments.com/reference#빌링">토스페이먼츠 빌링 API 문서</a>
 */
@Slf4j
@Component
@Profile("production")
public class TossPaymentGateway implements PaymentGateway {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public TossPaymentGateway(
        RestClient.Builder restClientBuilder,
        ObjectMapper objectMapper,
        @Value("${toss.payment.secret-key}") String secretKey,
        @Value("${toss.payment.base-url:https://api.tosspayments.com}") String baseUrl
    ) {
        String encodedKey = Base64.getEncoder()
            .encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));

        this.restClient = restClientBuilder
            .baseUrl(baseUrl)
            .defaultHeader("Authorization", "Basic " + encodedKey)
            .defaultHeader("Content-Type", "application/json")
            .build();
        this.objectMapper = objectMapper;
    }

    @Override
    public PaymentResult processPayment(String billingKey, String orderId, BigDecimal amount, String orderName) {
        log.info("토스페이먼츠 빌링키 결제 요청: orderId={}, amount={}", orderId, amount);

        // customerKey는 빌링키 발급 시 사용한 값과 동일해야 합니다.
        // 실서비스에서는 빌링키와 함께 customerKey를 저장 후 조회해야 합니다.
        // TODO: 빌링키 저장소에서 customerKey 조회로 교체
        Map<String, Object> requestBody = Map.of(
            "customerKey", orderId,
            "amount", amount.longValue(),
            "orderId", orderId,
            "orderName", orderName
        );

        try {
            TossPaymentResponse response = restClient.post()
                .uri("/v1/billing/" + billingKey)
                .body(requestBody)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    TossErrorResponse error = objectMapper.readValue(
                        res.getBody(), TossErrorResponse.class);
                    log.warn("토스페이먼츠 결제 실패: orderId={}, code={}, message={}",
                        orderId, error.code(), error.message());
                    throw new TossPaymentException(error.code(), error.message());
                })
                .body(TossPaymentResponse.class);

            if (response == null) {
                return PaymentResult.failure(orderId, "EMPTY_RESPONSE", "토스페이먼츠 응답이 비어있습니다");
            }

            String receiptUrl = response.receipt() != null ? response.receipt().url() : null;
            log.info("토스페이먼츠 결제 성공: orderId={}, paymentKey={}", orderId, response.paymentKey());
            return PaymentResult.success(response.paymentKey(), orderId, amount, receiptUrl);

        } catch (TossPaymentException e) {
            return PaymentResult.failure(orderId, e.code, e.getMessage());
        } catch (Exception e) {
            log.error("토스페이먼츠 결제 오류: orderId={}, error={}", orderId, e.getMessage());
            return PaymentResult.failure(orderId, "INTERNAL_ERROR", e.getMessage());
        }
    }

    @Override
    public PaymentResult cancelPayment(String paymentKey, String cancelReason) {
        log.info("토스페이먼츠 결제 취소 요청: paymentKey={}", paymentKey);

        Map<String, Object> requestBody = Map.of("cancelReason", cancelReason);

        try {
            TossPaymentResponse response = restClient.post()
                .uri("/v1/payments/" + paymentKey + "/cancel")
                .body(requestBody)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    TossErrorResponse error = objectMapper.readValue(
                        res.getBody(), TossErrorResponse.class);
                    log.warn("토스페이먼츠 취소 실패: paymentKey={}, code={}", paymentKey, error.code());
                    throw new TossPaymentException(error.code(), error.message());
                })
                .body(TossPaymentResponse.class);

            log.info("토스페이먼츠 취소 성공: paymentKey={}", paymentKey);
            return PaymentResult.success(paymentKey, null, null, null);

        } catch (TossPaymentException e) {
            return PaymentResult.failure(null, e.code, e.getMessage());
        } catch (Exception e) {
            log.error("토스페이먼츠 취소 오류: paymentKey={}, error={}", paymentKey, e.getMessage());
            return PaymentResult.failure(null, "INTERNAL_ERROR", e.getMessage());
        }
    }

    // Toss API 응답 타입
    record TossPaymentResponse(String paymentKey, String orderId, String status,
                               Long totalAmount, Receipt receipt) {}

    record Receipt(String url) {}

    record TossErrorResponse(String code, String message) {}

    static class TossPaymentException extends RuntimeException {
        private final String code;

        TossPaymentException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
