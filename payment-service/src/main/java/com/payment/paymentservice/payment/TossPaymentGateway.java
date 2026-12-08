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
        @org.springframework.beans.factory.annotation.Qualifier("tossRestClientBuilder") RestClient.Builder restClientBuilder,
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
        return processPayment(billingKey, null, orderId, amount, orderName);
    }

    @Override
    public PaymentResult processPayment(String billingKey, String customerKey, String orderId, BigDecimal amount, String orderName) {
        if (customerKey == null || customerKey.isBlank())
            return PaymentResult.failure(orderId, "CUSTOMER_KEY_REQUIRED", "빌링키 발급 때의 customerKey가 필요합니다");
        var known = lookup(orderId);
        if (known != null) return approvedResult(known, orderId, amount);
        try {
            var response = restClient.post().uri("/v1/billing/{key}", billingKey)
                .header("Idempotency-Key", "billing-" + orderId)
                .body(Map.of("customerKey", customerKey, "amount", amount.longValueExact(), "orderId", orderId, "orderName", orderName))
                .retrieve().body(TossPaymentResponse.class);
            return approvedResult(response, orderId, amount);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            if (e.getStatusCode().is5xxServerError() || e.getStatusCode().value() == 408 || e.getStatusCode().value() == 429)
                throw new PaymentUncertainException();
            String code = errorCode(e);
            if ("DUPLICATED_ORDER_ID".equals(code)) {
                var recovered = lookup(orderId);
                if (recovered != null) return approvedResult(recovered, orderId, amount);
                throw new PaymentUncertainException();
            }
            return PaymentResult.failure(orderId, code, "빌링키 결제가 거절되었습니다");
        } catch (PaymentUncertainException e) { throw e; }
        catch (Exception e) { throw new PaymentUncertainException(); }
    }

    private TossPaymentResponse lookup(String orderId) {
        try {
            var response = restClient.get().uri("/v1/payments/orders/{id}", orderId).retrieve().body(TossPaymentResponse.class);
            if (response == null) throw new PaymentUncertainException();
            return response;
        } catch (org.springframework.web.client.RestClientResponseException e) {
            if (e.getStatusCode().value() == 404 && "NOT_FOUND_PAYMENT".equals(errorCode(e))) return null;
            throw new PaymentUncertainException();
        } catch (Exception e) { throw new PaymentUncertainException(); }
    }

    private String errorCode(org.springframework.web.client.RestClientResponseException error) {
        try { return objectMapper.readTree(error.getResponseBodyAsString()).path("code").asText("PG_ERROR"); }
        catch (Exception ignored) { return "PG_ERROR"; }
    }

    private PaymentResult approvedResult(TossPaymentResponse response, String orderId, BigDecimal amount) {
        if (response == null || !orderId.equals(response.orderId()) || response.totalAmount() == null
            || amount.compareTo(BigDecimal.valueOf(response.totalAmount())) != 0)
            throw new PaymentUncertainException();
        if ("CANCELED".equals(response.status()) || "PARTIAL_CANCELED".equals(response.status()))
            return PaymentResult.failure(orderId, "PAYMENT_ALREADY_CANCELED", "취소된 주문은 자동으로 다시 승인하지 않습니다");
        if (!"DONE".equals(response.status()) || response.paymentKey() == null) throw new PaymentUncertainException();
        return PaymentResult.success(response.paymentKey(), orderId, amount, response.receipt() == null ? null : response.receipt().url());
    }

    @Override
    public com.payment.common.dto.BillingRegistrationResult issueBillingKey(String authKey, String customerKey) {
        try {
            var response = restClient.post().uri("/v1/billing/authorizations/issue")
                .body(Map.of("authKey", authKey, "customerKey", customerKey)).retrieve().body(BillingResponse.class);
            if (response == null || response.billingKey() == null || response.billingKey().isBlank()
                || !customerKey.equals(response.customerKey())) throw new IllegalStateException();
            String company = response.card() == null ? response.cardCompany() : response.card().issuerCode();
            String number = response.card() == null ? response.cardNumber() : response.card().number();
            // 공급자 형식이 바뀌어도 원문 카드 번호를 외부에 반환하지 않는다.
            String masked = number == null ? null : number.contains("*") ? number : "****";
            return new com.payment.common.dto.BillingRegistrationResult(response.billingKey(), customerKey, company, masked);
        } catch (Exception e) {
            throw new com.payment.common.exception.CustomException(com.payment.common.exception.CustomErrorCode.INVALID_REQUEST, "빌링키 발급에 실패했습니다. 인증을 다시 진행해 주세요");
        }
    }
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record BillingResponse(String billingKey,String customerKey,String cardCompany,String cardNumber,BillingCard card) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record BillingCard(String issuerCode,String number) {}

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
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record TossPaymentResponse(String paymentKey, String orderId, String status,
                               Long totalAmount, Receipt receipt) {}

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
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
