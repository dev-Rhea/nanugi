package com.payment.orderservice.controller;

import com.payment.orderservice.config.SecurityConfig;
import com.payment.orderservice.service.GroupBuyService;
import com.payment.orderservice.service.DeliveryService;
import com.payment.orderservice.security.*;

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

@SpringJUnitConfig(GroupBuyAccessSecurityTest.Config.class)
@WebAppConfiguration
class GroupBuyAccessSecurityTest {
    static final String SECRET = "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1zaG91bGQtYmUtbG9uZy1lbm91Z2g=";
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthenticationFilter.class, GroupBuyController.class, OrderOutboxAdminController.class})
    static class Config {
        @Bean JwtProvider jwtProvider() { return new JwtProvider(SECRET); }
        @Bean com.payment.orderservice.repository.OrderEventOutboxRepository events() {
            var repo=mock(com.payment.orderservice.repository.OrderEventOutboxRepository.class);
            when(repo.findAll(org.mockito.ArgumentMatchers.any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(org.springframework.data.domain.Page.empty());
            return repo;
        }
        @Bean com.payment.orderservice.event.OrderOutboxService outbox() { return mock(com.payment.orderservice.event.OrderOutboxService.class); }
        @Bean com.payment.orderservice.event.OrderOutboxDispatcher dispatcher() { return mock(com.payment.orderservice.event.OrderOutboxDispatcher.class); }
        @Bean GroupBuyService groups() { return mock(GroupBuyService.class); }
        @Bean DeliveryService deliveries() { return mock(DeliveryService.class); }
    }

    @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void publicReadAndJoinAreReachableWithoutLoginButHostRouteIsProtected() throws Exception {
        mvc.perform(get("/api/group-buys/public/share")).andExpect(status().isOk());
        mvc.perform(get("/api/group-buys/1")).andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/group-buys/public/share/join")
            .contentType("application/json").content("{\"kakaoUuid\":\"guest\",\"nickname\":\"Guest\"}"))
            .andExpect(status().isCreated());
    }
    @Test void capabilityHeaderAndIdentityArePassedToTheMutationService() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/group-buys/public/share/leave")
            .param("kakaoUuid","guest").header("X-Participant-Token","capability")).andExpect(status().isNoContent());
        verify(context.getBean(GroupBuyService.class)).leaveGroupBuy("share","guest",null,"capability");
    }
    @Test void adminPathsAreNotAccessibleToRegularUsers() throws Exception {
        mvc.perform(get("/api/admin/order-events").header("Authorization", "Bearer " + token("USER")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/order-events").header("Authorization", "Bearer " + token(null)))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/order-events").header("Authorization", "Bearer " + token("ADMIN")))
            .andExpect(status().isOk());
    }

    @Test void onlyAdminCanManuallyRetryOrderPublication() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/order-events/10/retry")
            .header("Authorization","Bearer "+token("USER"))).andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/order-events/10/retry")
            .header("Authorization","Bearer "+token("ADMIN"))).andExpect(status().isOk());
        verify(context.getBean(com.payment.orderservice.event.OrderOutboxService.class)).reset(10L);
        verify(context.getBean(com.payment.orderservice.event.OrderOutboxDispatcher.class)).dispatch(10L);
    }

    private String token(String role) {
        var builder = Jwts.builder().subject("7").expiration(new Date(System.currentTimeMillis() + 60000));
        if (role != null) builder.claim("role", role);
        return builder.signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
    }
}
