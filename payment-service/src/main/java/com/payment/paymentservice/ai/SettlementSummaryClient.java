package com.payment.paymentservice.ai;

@FunctionalInterface
public interface SettlementSummaryClient {
    String generate(String settlementFacts);
}
