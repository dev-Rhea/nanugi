package com.payment.common.validation;
import jakarta.validation.*;
import java.lang.annotation.*;
import java.math.BigDecimal;
@Target({ElementType.FIELD,ElementType.PARAMETER,ElementType.RECORD_COMPONENT,ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy=WonAmount.Validator.class)
public @interface WonAmount {
    String message() default "금액은 허용 범위의 양수 정수 원이어야 합니다.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
    class Validator implements ConstraintValidator<WonAmount,BigDecimal>{
        public boolean isValid(BigDecimal value,ConstraintValidatorContext context){return WonAmounts.valid(value);}
    }
}
