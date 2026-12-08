package com.payment.common.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.exception.InvalidEventPayloadException;

public final class EventPayloadReader {
    private EventPayloadReader() {}

    public static <T> T read(ObjectMapper mapper, String payload, Class<T> type) {
        try {
            T event = mapper.readValue(payload, type);
            if (event == null) throw new InvalidEventPayloadException("Empty event");
            return event;
        } catch (InvalidEventPayloadException e) {
            throw e;
        } catch (Exception e) {
            // 원문과 파서 예외에는 계좌 등 개인정보가 포함될 수 있다.
            throw new InvalidEventPayloadException("Invalid " + type.getSimpleName());
        }
    }

    public static void require(boolean condition) {
        if (!condition) throw new InvalidEventPayloadException("Required event fields are missing or invalid");
    }
}
