package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.service.VerificationTokens;
import java.time.*;
import org.junit.jupiter.api.Test;

class MemberDomainTests {
    @Test
    void emailHasOneCanonicalIdentity() {
        assertThat(EmailAddress.normalize(" USER@Example.COM ")).isEqualTo("user@example.com");
        for (String email : new String[] {"bad", "a@b", "a@b.c\nsecret", "a@-b.com"}) {
            assertThatThrownBy(() -> EmailAddress.normalize(email)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void verificationIsBoundToMemberGenerationExpiryAndOneUse() {
        Instant now = Instant.parse("2026-12-17T00:00:00Z");
        var member = new Member("id", "test@example.com", "테스트", "hash", false, now);
        var token = new EmailVerification(
                "token", member, "hash", member.issueVerification(), now.plusSeconds(900), "binding");
        assertThat(token.usable(member, now, "binding")).isTrue();
        assertThat(token.usable(member, now.plusSeconds(900), "binding")).isFalse();
        member.issueVerification();
        assertThat(token.usable(member, now, "binding")).isFalse();
        var current = new EmailVerification(
                "new", member, "hash2", member.verificationGeneration(), now.plusSeconds(900), "binding");
        current.consume(now);
        assertThat(current.usable(member, now, "binding")).isFalse();
        assertThat(member.investmentProfileConsent()).isFalse();
    }

    @Test
    void tokenHas256BitsAndOnlyItsDigestIsPersisted() {
        String first = VerificationTokens.create(), second = VerificationTokens.create();
        assertThat(first).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(second);
        assertThat(VerificationTokens.hash(first)).matches("[a-f0-9]{64}").doesNotContain(first);
    }
}
