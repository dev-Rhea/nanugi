package com.payment.orderservice.service;
import com.payment.common.domain.GroupBuyParticipant;
import com.payment.common.exception.CustomException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class ParticipantAccessServiceTest {
    ParticipantAccessService access = new ParticipantAccessService();
    @Test void tokensAreRandomHashedAndScopedToParticipant() {
        var a = GroupBuyParticipant.builder().kakaoUuid("a").nickname("A").build();
        var b = GroupBuyParticipant.builder().kakaoUuid("b").nickname("B").build();
        String token = access.issue(a);
        assertThat(token).hasSize(43);
        assertThat(a.getAccessTokenHash()).hasSize(64).isNotEqualTo(token);
        assertThatCode(() -> access.require(a, null, token)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.require(b, null, token)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> access.require(a, null, null)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> access.require(a, 99L, "wrong")).isInstanceOf(CustomException.class);
    }
}
