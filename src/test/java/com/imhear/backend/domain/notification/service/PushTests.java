package com.imhear.backend.domain.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.notification.repository.PushStore;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.util.*;
import org.junit.jupiter.api.Test;

class PushTests {
    @Test
    void onlyPushServiceOriginsAndPaths() {
        String token = "abcdABCD_01234567890";
        assertThat(WebPush.allowed("https://fcm.googleapis.com/fcm/send/" + token))
                .isTrue();
        assertThat(WebPush.allowed("https://web.push.apple.com/" + token)).isTrue();
        assertThat(WebPush.allowed("https://updates.push.services.mozilla.com/wpush/v2/" + token))
                .isTrue();
        assertThat(WebPush.allowed("https://abc.notify.windows.com/w/?token=" + token))
                .isTrue();
        for (var bad : List.of(
                "https://127.0.0.1/",
                "http://web.push.apple.com/",
                "https://fcm.googleapis.com:8443/fcm/send/",
                "https://fcm.googleapis.com@localhost/fcm/send/",
                "https://fcm.googleapis.com.evil.com/fcm/send/",
                "https://fcm.googleapis.com/fcm/send/../",
                "https://web.push.apple.com/%2F",
                "https://web.push.apple.com/#")) {
            assertThat(WebPush.allowed(bad + token)).isFalse();
        }
    }

    @Test
    void signatureUsesProviderAudience() throws Exception {
        var pair = new ECKeyGenerator(Curve.P_256).generate();
        var point = new byte[65];
        point[0] = 4;
        System.arraycopy(pair.getX().decode(), 0, point, 1, 32);
        System.arraycopy(pair.getY().decode(), 0, point, 33, 32);
        var push = new WebPush(
                Base64.getUrlEncoder().withoutPadding().encodeToString(point),
                pair.getD().toString(),
                "https://example.org");
        var jwt = push.token("https://web.push.apple.com");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://web.push.apple.com");
        assertThat(jwt.verify(new com.nimbusds.jose.crypto.ECDSAVerifier(pair.toPublicJWK())))
                .isTrue();
    }

    @Test
    void expiredDeviceDeletedAfterOneAttempt() throws Exception {
        var push = mock(WebPush.class);
        var store = mock(PushStore.class);
        var task = new PushStore.Task("device", "item", "synthetic");
        when(push.publicKey()).thenReturn("test");
        when(store.pending()).thenReturn(List.of(task, task));
        when(store.claim(task)).thenReturn(true, false);
        when(push.send("synthetic")).thenReturn(410);
        new PushWorker(push, store).deliver();
        verify(push).send("synthetic");
        verify(store).expire(task);
    }
}
