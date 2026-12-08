package com.payment.paymentservice.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TossPaymentRecoveryTest {
    MockRestServiceServer server;
    TossPaymentGateway gateway;
    final String base="https://api.tosspayments.com";
    final BigDecimal amount=new BigDecimal("10000");
    @BeforeEach void setup() {
        var builder=RestClient.builder(); server=MockRestServiceServer.bindTo(builder).build();
        gateway=new TossPaymentGateway(builder,new ObjectMapper(),"test_sk_placeholder",base);
    }
    String approved() { return "{\"paymentKey\":\"paid-key\",\"orderId\":\"ORDER_STABLE\",\"status\":\"DONE\",\"totalAmount\":10000}"; }
    void notFound() {
        server.expect(requestTo(base+"/v1/payments/orders/ORDER_STABLE")).andExpect(method(HttpMethod.GET))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body("{\"code\":\"NOT_FOUND_PAYMENT\"}"));
    }
    @Test void anAlreadyApprovedOrderIsRecoveredWithoutAnotherCharge() {
        server.expect(requestTo(base+"/v1/payments/orders/ORDER_STABLE")).andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(approved(),MediaType.APPLICATION_JSON));
        var result=gateway.processPayment("billing","issued-customer-key","ORDER_STABLE",amount,"상품");
        assertThat(result.success()).isTrue(); assertThat(result.paymentKey()).isEqualTo("paid-key"); server.verify();
    }
    @Test void retriesUseIssuedCustomerAndStableIdempotencyKey() {
        notFound();
        server.expect(requestTo(base+"/v1/billing/billing")).andExpect(method(HttpMethod.POST))
            .andExpect(header("Idempotency-Key","billing-ORDER_STABLE"))
            .andExpect(jsonPath("$.customerKey").value("issued-customer-key"))
            .andExpect(jsonPath("$.orderId").value("ORDER_STABLE"))
            .andRespond(withSuccess(approved(),MediaType.APPLICATION_JSON));
        assertThat(gateway.processPayment("billing","issued-customer-key","ORDER_STABLE",amount,"상품").success()).isTrue(); server.verify();
    }
    @Test void uncertainChargeIsNotRecordedAsDefinitiveFailureAndCanBeRecovered() {
        notFound();
        server.expect(requestTo(base+"/v1/billing/billing")).andRespond(withServerError());
        server.expect(requestTo(base+"/v1/payments/orders/ORDER_STABLE"))
            .andRespond(withSuccess(approved(),MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> gateway.processPayment("billing","issued-customer-key","ORDER_STABLE",amount,"상품"))
            .isInstanceOf(RuntimeException.class);
        assertThat(gateway.processPayment("billing","issued-customer-key","ORDER_STABLE",amount,"상품").success()).isTrue(); server.verify();
    }
    @Test void unavailableLookupDoesNotCauseABlindCharge() {
        server.expect(requestTo(base+"/v1/payments/orders/ORDER_STABLE")).andRespond(withServerError());
        assertThatThrownBy(() -> gateway.processPayment("billing","issued-customer-key","ORDER_STABLE",amount,"상품"))
            .isInstanceOf(RuntimeException.class); server.verify();
    }
    @Test void issuesBillingKeyUsingAuthorizationAndValidatesCustomer() {
        server.expect(requestTo(base+"/v1/billing/authorizations/issue")).andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.authKey").value("authorization"))
            .andExpect(jsonPath("$.customerKey").value("customer_12345678901234567890"))
            .andRespond(withSuccess("{\"billingKey\":\"issued-billing\",\"customerKey\":\"customer_12345678901234567890\",\"card\":{\"issuerCode\":\"11\",\"number\":\"1234****5678\"}}",MediaType.APPLICATION_JSON));
        var result=gateway.issueBillingKey("authorization","customer_12345678901234567890");
        assertThat(result.billingKey()).isEqualTo("issued-billing");
        assertThat(result.cardNumberMasked()).isEqualTo("1234****5678"); server.verify();
    }
    @Test void emptyLookupResponseDoesNotCauseABlindCharge() {
        server.expect(requestTo(base+"/v1/payments/orders/ORDER_STABLE")).andRespond(withSuccess());
        assertThatThrownBy(() -> gateway.processPayment("billing","customer","ORDER_STABLE",amount,"상품"))
            .isInstanceOf(PaymentUncertainException.class); server.verify();
    }
}
