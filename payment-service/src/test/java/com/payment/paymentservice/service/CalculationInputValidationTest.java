package com.payment.paymentservice.service;
import com.payment.common.domain.*;
import com.payment.common.exception.CustomException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class CalculationInputValidationTest {
    CalculationService service=new CalculationService();
    Settlement settlement(String total,String... ids){
        var s=Settlement.builder().title("test").totalAmount(total==null?null:new BigDecimal(total)).build();
        for(var id:ids)s.addParticipant(SettlementParticipant.builder().settlement(s).kakaoUuid(id).nickname(id).build());
        return s;
    }
    @Test void rejectsFractionalNonpositiveAndOversizedWonAmounts(){
        for(String total:new String[]{"100.50","0","-1","10000000000000"})
            assertThatThrownBy(()->service.calculateAmounts(settlement(total,"a","b"))).isInstanceOf(CustomException.class);
    }
    @Test void rejectsDuplicateParticipantIds(){
        assertThatThrownBy(()->service.calculateAmounts(settlement("10000","a","a"))).isInstanceOf(CustomException.class);
    }
    @Test void rejectsAnIncompletePermutationAndWrongRemainder(){
        var s=settlement("10000","a","b","c");
        assertThatThrownBy(()->service.applyLadderResult(s,List.of("a","a","c"),BigDecimal.ONE)).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->service.applyLadderResult(s,List.of("a","b"),BigDecimal.ONE)).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->service.applyLadderResult(s,List.of("a","b","c"),new BigDecimal("2"))).isInstanceOf(CustomException.class);
    }
    @Test void validPermutationsConserveTheWholeWonTotal(){
        var s=settlement("10000","a","b","c");service.applyLadderResult(s,List.of("c","a","b"),BigDecimal.ONE);
        assertThat(s.getParticipants().stream().map(SettlementParticipant::getTotalAmount).reduce(BigDecimal.ZERO,BigDecimal::add)).isEqualByComparingTo("10000");
    }
}
