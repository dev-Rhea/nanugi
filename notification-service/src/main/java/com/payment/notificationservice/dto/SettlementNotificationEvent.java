package com.payment.notificationservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@JsonIgnoreProperties(ignoreUnknown = true)
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SettlementNotificationEvent {

    private String eventId;
    private String bank;
    private String accountNumber;
    private String summary;
    private Long settlementId;
    private Long hostId;
    private String hostName;
    private String shareToken;
    private List<ParticipantInfo> participants;

    public void useLegacyEventId(String fallback) {
        if (eventId == null || eventId.isBlank()) eventId = fallback;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ParticipantInfo {
        private String uuid;
        private String nickname;
        private BigDecimal amount;
    }
}
