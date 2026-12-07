package com.payment.paymentservice.controller;

import com.payment.paymentservice.dto.response.SettlementResponse;
import com.payment.paymentservice.service.SettlementSummaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/settlements/{id}/summary")
@RequiredArgsConstructor
public class SettlementSummaryController {
    private final SettlementSummaryService service;

    @PostMapping
    public SettlementSummaryService.SummaryResult generate(@PathVariable Long id,
        @AuthenticationPrincipal Long memberId) {
        return service.generate(id, memberId);
    }

    @PutMapping
    public SettlementResponse select(@PathVariable Long id, @AuthenticationPrincipal Long memberId,
        @RequestBody SummarySelection request) {
        return service.select(id, memberId, request.summary());
    }

    public record SummarySelection(String summary) {}
}
