package com.payment.paymentservice.dto.request;

import com.payment.common.domain.Bank;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class UpdateSettlementRequest {

    @jakarta.validation.constraints.NotBlank
    private String title;
    @com.payment.common.validation.WonAmount
    private BigDecimal totalAmount;
    private LocalDateTime settlementDate;
    private Bank receiverBank;
    private String receiverAccountNumber;
    private String receiptImageUrl;
    private String storeName;
    @jakarta.validation.Valid
    private List<CreateSettlementRequest.ParticipantRequest> participants;
}
