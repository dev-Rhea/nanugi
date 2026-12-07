package com.payment.paymentservice.lock;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Redisson 기반 분산 락 어노테이션.
 * key는 SpEL 표현식을 지원합니다. (예: "#orderId", "'lock:payment:' + #groupBuyId")
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DistributedLock {

    /** 락 키 (SpEL 지원) */
    String key();

    /** 락 획득 대기 시간 (초) */
    long waitTime() default 3;

    /** 락 보유 시간 (초) - 데드락 방지 */
    long leaseTime() default 30;

    /** 락 획득 실패 시 예외 발생 여부 */
    boolean throwOnFailure() default true;
}
