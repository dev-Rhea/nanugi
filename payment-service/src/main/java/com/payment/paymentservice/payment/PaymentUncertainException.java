package com.payment.paymentservice.payment;

/** 승인 결과가 불명확하므로 실패 확정·새 주문 승인 대신 동일 주문으로 조회/재시도한다. */
public class PaymentUncertainException extends RuntimeException {
    public PaymentUncertainException() { super("PG payment result is uncertain; retry the same orderId"); }
}
