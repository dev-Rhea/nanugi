package com.payment.notificationservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.client.AuthServiceClient;
import com.payment.notificationservice.client.KakaoMessageClient;
import com.payment.notificationservice.dto.*;
import com.payment.notificationservice.repository.NotificationLogRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KakaoAlimTalkServiceTest {
    final KakaoMessageClient kakao = mock(KakaoMessageClient.class);
    final AuthServiceClient auth = mock(AuthServiceClient.class);
    final NotificationLogRepository logs = mock(NotificationLogRepository.class);
    final ObjectMapper mapper = new ObjectMapper();
    final NotificationTemplateService templates = new NotificationTemplateService(mapper);
    final NotificationDeduplicator deduplicator = mock(NotificationDeduplicator.class);
    final KakaoAlimTalkService service = new KakaoAlimTalkService(kakao, auth, templates, logs, mapper, deduplicator);

    KakaoAlimTalkServiceTest() {
        when(logs.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(deduplicator.claim(anyString(), anyString())).thenAnswer(i ->
            new NotificationDeduplicator.Claim(NotificationDeduplicator.State.ACQUIRED, i.getArgument(1), "owner"));
        ReflectionTestUtils.setField(service, "internalServiceKey", "test");
        ReflectionTestUtils.setField(templates, "appBaseUrl", "https://nanugi.example");
    }

    SettlementNotificationEvent event() {
        return SettlementNotificationEvent.builder().eventId("event-1").settlementId(1L).hostId(2L)
            .hostName("정산자").shareToken("share-token")
            .participants(List.of(SettlementNotificationEvent.ParticipantInfo.builder()
                .uuid("friend").nickname("참가자").amount(new BigDecimal("15000")).build())).build();
    }

    @Test void missingTokenMustFailForRedelivery() {
        when(auth.getKakaoToken("test", 2L)).thenThrow(new IllegalStateException("unavailable"));
        assertThatThrownBy(() -> service.sendSettlementRequest(event())).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(kakao);
        var row = org.mockito.ArgumentCaptor.forClass(com.payment.notificationservice.domain.NotificationLog.class);
        verify(logs).save(row.capture());
        assertThat(row.getValue().getEventId()).isEqualTo("event-1");
        assertThat(row.getValue().getStatus()).isEqualTo(com.payment.notificationservice.domain.NotificationLog.NotificationStatus.FAILED);
    }

    @Test void kakaoFailureMustNotBeAcknowledgedAsSuccess() {
        when(auth.getKakaoToken("test", 2L)).thenReturn(new MemberTokenResponse(2L, "token"));
        when(kakao.sendToFriends(anyString(), anyString(), anyString()))
            .thenReturn(new KakaoMessageResponse(-1, List.of()));
        assertThatThrownBy(() -> service.sendSettlementRequest(event())).isInstanceOf(IllegalStateException.class);
    }

    @Test void partialFailureRetriesOnlyTheFailedRecipient() throws Exception {
        when(auth.getKakaoToken("test", 2L)).thenReturn(new MemberTokenResponse(2L, "token"));
        java.util.Set<String> sent = new java.util.HashSet<>();
        when(deduplicator.claim(anyString(), anyString())).thenAnswer(i ->
            new NotificationDeduplicator.Claim(sent.add(i.getArgument(1)) ? NotificationDeduplicator.State.ACQUIRED
                : NotificationDeduplicator.State.SENT, i.getArgument(1), "owner"));
        doAnswer(i -> { sent.remove(((NotificationDeduplicator.Claim)i.getArgument(0)).key()); return null; })
            .when(deduplicator).release(any());
        var event = SettlementNotificationEvent.builder().eventId("partial").settlementId(1L)
            .hostId(2L).hostName("방장").bank("KAKA").accountNumber("123456789")
            .shareToken("share-token").summary("안내문")
            .participants(List.of(
                SettlementNotificationEvent.ParticipantInfo.builder().uuid("a").nickname("A").amount(new BigDecimal("10000")).build(),
                SettlementNotificationEvent.ParticipantInfo.builder().uuid("b").nickname("B").amount(new BigDecimal("20000")).build())).build();
        when(kakao.sendToFriends(eq("Bearer token"), eq("[\"a\"]"), anyString()))
            .thenReturn(new KakaoMessageResponse(0, List.of("a")));
        when(kakao.sendToFriends(eq("Bearer token"), eq("[\"b\"]"), anyString()))
            .thenReturn(new KakaoMessageResponse(-1, List.of()), new KakaoMessageResponse(0, List.of("b")));
        assertThatThrownBy(() -> service.sendSettlementRequest(event)).isInstanceOf(IllegalStateException.class);
        service.sendSettlementRequest(event);
        service.sendSettlementRequest(event);
        var payload = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(kakao, times(1)).sendToFriends(eq("Bearer token"), eq("[\"a\"]"), payload.capture());
        var content = mapper.readTree(payload.getValue()).path("content");
        assertThat(content.path("description").asText()).contains("10,000", "카카오뱅크", "123456789", "안내문");
        assertThat(content.path("link").path("web_url").asText()).isEqualTo("https://nanugi.example/settlement/share-token");
        verify(kakao, times(2)).sendToFriends(eq("Bearer token"), eq("[\"b\"]"), anyString());
    }
    @Test void deliveryRetryUpdatesTheSameRowAndClearsFailure() {
        var entry = com.payment.notificationservice.domain.NotificationLog.builder().eventId("event-1").settlementId(1L)
            .recipientUuid("friend").type(com.payment.notificationservice.domain.NotificationLog.NotificationType.SETTLEMENT_REQUEST).build();
        entry.markFailed("previous failure");
        when(logs.findByEventIdAndRecipientUuid("event-1","friend")).thenReturn(java.util.Optional.of(entry));
        when(auth.getKakaoToken("test",2L)).thenReturn(new MemberTokenResponse(2L,"token"));
        when(kakao.sendToFriends(anyString(),anyString(),anyString())).thenReturn(new KakaoMessageResponse(0,List.of("friend")));
        service.sendSettlementRequest(event());
        service.sendSettlementRequest(event());
        assertThat(entry.getStatus()).isEqualTo(com.payment.notificationservice.domain.NotificationLog.NotificationStatus.SENT);
        assertThat(entry.getErrorMessage()).isNull();
        verify(kakao,times(1)).sendToFriends(anyString(),anyString(),anyString());
    }
    @Test void alreadyDeliveredEventDoesNotNeedHostTokenForRedelivery() {
        var entry=com.payment.notificationservice.domain.NotificationLog.builder().eventId("event-1").settlementId(1L)
            .recipientUuid("friend").type(com.payment.notificationservice.domain.NotificationLog.NotificationType.SETTLEMENT_REQUEST).build();
        entry.markSent();
        when(logs.findByEventIdAndRecipientUuid("event-1","friend")).thenReturn(java.util.Optional.of(entry));
        assertThatCode(()->service.sendSettlementRequest(event())).doesNotThrowAnyException();
        verifyNoInteractions(auth,kakao,deduplicator);
    }
}
