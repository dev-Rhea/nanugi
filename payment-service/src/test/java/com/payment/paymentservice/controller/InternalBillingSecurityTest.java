package com.payment.paymentservice.controller;

import com.payment.paymentservice.config.SecurityConfig;
import com.payment.paymentservice.payment.PaymentGateway;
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

@SpringJUnitConfig(InternalBillingSecurityTest.Config.class)
@WebAppConfiguration
class InternalBillingSecurityTest {
    static final String SECRET = "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1zaG91bGQtYmUtbG9uZy1lbm91Z2g=";
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthenticationFilter.class, InternalBillingController.class, com.payment.common.exception.GlobalExceptionHandler.class})
    static class Config {
        @Bean JwtProvider jwtProvider() { return new JwtProvider(SECRET); }
        @Bean PaymentGateway gateway() { return mock(PaymentGateway.class); }
        @Bean static org.springframework.context.support.PropertySourcesPlaceholderConfigurer properties() {
            var config=new org.springframework.context.support.PropertySourcesPlaceholderConfigurer();
            var properties=new java.util.Properties(); properties.setProperty("internal.service-key","internal-test-key");
            config.setProperties(properties); return config;
        }
    }

    @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void internalKeyIsRequiredAndInputsAreValidated() throws Exception {
        var builder=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/internal/billing-keys/issue")
            .contentType("application/json").content("{\"authKey\":\"auth\",\"customerKey\":\"customer_12345678901234567890\"}");
        mvc.perform(builder).andExpect(status().isForbidden());
        mvc.perform(builder.header("X-Internal-Service-Key","wrong")).andExpect(status().isForbidden());
        mvc.perform(builder.headers(headers -> headers.set("X-Internal-Service-Key","internal-test-key"))).andExpect(status().isOk());
        verify(context.getBean(PaymentGateway.class)).issueBillingKey("auth","customer_12345678901234567890");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/internal/billing-keys/issue")
            .header("X-Internal-Service-Key","internal-test-key").contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
    }

    private String token(String role) {
        var builder = Jwts.builder().subject("7").expiration(new Date(System.currentTimeMillis() + 60000));
        if (role != null) builder.claim("role", role);
        return builder.signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
    }
}
