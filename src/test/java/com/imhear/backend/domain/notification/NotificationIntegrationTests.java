package com.imhear.backend.domain.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.imhear.backend.domain.member.config.MemberPersistenceConfiguration;
import com.imhear.backend.domain.member.domain.Member;
import com.imhear.backend.domain.member.repository.MemberRepository;
import com.imhear.backend.domain.notification.dto.Inbox;
import com.imhear.backend.domain.notification.repository.NotificationStore;
import com.imhear.backend.domain.notification.repository.PushStore;
import com.imhear.backend.domain.order.dto.OrderDraft;
import com.imhear.backend.domain.order.repository.DraftStore;
import com.imhear.backend.domain.order.repository.JpaExecutionStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
@SpringBootTest(
        classes = {MemberPersistenceConfiguration.class, NotificationStore.class, PushStore.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "member.enabled=true",
            "member.db-url=${MEMBER_TEST_DB_URL:jdbc:mysql://127.0.0.1:13316/imhear_member_test}"
        })
class NotificationIntegrationTests {
    @Autowired
    NotificationStore store;

    @Autowired
    PushStore devices;

    @Test
    void deviceClaimsAndTransfersNeverLeakAcrossMembers() {
        String owner = member(), other = member(), endpoint = "https://web.push.apple.com/" + uuid();
        assertThat(devices.register(owner, endpoint)).isTrue();
        assertThat(devices.register(owner, endpoint)).isTrue();
        devices.remove(other, endpoint);
        assertThat(devices.active(owner, endpoint)).isTrue();
        store.add(owner, new Inbox.NewRule("005930", "BELOW", 100L));
        store.trigger("005930", 100, Instant.now());
        var task = devices.pending().stream()
                .filter(t -> endpoint.equals(t.endpoint()))
                .findFirst()
                .orElseThrow();
        assertThat(devices.claim(task)).isTrue();
        assertThat(devices.claim(task)).isFalse();
        assertThat(devices.register(other, endpoint)).isTrue();
        devices.expire(task);
        assertThat(devices.active(owner, endpoint)).isFalse();
        assertThat(devices.active(other, endpoint)).isTrue();
        assertThat(devices.claim(task)).isFalse();
        devices.remove(other, endpoint);
    }

    @Autowired
    MemberRepository members;

    @Autowired
    DraftStore drafts;

    @Autowired
    JpaExecutionStore executions;

    final Instant now = Instant.parse("2026-12-22T01:00:00Z");

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    String member() {
        String id = uuid();
        var owner = new Member(id, id + "@example.test", "테스트", false, now);
        owner.activate(now);
        members.saveAndFlush(owner);
        return id;
    }

    @Test
    void pricesAreOneShotAndOwnerScoped() {
        String id = member(), other = member();
        var input = new Inbox.NewRule("005930", "ABOVE", 100L);
        assertThat(store.add(id, input)).isEqualTo(NotificationStore.Creation.CREATED);
        assertThat(store.add(id, input)).isEqualTo(NotificationStore.Creation.DUPLICATE);
        store.delete(other, store.get(id).rules().getFirst().id());
        store.trigger("005930", 99, now);
        assertThat(store.get(id).rules()).hasSize(1);
        store.trigger("005930", 100, now);
        store.trigger("005930", 101, now);
        assertThat(store.get(id).rules()).isEmpty();
        assertThat(store.get(id).items()).hasSize(1);
        String item = store.get(id).items().getFirst().id();
        store.read(other, item);
        assertThat(store.get(id).unreadCount()).isOne();
        assertThat(store.get(other).items()).isEmpty();
        store.read(id, item);
        assertThat(store.get(id).unreadCount()).isZero();
    }

    @Test
    void orderDeliveryHonorsSettingsAndIsIdempotent() {
        String id = member();
        for (boolean enabled : List.of(false, true)) {
            store.update(id, new Inbox.Settings(enabled, true, false, List.of("005930")));
            assertThat(store.get(id).watched()).containsExactly("005930");
            String account = uuid();
            var draft = new OrderDraft(
                    uuid(), account, "005930", "BUY", "LIMIT", "3000", "2", "3000", "6000", now, now.plusSeconds(60));
            String key = drafts.saveOrGet(id, uuid(), draft).draftId();
            assertThat(executions.claim(id, account, key, uuid(), now)).isTrue();
            executions.finish(id, account, key, "ACCEPTED", "0000123", now.plusSeconds(1));
            store.orders();
            store.orders();
            assertThat(store.get(id).unreadCount()).isEqualTo(enabled ? 1 : 0);
        }
        store.read(id, null);
        assertThat(store.get(id).unreadCount()).isZero();
    }
}
