package com.payment.analysisservice.consumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.analysisservice.repository.SpendingRecordRepository;
import com.payment.analysisservice.service.SpendingAggregationService;
import com.payment.common.exception.InvalidEventPayloadException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class RequiredEventFieldsTest {
    @Test void incompleteCompletedEventsAreSkippedBeforeDatabaseAccess() {
        var mapper=new ObjectMapper().findAndRegisterModules();
        var records=mock(SpendingRecordRepository.class); var aggregation=mock(SpendingAggregationService.class);
        assertThatThrownBy(()->new GroupBuyEventConsumer(mapper,records,aggregation)
            .handleGroupBuyCompleted("{\"groupBuyId\":1,\"hostId\":2,\"completedAt\":\"2026-12-08T12:00:00\"}"))
            .isInstanceOf(InvalidEventPayloadException.class);
        assertThatThrownBy(()->new SettlementEventConsumer(mapper,records,aggregation)
            .handleSettlementCompleted("{\"settlementId\":1,\"hostId\":2,\"completedAt\":\"2026-12-08T12:00:00\"}"))
            .isInstanceOf(InvalidEventPayloadException.class);
        verifyNoInteractions(records,aggregation);
    }
}
