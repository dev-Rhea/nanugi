package com.payment.authservice.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.authservice.client.KakaoApiClient;
import com.payment.authservice.dto.KakaoMessageResponse;
import com.payment.authservice.notification.SettlementNotificationMessage.Recipient;
import com.payment.authservice.repository.MemberRepository;
import com.payment.common.domain.Member;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * payment-service가 발행한 정산 요청·재촉 이벤트를 받아 방장의 카카오 토큰으로
 * 참가자에게 친구 메시지를 보내는지 검증한다.
 */
@ExtendWith(MockitoExtension.class)
class SettlementKakaoNotifierTest {

    private static final Long HOST_ID = 10L;

    @Mock
    private KakaoApiClient kakaoApiClient;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private SettlementKakaoNotifier notifier;

    @BeforeEach
    void setUp() {
        KakaoTextTemplate template = new KakaoTextTemplate(new ObjectMapper());
        ReflectionTestUtils.setField(template, "baseUrl", "https://nanugi.test");
        notifier = new SettlementKakaoNotifier(kakaoApiClient, memberRepository, template, redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        // 기본: 처음 보내는 참가자
        lenient().when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
    }

    @Test
    void 같은_이벤트가_다시_와도_이미_받은_참가자에게는_보내지_않는다() {
        givenHostWithToken("kakao-token");
        when(valueOperations.setIfAbsent(eq("kakao-notified:evt-1:u1"), anyString(), any(Duration.class)))
            .thenReturn(false);
        when(kakaoApiClient.sendMessage(anyString(), eq("[\"u2\"]"), anyString()))
            .thenReturn(successFor("[\"u2\"]"));

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("1000")),
            new Recipient("u2", "영희", new BigDecimal("1000"))));

        assertThat(result.sentCount()).isEqualTo(1);
        assertThat(result.alreadySentCount()).isEqualTo(1);
        verify(kakaoApiClient, never()).sendMessage(anyString(), eq("[\"u1\"]"), anyString());
    }

    @Test
    void 발송에_실패하면_발송_기록을_지워_나중에_다시_보낼_수_있게_한다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(anyString(), anyString(), anyString()))
            .thenThrow(new RuntimeException("kakao 500"));

        notifier.notifySettlementRequest(requestMessage(new Recipient("u1", "철수", new BigDecimal("1000"))));

        verify(redisTemplate).delete("kakao-notified:evt-1:u1");
    }

    @Test
    void 이벤트_ID가_없으면_중복_확인_없이_보낸다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(anyString(), anyString(), anyString()))
            .thenAnswer(invocation -> successFor(invocation.getArgument(1)));

        NotificationResult result = notifier.notifySettlementRequest(new SettlementNotificationMessage(
            null, 1L, null, HOST_ID, "방장", null, null, List.of(new Recipient("u1", "철수", new BigDecimal("1000")))));

        assertThat(result.sentCount()).isEqualTo(1);
        verify(valueOperations, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void 정산_요청을_참가자마다_금액과_입금_계좌를_담아_보낸다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(eq("Bearer kakao-token"), anyString(), anyString()))
            .thenAnswer(invocation -> successFor(invocation.getArgument(1)));

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("15001")),
            new Recipient("u2", "영희", new BigDecimal("15000"))));

        assertThat(result.sentCount()).isEqualTo(2);
        assertThat(result.failedUuids()).isEmpty();

        ArgumentCaptor<String> receivers = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> templates = ArgumentCaptor.forClass(String.class);
        verify(kakaoApiClient, times(2)).sendMessage(eq("Bearer kakao-token"), receivers.capture(),
            templates.capture());

        assertThat(receivers.getAllValues()).containsExactly("[\"u1\"]", "[\"u2\"]");
        assertThat(templates.getAllValues().get(0))
            .contains("철수님의 정산 금액: 15,001원")
            .contains("카카오뱅크 3333-01-1234567")
            .contains("방장님")
            .contains("\"web_url\":\"https://nanugi.test/settlement/share-tok-1\"")
            .contains("\"mobile_web_url\":\"https://nanugi.test/settlement/share-tok-1\"");
    }

    @Test
    void 한_명에게_실패해도_나머지에게는_보낸다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(anyString(), eq("[\"u1\"]"), anyString()))
            .thenThrow(new RuntimeException("kakao 500"));
        when(kakaoApiClient.sendMessage(anyString(), eq("[\"u2\"]"), anyString()))
            .thenReturn(successFor("[\"u2\"]"));

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("1000")),
            new Recipient("u2", "영희", new BigDecimal("1000"))));

        assertThat(result.sentCount()).isEqualTo(1);
        assertThat(result.failedUuids()).containsExactly("u1");
    }

    @Test
    void 카카오가_성공_목록에_넣지_않으면_실패로_센다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(anyString(), anyString(), anyString()))
            .thenReturn(new KakaoMessageResponse(List.of(), List.of()));

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("1000"))));

        assertThat(result.sentCount()).isZero();
        assertThat(result.failedUuids()).containsExactly("u1");
    }

    @Test
    void 방장의_카카오_토큰이_없으면_보내지_않고_사유를_남긴다() {
        givenHostWithToken(null);

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("1000"))));

        assertThat(result.skippedReason()).isNotBlank();
        verify(kakaoApiClient, never()).sendMessage(anyString(), anyString(), anyString());
    }

    @Test
    void 방장이_없으면_보내지_않는다() {
        when(memberRepository.findById(HOST_ID)).thenReturn(Optional.empty());

        NotificationResult result = notifier.notifySettlementRequest(requestMessage(
            new Recipient("u1", "철수", new BigDecimal("1000"))));

        assertThat(result.skippedReason()).isNotBlank();
        verify(kakaoApiClient, never()).sendMessage(anyString(), anyString(), anyString());
    }

    @Test
    void 재촉_메시지는_미입금_금액을_담아_보낸다() {
        givenHostWithToken("kakao-token");
        when(kakaoApiClient.sendMessage(anyString(), anyString(), anyString()))
            .thenAnswer(invocation -> successFor(invocation.getArgument(1)));

        NotificationResult result = notifier.notifySettlementReminder(new SettlementNotificationMessage(
            "evt-2", 1L, "share-tok-2", HOST_ID, "방장", null, null,
            List.of(new Recipient("u1", "철수", new BigDecimal("2500")))));

        assertThat(result.sentCount()).isEqualTo(1);
        ArgumentCaptor<String> template = ArgumentCaptor.forClass(String.class);
        verify(kakaoApiClient).sendMessage(anyString(), anyString(), template.capture());
        assertThat(template.getValue()).contains("아직 입금 전").contains("2,500원")
            .contains("https://nanugi.test/settlement/share-tok-2");
    }

    private SettlementNotificationMessage requestMessage(Recipient... recipients) {
        return new SettlementNotificationMessage("evt-1", 1L, "share-tok-1", HOST_ID, "방장", "KAKA", "3333-01-1234567",
            List.of(recipients));
    }

    private void givenHostWithToken(String token) {
        Member host = Member.builder().kakaoId("k-10").name("방장").nickname("방장").build();
        host.updateKakaoAccessToken(token);
        when(memberRepository.findById(HOST_ID)).thenReturn(Optional.of(host));
    }

    private static KakaoMessageResponse successFor(String receiverUuidsJson) {
        String uuid = receiverUuidsJson.replace("[\"", "").replace("\"]", "");
        return new KakaoMessageResponse(List.of(uuid), List.of());
    }
}
