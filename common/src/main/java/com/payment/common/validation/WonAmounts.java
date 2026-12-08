package com.payment.common.validation;
import java.math.BigDecimal;
import com.payment.common.exception.*;
public final class WonAmounts {
    private static final BigDecimal MAX=new BigDecimal("9999999999999");
    private WonAmounts(){}
    public static boolean valid(BigDecimal value){return value!=null&&value.signum()>0&&value.stripTrailingZeros().scale()<=0&&value.compareTo(MAX)<=0;}
    public static void require(BigDecimal value){if(!valid(value))throw new CustomException(CustomErrorCode.INVALID_REQUEST,"금액은 허용 범위의 양수 정수 원이어야 합니다.");}
}
