package com.payment.notificationservice.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class NotificationDeduplicator {
    private final StringRedisTemplate redis;
    private final Duration processingLease;
    private static final Duration SENT_TTL = Duration.ofDays(7);
    private static final DefaultRedisScript<Long> CLAIM = new DefaultRedisScript<>("""
        local value = redis.call('GET', KEYS[1])
        if value == 'SENT' or value == '1' then return 0 end
        if value then return 2 end
        redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', ARGV[2])
        return 1
        """, Long.class);
    private static final DefaultRedisScript<Long> COMPLETE = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
        redis.call('SET', KEYS[1], 'SENT', 'PX', ARGV[2])
        return 1
        """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
        return 0
        """, Long.class);

    public NotificationDeduplicator(StringRedisTemplate redis,
        @Value("${notification.processing-lease:60s}") Duration processingLease) {
        if (processingLease.isZero() || processingLease.isNegative())
            throw new IllegalArgumentException("processing lease must be positive");
        this.redis = redis;
        this.processingLease = processingLease;
    }

    public Claim claim(String eventId, String uuid) {
        if (eventId == null || eventId.isBlank() || uuid == null || uuid.isBlank())
            throw new IllegalArgumentException("eventId and recipient are required");
        String key = "kakao-notified:" + eventId + ":" + uuid;
        String owner = UUID.randomUUID().toString();
        Long result = redis.execute(CLAIM, List.of(key), owner, String.valueOf(processingLease.toMillis()));
        if (result == null) throw new IllegalStateException("Redis claim result unavailable");
        return new Claim(result == 0 ? State.SENT : result == 1 ? State.ACQUIRED : State.BUSY, key, owner);
    }

    public void complete(Claim claim) {
        Long result = redis.execute(COMPLETE, List.of(claim.key()), claim.owner(), String.valueOf(SENT_TTL.toMillis()));
        if (!Long.valueOf(1).equals(result)) throw new IllegalStateException("Notification processing lease expired");
    }

    public void release(Claim claim) { redis.execute(RELEASE, List.of(claim.key()), claim.owner()); }
    public enum State { ACQUIRED, BUSY, SENT }
    public record Claim(State state, String key, String owner) {}
}
