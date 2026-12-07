package com.payment.notificationservice.service;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

class NotificationDeduplicatorTest {
    static Process process;
    static LettuceConnectionFactory connections;
    static NotificationDeduplicator dedup;

    @BeforeAll static void startRedis() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try {
            process = new ProcessBuilder(System.getenv().getOrDefault("REDIS_SERVER_BINARY", "redis-server"),
                "--bind", "127.0.0.1", "--port", String.valueOf(port), "--save", "", "--appendonly", "no")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (java.io.IOException e) { assumeTrue(false, "redis-server executable is required"); }
        connections = new LettuceConnectionFactory("127.0.0.1", port);
        connections.afterPropertiesSet(); connections.start();
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (true) {
            try (var connection = connections.getConnection()) {
                if ("PONG".equals(connection.ping())) break;
            } catch (RuntimeException e) {
                if (System.nanoTime() > deadline) throw e;
                Thread.sleep(20);
            }
        }
        dedup = new NotificationDeduplicator(new StringRedisTemplate(connections), Duration.ofMillis(250));
    }

    @AfterAll static void stopRedis() throws Exception {
        if (connections != null) connections.destroy();
        if (process != null) { process.destroy(); if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly(); }
    }

    @Test void crashBeforeSendingIsRetriedAfterLeaseExpires() throws Exception {
        var original = dedup.claim("crash", "a");
        assertThat(original.state()).isEqualTo(NotificationDeduplicator.State.ACQUIRED);
        assertThat(dedup.claim("crash", "a").state()).isEqualTo(NotificationDeduplicator.State.BUSY);
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        NotificationDeduplicator.Claim retry;
        do {
            Thread.sleep(20);
            retry = dedup.claim("crash", "a");
        } while (retry.state() == NotificationDeduplicator.State.BUSY && System.nanoTime() < deadline);
        assertThat(retry.state()).isEqualTo(NotificationDeduplicator.State.ACQUIRED);
        // 이전 소유자가 새 처리 리스를 지우면 안 된다.
        dedup.release(original);
        assertThat(dedup.claim("crash", "a").state()).isEqualTo(NotificationDeduplicator.State.BUSY);
        dedup.complete(retry);
        assertThat(dedup.claim("crash", "a").state()).isEqualTo(NotificationDeduplicator.State.SENT);
    }

    @Test void concurrentClaimsAllowOnlyOneSenderPerEventAndRecipient() throws Exception {
        var dedup = new NotificationDeduplicator(new StringRedisTemplate(connections), Duration.ofSeconds(10));
        try (var pool = Executors.newFixedThreadPool(8)) {
            var futures = IntStream.range(0, 32).mapToObj(i -> pool.submit(() -> dedup.claim("concurrent", "a"))).toList();
            int winners = 0;
            for (var future : futures) if (future.get().state() == NotificationDeduplicator.State.ACQUIRED) winners++;
            assertThat(winners).isEqualTo(1);
        }
        assertThat(dedup.claim("concurrent", "b").state()).isEqualTo(NotificationDeduplicator.State.ACQUIRED);
        assertThat(dedup.claim("other-event", "a").state()).isEqualTo(NotificationDeduplicator.State.ACQUIRED);
    }
}
