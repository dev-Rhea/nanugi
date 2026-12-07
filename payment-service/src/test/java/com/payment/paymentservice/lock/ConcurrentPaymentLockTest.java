package com.payment.paymentservice.lock;

import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.dto.request.ProcessPaymentRequest;
import com.payment.paymentservice.payment.MockPaymentGateway;
import com.payment.paymentservice.service.GroupBuyPaymentService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 실제 Redis에서 처리 중인 동일 주문의 동시 진입 차단과 다른 주문의 독립 실행을 검증한다. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentPaymentLockTest {
    @Container static final GenericContainer<?> redis =
        new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @DynamicPropertySource static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @MockitoBean KafkaTemplate<String,Object> kafkaTemplate;
    @Autowired GroupBuyPaymentService service;
    @MockitoSpyBean MockPaymentGateway gateway;

    @Test void sameOrderIsRejectedWhileTheFirstPaymentIsInProgress() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test gate timed out");
            return call.callRealMethod();
        }).when(gateway).processPayment(any(), any(), any(), any());
        var request = request("ORDER_SHARED");
        try (var pool = Executors.newFixedThreadPool(50)) {
            var first = pool.submit(() -> service.processPayment(request));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                List<Future<Boolean>> attempts = new ArrayList<>();
                for (int i=0; i<49; i++) attempts.add(pool.submit(() -> {
                    try { service.processPayment(request); return true; }
                    catch (CustomException e) {
                        assertThat(e.getCustomErrorCode()).isEqualTo(CustomErrorCode.LOCK_TIMEOUT);
                        return false;
                    }
                }));
                for (var attempt : attempts) assertThat(attempt.get(5, TimeUnit.SECONDS)).isFalse();
            } finally { release.countDown(); }
            first.get(5, TimeUnit.SECONDS);
        }
        verify(gateway, times(1)).processPayment(any(), any(), any(), any());
    }

    @Test void differentOrdersCanAllExecute() throws Exception {
        try (var pool = Executors.newFixedThreadPool(5)) {
            List<Future<?>> attempts = new ArrayList<>();
            for (int i=0; i<5; i++) {
                String id = "ORDER_INDEPENDENT_" + i;
                attempts.add(pool.submit(() -> service.processPayment(request(id))));
            }
            for (var attempt : attempts) attempt.get(5, TimeUnit.SECONDS);
        }
        verify(gateway, times(5)).processPayment(any(), any(), any(), any());
    }

    private ProcessPaymentRequest request(String orderId) {
        return new ProcessPaymentRequest("BILLING_KEY_TEST", orderId, BigDecimal.valueOf(50000), "테스트 상품", 1L, "테스트 사용자");
    }
}
