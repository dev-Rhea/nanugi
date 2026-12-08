package com.payment.paymentservice.service;
import com.payment.common.domain.*;
import com.payment.common.exception.CustomException;
import com.payment.paymentservice.payment.PaymentGateway;
import com.payment.paymentservice.repository.GroupBuyParticipantRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ParticipantPaymentAuthorizationTest {
    @Test void delayedPaymentRequestCannotChargeACancelledGroup() {
        var gateway=mock(PaymentGateway.class); var repo=mock(GroupBuyParticipantRepository.class);
        var group=GroupBuy.builder().host(Member.builder().name("host").build()).productName("상품").productPrice(BigDecimal.TEN)
            .minParticipants(1).maxParticipants(3).recruitmentDeadline(LocalDateTime.now().plusDays(1)).build();
        ReflectionTestUtils.setField(group,"id",1L); group.updateStatus(GroupBuyStatus.CANCELLED);
        var participant=GroupBuyParticipant.builder().groupBuy(group).nickname("participant").kakaoUuid("uuid").build();
        when(repo.findById(2L)).thenReturn(Optional.of(participant));
        assertThatThrownBy(()->new ParticipantPaymentExecutor(gateway,repo).executeParticipantPayment(1L,2L,"billing","ORDER",BigDecimal.TEN,"상품"))
            .isInstanceOf(CustomException.class);
        verifyNoInteractions(gateway);
    }
}
