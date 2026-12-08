package com.payment.orderservice.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.*;
import com.payment.orderservice.repository.OrderEventOutboxRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.ActiveProfiles;
import jakarta.persistence.EntityManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(classes=OrderOutboxTransactionTest.Config.class, properties={
    "spring.datasource.url=jdbc:h2:mem:order-outbox;DB_CLOSE_DELAY=-1", "spring.jpa.hibernate.ddl-auto=create-drop"})
@ActiveProfiles("test")
@SuppressWarnings("unchecked")
class OrderOutboxTransactionTest {
    @Configuration @EnableAutoConfiguration
    @EntityScan(basePackages="com.payment.common.domain")
    @EnableJpaRepositories(basePackages="com.payment.orderservice.repository")
    @Import({OrderEventPublisher.class, OrderOutboxService.class, OrderOutboxDispatcher.class, OrderOutboxRelay.class})
    static class Config {
        @Bean ObjectMapper objectMapper(){ return new ObjectMapper().findAndRegisterModules(); }
        @Bean KafkaTemplate<String,Object> kafkaTemplate(){ return mock(KafkaTemplate.class); }
    }
    @Autowired OrderEventPublisher publisher;
    @Autowired OrderOutboxService service;
    @Autowired OrderOutboxDispatcher dispatcher;
    @Autowired OrderEventOutboxRepository events;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager em;
    @Autowired KafkaTemplate<String,Object> kafka;
    @BeforeEach void setup(){ reset(kafka); when(kafka.send(anyString(),anyString(),any())).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down"))); }
    @Test void persistsBeforeCommitAndRemainsRecoverableAfterBrokerFailure() {
        Long id=new TransactionTemplate(transactions).execute(tx->{
            var group=fixture("commit"); publisher.publishPaymentRequest(group);
            verifyNoInteractions(kafka); return group.getId();
        });
        var event=events.findByDedupKey("group-buy.payment.request:"+id).orElseThrow();
        assertThat(event.getStatus()).isEqualTo(OrderEventOutbox.Status.PENDING);
        assertThat(event.getAttempts()).isEqualTo(1);
        assertThat(event.getPayload()).doesNotContain("billingKey");
        when(kafka.send(anyString(),anyString(),any())).thenReturn(CompletableFuture.completedFuture(null));
        service.reset(event.getId()); dispatcher.dispatch(event.getId());
        assertThat(events.findById(event.getId()).orElseThrow().getStatus()).isEqualTo(OrderEventOutbox.Status.SUCCESS);
    }
    @Test void rollbackNeverLeavesAnEventOrPublishesIt(){
        long before=events.count();
        new TransactionTemplate(transactions).executeWithoutResult(tx->{publisher.publishPaymentRequest(fixture("rollback"));tx.setRollbackOnly();});
        assertThat(events.count()).isEqualTo(before); verifyNoInteractions(kafka);
    }
    GroupBuy fixture(String suffix){
        var host=Member.builder().name("host").kakaoId("outbox-"+suffix).build();em.persist(host);
        var group=GroupBuy.builder().host(host).productName("상품").productPrice(BigDecimal.TEN)
            .minParticipants(1).maxParticipants(2).recruitmentDeadline(LocalDateTime.now().plusDays(1)).build();
        em.persist(group);em.flush();return group;
    }
}
