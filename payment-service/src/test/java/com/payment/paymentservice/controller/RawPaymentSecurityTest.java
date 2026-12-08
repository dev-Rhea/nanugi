package com.payment.paymentservice.controller;

import com.payment.paymentservice.config.SecurityConfig;
import com.payment.paymentservice.service.GroupBuyPaymentService;
import com.payment.paymentservice.security.*;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(RawPaymentSecurityTest.Config.class)
@WebAppConfiguration
class RawPaymentSecurityTest {
    static final String SECRET = "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1zaG91bGQtYmUtbG9uZy1lbm91Z2g=";
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthenticationFilter.class, PaymentController.class})
    static class Config {
        @Bean JwtProvider jwtProvider() { return new JwtProvider(SECRET); }
        @Bean GroupBuyPaymentService payments() { return mock(GroupBuyPaymentService.class); }
    }

    @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void regularUsersCannotExecuteRawPaymentsOrRefundKnownKeys() throws Exception {
        for(String endpoint : java.util.List.of("process","batch","refund")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/payments/"+endpoint)
                .header("Authorization","Bearer "+token("USER")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        }
        verifyNoInteractions(context.getBean(GroupBuyPaymentService.class));
    }
    @Test void administratorCanInvokeRawPaymentExecution() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/payments/process")
            .header("Authorization","Bearer "+token("ADMIN")).contentType("application/json")
            .content("{\"billingKey\":\"test\",\"customerKey\":\"customer\",\"orderId\":\"ORDER_STABLE\",\"amount\":10000,\"orderName\":\"상품\"}"))
            .andExpect(status().isOk());
        verify(context.getBean(GroupBuyPaymentService.class)).processPayment(org.mockito.ArgumentMatchers.any());
    }

    private String token(String role) {
        var builder = Jwts.builder().subject("7").expiration(new Date(System.currentTimeMillis() + 60000));
        if (role != null) builder.claim("role", role);
        return builder.signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
    }
}
