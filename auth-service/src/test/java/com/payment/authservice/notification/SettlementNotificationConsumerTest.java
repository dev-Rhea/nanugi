package com.payment.authservice.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.exception.InvalidEventPayloadException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SettlementNotificationConsumerTest {

    @Mock
    private SettlementKakaoNotifier notifier;

    private SettlementNotificationConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new SettlementNotificationConsumer(notifier, new ObjectMapper());
    }

    @Test
    void 정산_요청_이벤트를_해석해_알림을_보낸다() {
        when(notifier.notifySettlementRequest(any())).thenReturn(new NotificationResult(1, 0, List.of(), null));
        String payload = """
            {"settlementId": 3, "shareToken": "tok-3", "hostId": 10, "hostName": "방장", "bank": "KAKA",
             "accountNumber": "3333-01", "participants": [
               {"uuid": "u1", "nickname": "철수", "amount": 15001}
             ]}
            """;

        consumer.handleSettlementNotification(payload);

        ArgumentCaptor<SettlementNotificationMessage> captor =
            ArgumentCaptor.forClass(SettlementNotificationMessage.class);
        verify(notifier).notifySettlementRequest(captor.capture());
        SettlementNotificationMessage message = captor.getValue();
        assertThat(message.settlementId()).isEqualTo(3L);
        assertThat(message.hostId()).isEqualTo(10L);
        assertThat(message.shareToken()).isEqualTo("tok-3");
        assertThat(message.participants()).singleElement()
            .satisfies(r -> assertThat(r.amount()).isEqualByComparingTo(new BigDecimal("15001")));
    }

    @Test
    void 재촉_이벤트를_해석해_재촉_알림을_보낸다() {
        when(notifier.notifySettlementReminder(any())).thenReturn(new NotificationResult(1, 0, List.of(), null));
        String payload = """
            {"settlementId": 3, "hostId": 10, "hostName": "방장",
             "participants": [{"uuid": "u1", "nickname": "철수", "amount": 2500}]}
            """;

        consumer.handleSettlementReminder(payload);

        verify(notifier).notifySettlementReminder(any());
    }

    @Test
    void hostId가_없는_이벤트는_재시도하지_않는_예외로_넘긴다() {
        // hostId 필드를 추가하기 전에 Outbox에 쌓인 재촉 이벤트가 이런 모양이다.
        String payload = """
            {"settlementId": 3, "hostName": "방장",
             "participants": [{"uuid": "u1", "nickname": "철수", "amount": 2500}]}
            """;

        assertThatThrownBy(() -> consumer.handleSettlementReminder(payload))
            .isInstanceOf(InvalidEventPayloadException.class);
        verify(notifier, never()).notifySettlementReminder(any());
    }

    @Test
    void JSON이_아니면_재시도하지_않는_예외로_넘긴다() {
        assertThatThrownBy(() -> consumer.handleSettlementNotification("oops"))
            .isInstanceOf(InvalidEventPayloadException.class);
    }
}
