package com.payment.paymentservice.lock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.payment.paymentservice.dto.request.ProcessPaymentRequest;
import com.payment.paymentservice.payment.MockPaymentGateway;
import com.payment.paymentservice.service.GroupBuyPaymentService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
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

/**
 * 검증 대상: "다중 인스턴스 환경에서 동일 참가자 중복 결제 구조적 차단"
 *
 * 실제 Redis(Testcontainers)로 @DistributedLock AOP의 동시성 차단을 검증합니다.
 * 50개 스레드가 동일 orderId로 결제를 동시 요청했을 때 PG사 결제는 정확히 1회만 실행되어야 합니다.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentPaymentLockTest {

    @Container
    static final GenericContainer<?> redis =
        new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    // Kafka는 이 테스트에서 불필요 — mock으로 대체
    @MockitoBean
    @SuppressWarnings("unchecked")
    KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    private GroupBuyPaymentService groupBuyPaymentService;

    @MockitoSpyBean
    private MockPaymentGateway paymentGateway;

    @Test
    @DisplayName("동일 orderId로 50개 스레드가 동시 결제 시 PG사 호출은 정확히 1회")
    void processPayment_concurrent50Threads_onlyOneGatewayCall() throws InterruptedException {
        // given
        int threadCount = 50;
        String sharedOrderId = "ORDER_CONCURRENT_TEST_001";
        ProcessPaymentRequest request = new ProcessPaymentRequest(
            "BILLING_KEY_001",
            sharedOrderId,
            BigDecimal.valueOf(50000),
            "공동구매 테스트 상품",
            1L,
            "테스트유저"
        );

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);   // 모든 스레드를 동시에 출발
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger lockFailCount = new AtomicInteger(0);
        List<Throwable> unexpectedErrors = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await(); // 모든 스레드가 준비될 때까지 대기
                    groupBuyPaymentService.processPayment(request);
                    successCount.incrementAndGet();
                } catch (com.payment.common.exception.CustomException e) {
                    // LOCK_ACQUISITION_FAILED는 정상 — 락을 못 얻은 나머지 스레드
                    lockFailCount.incrementAndGet();
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        // when: 모든 스레드 동시 출발
        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        // then
        assertThat(unexpectedErrors)
            .as("예상치 못한 예외가 없어야 합니다: %s", unexpectedErrors)
            .isEmpty();

        assertThat(successCount.get() + lockFailCount.get())
            .as("성공 + 락실패 = 전체 스레드 수")
            .isEqualTo(threadCount);

        // 핵심 검증: PG사 결제 처리는 정확히 1회
        verify(paymentGateway, times(1))
            .processPayment(any(), any(), any(), any());

        assertThat(successCount.get())
            .as("락을 획득한 스레드만 성공 — 1개")
            .isEqualTo(1);

        assertThat(lockFailCount.get())
            .as("나머지 49개 스레드는 락 획득 실패로 즉시 반환")
            .isEqualTo(threadCount - 1);
    }

    @Test
    @DisplayName("서로 다른 orderId는 동시에 모두 실행")
    void processPayment_differentOrderIds_allExecuteGateway() throws InterruptedException {
        // given
        int threadCount = 5;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final String uniqueOrderId = "ORDER_UNIQUE_" + i;
            ProcessPaymentRequest request = new ProcessPaymentRequest(
                "BILLING_KEY_00" + i,
                uniqueOrderId,
                BigDecimal.valueOf(50000),
                "상품" + i,
                (long) i,
                "유저" + i
            );
            Executors.newSingleThreadExecutor().submit(() -> {
                try {
                    startLatch.await();
                    groupBuyPaymentService.processPayment(request);
                    successCount.incrementAndGet();
                } catch (InterruptedException ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();

        // then: 서로 다른 키 → 모두 독립 실행
        assertThat(successCount.get()).isEqualTo(threadCount);
        verify(paymentGateway, times(threadCount))
            .processPayment(any(), any(), any(), any());
    }
}