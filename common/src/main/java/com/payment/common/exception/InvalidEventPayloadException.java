package com.payment.common.exception;

/**
 * Kafka 메시지를 해석할 수 없거나 필수 값이 빠져 있어 처리할 수 없을 때 던진다.
 *
 * <p>같은 메시지를 다시 받아도 결과가 바뀌지 않으므로, 리스너 컨테이너의 에러 핸들러는
 * 이 예외를 재시도하지 않는 예외로 분류한다.
 */
public class InvalidEventPayloadException extends RuntimeException {

    public InvalidEventPayloadException(String message) {
        super(message);
    }

    public InvalidEventPayloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
