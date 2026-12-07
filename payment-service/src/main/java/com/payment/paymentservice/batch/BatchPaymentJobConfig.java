package com.payment.paymentservice.batch;

import com.payment.paymentservice.domain.PaymentBatchItem;
import com.payment.paymentservice.domain.PaymentBatchItem.BatchItemStatus;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.database.JpaCursorItemReader;
import org.springframework.batch.infrastructure.item.database.builder.JpaCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@RequiredArgsConstructor
public class BatchPaymentJobConfig {

    private static final int CHUNK_SIZE = 100;

    private final EntityManagerFactory entityManagerFactory;
    private final ParticipantPaymentProcessor processor;
    private final ParticipantPaymentWriter writer;

    @Bean
    public Job batchPaymentJob(JobRepository jobRepository, Step batchPaymentStep) {
        return new JobBuilder("batchPaymentJob", jobRepository)
            .start(batchPaymentStep)
            .build();
    }

    @Bean
    public Step batchPaymentStep(
        JobRepository jobRepository,
        PlatformTransactionManager transactionManager,
        JpaCursorItemReader<PaymentBatchItem> paymentBatchItemReader) {
        return new StepBuilder("batchPaymentStep", jobRepository)
            .<PaymentBatchItem, PaymentBatchItem>chunk(CHUNK_SIZE, transactionManager)
            .reader(paymentBatchItemReader)
            .processor(processor)
            .writer(writer)
            .faultTolerant()
            .skip(Exception.class)
            .skipLimit(Integer.MAX_VALUE)
            .build();
    }

    /**
     * PENDING 상태의 참가자를 커서 방식으로 읽습니다.
     * 페이지네이션 오프셋 문제 없이 상태 변경된 항목을 건너뜁니다.
     */
    @Bean
    @StepScope
    public JpaCursorItemReader<PaymentBatchItem> paymentBatchItemReader(
        @Value("#{jobParameters['groupBuyId']}") Long groupBuyId) {
        return new JpaCursorItemReaderBuilder<PaymentBatchItem>()
            .name("paymentBatchItemReader")
            .entityManagerFactory(entityManagerFactory)
            .queryString(
                "SELECT p FROM PaymentBatchItem p " +
                "WHERE p.groupBuyId = :groupBuyId AND p.status = :status " +
                "ORDER BY p.id ASC")
            .parameterValues(Map.of("groupBuyId", groupBuyId, "status", BatchItemStatus.PENDING))
            .build();
    }
}
