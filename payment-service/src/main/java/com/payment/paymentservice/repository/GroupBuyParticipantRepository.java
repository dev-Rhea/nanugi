package com.payment.paymentservice.repository;

import com.payment.common.domain.GroupBuyParticipant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 결제 요청 이벤트에는 빌링키를 싣지 않으므로, 일괄 결제 직전에 참가자의 빌링키를
 * 공유 DB에서 읽는다(BillingKeyConverter가 복호화).
 */
public interface GroupBuyParticipantRepository extends JpaRepository<GroupBuyParticipant, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<GroupBuyParticipant> findByIdAndGroupBuy_Id(Long participantId, Long groupBuyId);

    List<GroupBuyParticipant> findAllByGroupBuy_Id(Long groupBuyId);
}
