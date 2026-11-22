package com.payment.analysisservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.analysisservice.repository.AnalyticsSummaryRepository;
import com.payment.analysisservice.repository.SpendingRecordRepository;
import com.payment.common.domain.AnalyticsSummary;
import com.payment.common.domain.PeriodType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 매일 01:00 배치가 전일 기준 일·주·월 집계를 모두 다시 계산하는지 검증한다.
 * 이전에는 DAILY만 다시 계산해, 주·월 집계는 이벤트가 들어올 때만 갱신됐다.
 */
class SpendingAggregationServiceTest {

    private SpendingRecordRepository spendingRecordRepository;
    private AnalyticsSummaryRepository analyticsSummaryRepository;
    private PlatformTransactionManager transactionManager;
    private SpendingAggregationService service;

    @BeforeEach
    void setUp() {
        spendingRecordRepository = mock(SpendingRecordRepository.class);
        analyticsSummaryRepository = mock(AnalyticsSummaryRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        service = new SpendingAggregationService(spendingRecordRepository, analyticsSummaryRepository,
            new ObjectMapper(), new TransactionTemplate(transactionManager));
        when(analyticsSummaryRepository.findByMemberIdAndPeriodTypeAndPeriodStart(any(), any(), any()))
            .thenReturn(Optional.empty());
    }

    @Test
    void 전일이_속한_일_주_월_집계를_모두_다시_계산한다() {
        LocalDate wednesday = LocalDate.of(2026, 11, 18);
        when(spendingRecordRepository.findDistinctMemberIdsByCompletedAtBetween(any(), any()))
            .thenReturn(List.of(1L));

        service.aggregateFor(wednesday);

        ArgumentCaptor<AnalyticsSummary> saved = ArgumentCaptor.forClass(AnalyticsSummary.class);
        verify(analyticsSummaryRepository, times(3)).save(saved.capture());
        assertThat(saved.getAllValues())
            .extracting(AnalyticsSummary::getPeriodType, AnalyticsSummary::getPeriodStart)
            .containsExactlyInAnyOrder(
                tuple(PeriodType.DAILY, wednesday),
                tuple(PeriodType.WEEKLY, LocalDate.of(2026, 11, 16)),
                tuple(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)));
    }

    @Test
    void 회원마다_트랜잭션을_따로_열어_한_회원의_실패가_다른_회원_집계를_롤백시키지_않는다() {
        when(spendingRecordRepository.findDistinctMemberIdsByCompletedAtBetween(any(), any()))
            .thenReturn(List.of(1L, 2L));
        when(analyticsSummaryRepository.findByMemberIdAndPeriodTypeAndPeriodStart(eq(1L), any(), any()))
            .thenThrow(new DataIntegrityViolationException("duplicate summary"));

        service.aggregateFor(LocalDate.of(2026, 11, 18));

        verify(transactionManager, times(2)).getTransaction(any());
        verify(transactionManager, times(1)).rollback(any());
        verify(analyticsSummaryRepository, times(3)).save(any()); // 회원 2의 일·주·월
    }

    @Test
    void 대상_회원마다_집계한다() {
        when(spendingRecordRepository.findDistinctMemberIdsByCompletedAtBetween(any(), any()))
            .thenReturn(List.of(1L, 2L));

        service.aggregateFor(LocalDate.of(2026, 11, 18));

        verify(analyticsSummaryRepository, times(6)).save(any());
    }
}
