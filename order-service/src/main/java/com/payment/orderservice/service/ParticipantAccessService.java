package com.payment.orderservice.service;
import com.payment.common.domain.GroupBuyParticipant;
import com.payment.common.exception.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
@Service
public class ParticipantAccessService {
    private final SecureRandom random = new SecureRandom();
    public String issue(GroupBuyParticipant participant) {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        participant.assignAccessTokenHash(hash(token));
        return token;
    }
    public void require(GroupBuyParticipant participant, Long memberId, String token) {
        if (memberId != null && participant.getMember() != null && memberId.equals(participant.getMember().getId())) return;
        if (token != null && token.length() == 43 && participant.getAccessTokenHash() != null &&
            MessageDigest.isEqual(hash(token).getBytes(StandardCharsets.US_ASCII), participant.getAccessTokenHash().getBytes(StandardCharsets.US_ASCII))) return;
        throw new CustomException(CustomErrorCode.FORBIDDEN);
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
