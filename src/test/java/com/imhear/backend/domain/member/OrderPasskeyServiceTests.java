package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.domain.PasskeyState;
import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.domain.member.repository.PasskeyStateStore;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.domain.member.service.PasskeyAccountService;
import com.imhear.backend.global.error.BusinessException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

class OrderPasskeyServiceTests {
    private final PasskeyStateStore states = mock(PasskeyStateStore.class);
    private final PasskeyAccountService accounts = mock(PasskeyAccountService.class);
    private final AuthRateLimiter limits = mock(AuthRateLimiter.class);
    private final OrderPasskeyService orders = new OrderPasskeyService(
            states, accounts, limits, new PasskeySettings("localhost", "http://localhost", "http://localhost", "test"));

    @Test
    void issuesShortLivedUvChallengeAndConsumesBeforeCheckingSignature() {
        var choices = List.of(Map.of("type", "public-key", "id", "id"));
        when(accounts.credentialChoices("member")).thenReturn(choices);
        var options = orders.options("member", "session", "buy");
        var saved = ArgumentCaptor.forClass(PasskeyState.class);
        verify(states).put(eq("order"), eq(options.ceremonyId()), saved.capture(), eq(Duration.ofSeconds(60)));
        var state = saved.getValue();
        assertThat(state.kind()).isEqualTo(PasskeyState.Kind.ORDER);
        assertThat(state.binding()).matches("[a-f0-9]{64}");
        assertThat(options.publicKey())
                .containsEntry("allowCredentials", choices)
                .containsEntry("challenge", state.challenge())
                .containsEntry("userVerification", "required");
        when(states.consume("order", options.ceremonyId(), state.binding())).thenReturn(state);
        var credential = new ObjectMapper().createObjectNode().put("id", "id");
        orders.verify("member", "session", "buy", options.ceremonyId(), credential);
        var sequence = inOrder(limits, states, accounts);
        sequence.verify(limits).checkOrderPasskey("member", false);
        sequence.verify(limits).checkOrderPasskey("member", true);
        sequence.verify(states).consume("order", options.ceremonyId(), state.binding());
        sequence.verify(accounts).verifyOrderCredential("member", credential.toString(), state.challenge());
    }

    @Test
    void refusesMissingBindingOrCredentialsBeforeSavingChallenge() {
        assertThatThrownBy(() -> orders.options("member", null, "buy")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.options("member", "session", "")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.options("member", "session", "buy")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(states);
    }
}
