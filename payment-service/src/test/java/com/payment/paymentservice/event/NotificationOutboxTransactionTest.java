package com.payment.paymentservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.*;
import com.payment.paymentservice.repository.*;
import com.payment.paymentservice.service.NotificationRetryService;
import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(classes = NotificationOutboxTransactionTest.Config.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:notification-outbox;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.batch.job.enabled=false", "spring.main.allow-bean-definition-overriding=true",
    "kafka.topic.settlement-notification=settlement.notification", "kafka.topic.settlement-reminder=settlement.reminder",
    "kafka.producer.send-timeout-seconds=1", "kafka.producer.max-outbox-retries=5"
})
@org.springframework.test.context.ActiveProfiles("test")
@SuppressWarnings("unchecked")
class NotificationOutboxTransactionTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages = {"com.payment.common.domain", "com.payment.paymentservice.domain"})
    @EnableJpaRepositories(basePackageClasses = SettlementRepository.class)
    @Import({SettlementEventPublisher.class, NotificationOutboxListener.class, NotificationRetryService.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean RetryTemplate kafkaRetryTemplate() { return RetryTemplate.builder().maxAttempts(2).fixedBackoff(1).build(); }
        @Bean @SuppressWarnings("unchecked") KafkaTemplate<String,Object> kafkaTemplate() { return mock(KafkaTemplate.class); }
    }

    @Autowired SettlementEventPublisher publisher;
    @Autowired NotificationRetryService retry;
    @Autowired NotificationOutboxRepository outboxes;
    @Autowired SettlementRepository settlements;
    @Autowired MemberRepository members;
    @Autowired KafkaTemplate<String,Object> kafka;
    @Autowired PlatformTransactionManager transactions;

    @BeforeEach void setup() {
        reset(kafka);
        when(kafka.send(anyString(), anyString(), any()))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka down")));
    }

    @Test void commitPersistsOutboxAndParticipantBeforeImmediateRetry() {
        Long id = new TransactionTemplate(transactions).execute(status -> {
            Settlement s = fixture("commit");
            publisher.publishNotification(s.getId(), s.getHost().getId());
            verifyNoInteractions(kafka);
            return s.getId();
        });
        var outbox = outboxes.findBySettlementId(id).getFirst();
        assertThat(outbox.getStatus()).isEqualTo(NotificationOutbox.OutboxStatus.PENDING);
        assertThat(outbox.getRetryCount()).isEqualTo(1);
        verify(kafka, times(2)).send(anyString(), eq(id.toString()), any());
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(settlements.findByIdWithParticipants(id).orElseThrow().getParticipants())
                .allMatch(SettlementParticipant::isMessageSent);
        });
        String payload = outbox.getPayload();
        retry.retryById(outbox.getId());
        assertThat(outboxes.findById(outbox.getId()).orElseThrow().getPayload()).isEqualTo(payload);
    }

    @Test void rollbackNeverPublishesAndLeavesNoOutbox() {
        long count = outboxes.count();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            Settlement s = fixture("rollback");
            publisher.publishNotification(s.getId(), s.getHost().getId());
            status.setRollbackOnly();
        });
        assertThat(outboxes.count()).isEqualTo(count);
        verifyNoInteractions(kafka);
    }

    private Settlement fixture(String suffix) {
        Member host = members.save(Member.builder().name("정산자").kakaoId("notification-" + suffix).nickname("정산자").build());
        Settlement s = Settlement.builder().title("식사").host(host).totalAmount(new BigDecimal("15000")).build();
        SettlementParticipant participant = SettlementParticipant.builder().settlement(s).kakaoUuid("friend").nickname("친구").build();
        participant.setAmounts(new BigDecimal("15000"), BigDecimal.ZERO);
        s.addParticipant(participant);
        s.updateStatus(SettlementStatus.IN_PROGRESS);
        return settlements.saveAndFlush(s);
    }
}
