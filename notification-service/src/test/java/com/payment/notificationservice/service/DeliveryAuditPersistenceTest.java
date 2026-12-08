package com.payment.notificationservice.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.notificationservice.client.*;
import com.payment.notificationservice.domain.NotificationLog;
import com.payment.notificationservice.dto.*;
import com.payment.notificationservice.repository.NotificationLogRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
@SpringBootTest(classes=DeliveryAuditPersistenceTest.Config.class,properties={
    "spring.main.web-application-type=none", "spring.datasource.url=jdbc:h2:mem:delivery-audit;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.kafka.bootstrap-servers=localhost:19092", "internal.service-key=test"})
class DeliveryAuditPersistenceTest {
    @Configuration @EnableAutoConfiguration
    @EntityScan("com.payment.notificationservice.domain")
    @EnableJpaRepositories("com.payment.notificationservice.repository")
    @Import({KakaoAlimTalkService.class,NotificationTemplateService.class})
    static class Config {
        @Bean ObjectMapper mapper(){return new ObjectMapper();}
        @Bean AuthServiceClient auth(){return mock(AuthServiceClient.class);}
        @Bean KakaoMessageClient kakao(){return mock(KakaoMessageClient.class);}
        @Bean NotificationDeduplicator dedup(){return mock(NotificationDeduplicator.class);}
    }
    @Autowired KakaoAlimTalkService service;
    @Autowired NotificationLogRepository logs;
    @Autowired AuthServiceClient auth;
    @Autowired KakaoMessageClient kakao;
    @Autowired NotificationDeduplicator dedup;
    @Test void retryOfDetachedFailurePersistsSentWithoutRepeatingTheExternalSend() {
        var old=NotificationLog.builder().eventId("retry").settlementId(1L).recipientUuid("friend")
            .type(NotificationLog.NotificationType.SETTLEMENT_REQUEST).build();
        old.markFailed("temporary failure"); logs.saveAndFlush(old);
        when(auth.getKakaoToken("test",2L)).thenReturn(new MemberTokenResponse(2L,"token"));
        when(dedup.claim(anyString(),anyString())).thenReturn(new NotificationDeduplicator.Claim(NotificationDeduplicator.State.ACQUIRED,"key","owner"));
        when(kakao.sendToFriends(anyString(),anyString(),anyString())).thenReturn(new KakaoMessageResponse(0,List.of("friend")));
        var event=SettlementNotificationEvent.builder().eventId("retry").settlementId(1L).hostId(2L).hostName("host")
            .shareToken("share").participants(List.of(SettlementNotificationEvent.ParticipantInfo.builder().uuid("friend")
                .nickname("friend").amount(BigDecimal.TEN).build())).build();
        service.sendSettlementRequest(event);
        service.sendSettlementRequest(event);
        var saved=logs.findByEventIdAndRecipientUuid("retry","friend").orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(NotificationLog.NotificationStatus.SENT);
        assertThat(saved.getErrorMessage()).isNull(); assertThat(saved.getAttemptCount()).isEqualTo(1);
        assertThat(logs.count()).isEqualTo(1);
        verify(kakao,times(1)).sendToFriends(anyString(),anyString(),anyString());
    }
}
