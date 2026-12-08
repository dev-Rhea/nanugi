package com.payment.orderservice.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payment.common.domain.*;
import com.payment.common.dto.BillingRegistrationResult;
import com.payment.common.exception.CustomException;
import com.payment.orderservice.client.*;
import com.payment.orderservice.dto.request.*;
import com.payment.orderservice.event.OrderEventPublisher;
import com.payment.orderservice.repository.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class GroupBuyParticipantAuthorizationTest {
    GroupBuyRepository groups=mock(GroupBuyRepository.class);
    GroupBuyParticipantRepository people=mock(GroupBuyParticipantRepository.class);
    PaymentServiceClient payment=mock(PaymentServiceClient.class);
    ParticipantAccessService access=new ParticipantAccessService();
    GroupBuyService service=new GroupBuyService(groups,people,mock(MemberRepository.class),mock(ProductServiceClient.class),mock(OrderEventPublisher.class),access,payment);
    GroupBuy group;
    GroupBuyParticipant participant;
    String token;
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service,"internalServiceKey","internal");
        group=GroupBuy.builder().host(Member.builder().name("host").build()).productName("상품").productPrice(BigDecimal.TEN)
            .minParticipants(2).maxParticipants(5).recruitmentDeadline(LocalDateTime.now().plusDays(1)).build();
        ReflectionTestUtils.setField(group,"id",10L);
        participant=GroupBuyParticipant.builder().groupBuy(group).kakaoUuid("guest").nickname("Guest").build();
        group.addParticipant(participant); token=access.issue(participant);
        when(groups.findByShareTokenWithParticipants("share")).thenReturn(Optional.of(group));
        when(people.findByGroupBuyIdAndKakaoUuid(10L,"guest")).thenReturn(Optional.of(participant));
    }
    @Test void unauthorizedBillingRegistrationNeverCallsProvider() throws Exception {
        var request=new RegisterBillingKeyRequest();
        assertThatThrownBy(()->service.registerBillingKey("share","guest",request,null,"wrong")).isInstanceOf(CustomException.class);
        verifyNoInteractions(payment);
    }
    @Test void registrationStoresOnlyServerIssuedKeyAndCustomerAndHidesCredentials() throws Exception {
        var request=new RegisterBillingKeyRequest();
        ReflectionTestUtils.setField(request,"authKey","auth");
        ReflectionTestUtils.setField(request,"customerKey","customer_12345678901234567890");
        when(payment.issueBillingKey(eq("internal"),any())).thenReturn(new BillingRegistrationResult("server-issued-key","customer_12345678901234567890","provider-company","1234****5678"));
        var response=service.registerBillingKey("share","guest",request,null,token);
        assertThat(participant.getBillingKey()).isEqualTo("server-issued-key");
        assertThat(participant.getBillingCustomerKey()).isEqualTo("customer_12345678901234567890");
        assertThat(response.getCardCompany()).isEqualTo("provider-company");
        assertThat(response.getParticipantAccessToken()).isNull();
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(response)).doesNotContain("server-issued-key",token,"accessTokenHash");
    }
    @Test void anotherGuestCannotLeaveUsingOnlyPublicIdentifiers() {
        assertThatThrownBy(()->service.leaveGroupBuy("share","guest",null,null)).isInstanceOf(CustomException.class);
        verify(people,never()).delete(any());
        service.leaveGroupBuy("share","guest",null,token);
        verify(people).delete(participant);
    }
    @Test void unauthorizedGuestCannotOverwriteShippingAddress() {
        group.updateStatus(GroupBuyStatus.PAID); participant.markPaymentSuccess(BigDecimal.TEN,"payment",null);
        var delivery=new DeliveryService(groups,people,mock(GroupBuyDeliveryRepository.class),mock(DeliveryTrackingService.class),mock(OrderEventPublisher.class),access);
        assertThatThrownBy(()->delivery.submitShippingInfo("share","guest",new SubmitShippingInfoRequest(),null,null)).isInstanceOf(CustomException.class);
        assertThat(participant.isShippingInfoSubmitted()).isFalse();
    }
    @Test void confirmedPaymentReservationCannotBeCancelledWhileQueuedForPayment() {
        ReflectionTestUtils.setField(group.getHost(),"id",1L);
        group.updateStatus(GroupBuyStatus.CONFIRMED);
        when(groups.findByIdForUpdate(10L)).thenReturn(Optional.of(group));
        assertThatThrownBy(()->service.cancelGroupBuy(10L,1L)).isInstanceOf(CustomException.class);
        assertThat(group.getStatus()).isEqualTo(GroupBuyStatus.CONFIRMED);
    }
}
