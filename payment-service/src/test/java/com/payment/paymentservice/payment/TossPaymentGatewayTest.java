package com.payment.paymentservice.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * TossPaymentGateway 단위 테스트.
 *
 * MockRestServiceServer로 토스페이먼츠 API를 모킹하여 검증:
 *  1. 빌링키 결제 성공 응답 → PaymentResult.success
 *  2. 빌링키 결제 실패 응답 (4xx) → PaymentResult.failure + 에러코드
 *  3. 결제 취소 성공 → PaymentResult.success
 *  4. Authorization 헤더가 Basic Auth 형식
 */
class TossPaymentGatewayTest {

    private static final String TEST_SECRET_KEY = "test_sk_abcdefghijklmnopqrst";
    private static final String BASE_URL = "https://api.tosspayments.com";

    private MockRestServiceServer server;
    private TossPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new TossPaymentGateway(builder, new ObjectMapper(), TEST_SECRET_KEY, BASE_URL);
    }

    @Test
    @DisplayName("빌링키 결제 성공: Toss 200 응답 → success, paymentKey, receiptUrl 반환")
    void processPayment_success() {
        // given
        String billingKey = "BILLING_KEY_ABCDE";
        String orderId = "ORDER_001";
        BigDecimal amount = BigDecimal.valueOf(50000);

        String successJson = """
            {
                "paymentKey": "TOSS_PK_12345",
                "orderId": "ORDER_001",
                "status": "DONE",
                "totalAmount": 50000,
                "receipt": { "url": "https://dashboard.tosspayments.com/receipt/ORDER_001" }
            }
            """;

        expectUnknownOrder(orderId);
        server.expect(requestTo(BASE_URL + "/v1/billing/" + billingKey))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", expectedBasicAuth()))
            .andExpect(header("Content-Type", "application/json"))
            .andRespond(withSuccess(successJson, MediaType.APPLICATION_JSON));

        // when
        PaymentGateway.PaymentResult result = gateway.processPayment(billingKey, "issued-customer-key", orderId, amount, "공동구매 상품");

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.paymentKey()).isEqualTo("TOSS_PK_12345");
        assertThat(result.orderId()).isEqualTo(orderId);
        assertThat(result.amount()).isEqualByComparingTo(amount);
        assertThat(result.receiptUrl()).contains("ORDER_001");

        server.verify();
    }

    @Test
    @DisplayName("빌링키 결제 실패 (4xx): Toss 에러 응답 → failure, errorCode 반환")
    void processPayment_tossError_returnsFailure() {
        // given
        String billingKey = "INVALID_BILLING_KEY";
        String orderId = "ORDER_002";

        String errorJson = """
            {
                "code": "INVALID_BILLING_KEY",
                "message": "빌링키가 유효하지 않습니다."
            }
            """;

        expectUnknownOrder(orderId);
        server.expect(requestTo(BASE_URL + "/v1/billing/" + billingKey))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorJson));

        // when
        PaymentGateway.PaymentResult result = gateway.processPayment(billingKey, "issued-customer-key", orderId, BigDecimal.valueOf(10000), "테스트");

        // then
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_BILLING_KEY");
        assertThat(result.errorMessage()).contains("빌링키");

        server.verify();
    }

    @Test
    @DisplayName("결제 취소 성공: Toss 200 응답 → success, paymentKey 반환")
    void cancelPayment_success() {
        // given
        String paymentKey = "TOSS_PK_12345";
        String cancelResponseJson = """
            {
                "paymentKey": "TOSS_PK_12345",
                "orderId": "ORDER_001",
                "status": "CANCELED",
                "totalAmount": 50000,
                "receipt": null
            }
            """;

        server.expect(requestTo(BASE_URL + "/v1/payments/" + paymentKey + "/cancel"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", expectedBasicAuth()))
            .andRespond(withSuccess(cancelResponseJson, MediaType.APPLICATION_JSON));

        // when
        PaymentGateway.PaymentResult result = gateway.cancelPayment(paymentKey, "고객 요청 취소");

        // then
        assertThat(result.success()).isTrue();
        assertThat(result.paymentKey()).isEqualTo(paymentKey);

        server.verify();
    }

    @Test
    @DisplayName("결제 취소 실패 (4xx): Toss 에러 응답 → failure")
    void cancelPayment_tossError_returnsFailure() {
        // given
        String paymentKey = "ALREADY_CANCELED_KEY";
        String errorJson = """
            {
                "code": "ALREADY_CANCELED_PAYMENT",
                "message": "이미 취소된 결제입니다."
            }
            """;

        server.expect(requestTo(BASE_URL + "/v1/payments/" + paymentKey + "/cancel"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorJson));

        // when
        PaymentGateway.PaymentResult result = gateway.cancelPayment(paymentKey, "취소 재시도");

        // then
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("ALREADY_CANCELED_PAYMENT");

        server.verify();
    }

    @Test
    @DisplayName("Authorization 헤더는 'Basic {Base64(secretKey:)}' 형식이어야 한다")
    void processPayment_authorizationHeader_isBasicAuthFormat() {
        // given
        String expectedAuth = expectedBasicAuth();

        expectUnknownOrder("ORD");
        server.expect(requestTo(BASE_URL + "/v1/billing/ANY_KEY"))
            .andExpect(header("Authorization", expectedAuth))
            .andRespond(withSuccess(
                """
                {"paymentKey":"PK","orderId":"ORD","status":"DONE","totalAmount":1000,"receipt":null}
                """,
                MediaType.APPLICATION_JSON));

        // when
        gateway.processPayment("ANY_KEY", "issued-customer-key", "ORD", BigDecimal.valueOf(1000), "테스트");

        // then: authorization 헤더 검증은 위 expect에서 이미 수행
        server.verify();
    }

    private void expectUnknownOrder(String orderId) {
        server.expect(requestTo(BASE_URL + "/v1/payments/orders/" + orderId))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"NOT_FOUND_PAYMENT\"}"));
    }

    private String expectedBasicAuth() {
        String encoded = Base64.getEncoder()
            .encodeToString((TEST_SECRET_KEY + ":").getBytes(StandardCharsets.UTF_8));
        return "Basic " + encoded;
    }
}
