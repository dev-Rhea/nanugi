package com.payment.paymentservice.controller;

import com.payment.paymentservice.dto.request.RemittanceRequest;
import com.payment.paymentservice.dto.response.RemittanceResponse;
import com.payment.paymentservice.service.RemittanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/remittance")
@RequiredArgsConstructor
public class RemittanceController {

    private final RemittanceService remittanceService;

    /**
     * 정산 참여자 송금 처리
     * POST /api/remittance/participants/{participantId}
     */
    @PostMapping("/participants/{participantId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<RemittanceResponse> remit(
        @AuthenticationPrincipal Long memberId,
        @PathVariable Long participantId
    ) {
        RemittanceRequest request = new RemittanceRequest(participantId);
        RemittanceResponse response = remittanceService.processRemittance(memberId, request);
        return ResponseEntity.ok(response);
    }
}
