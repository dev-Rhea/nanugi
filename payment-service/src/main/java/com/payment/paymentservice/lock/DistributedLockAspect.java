package com.payment.paymentservice.lock;

import com.payment.common.exception.CustomErrorCode;
import com.payment.common.exception.CustomException;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Slf4j
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class DistributedLockAspect {

    private final RedissonClient redissonClient;
    private final LockKeyGenerator lockKeyGenerator;

    @Around("@annotation(distributedLock)")
    public Object around(ProceedingJoinPoint joinPoint, DistributedLock distributedLock) throws Throwable {
        String lockKey = lockKeyGenerator.generate(joinPoint, distributedLock.key());
        RLock lock = redissonClient.getLock(lockKey);

        boolean acquired = lock.tryLock(distributedLock.waitTime(), distributedLock.leaseTime(), TimeUnit.SECONDS);

        if (!acquired) {
            log.warn("Failed to acquire distributed lock: key={}", lockKey);
            if (distributedLock.throwOnFailure()) {
                throw new CustomException(CustomErrorCode.LOCK_ACQUISITION_FAILED,
                    "락 획득 실패: " + lockKey + ". 잠시 후 다시 시도해주세요.");
            }
            return null;
        }

        log.debug("Acquired distributed lock: key={}", lockKey);
        try {
            return joinPoint.proceed();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
                log.debug("Released distributed lock: key={}", lockKey);
            }
        }
    }
}
