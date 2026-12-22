package com.imhear.backend.domain.notification.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.notification.dto.Inbox;
import com.imhear.backend.domain.notification.repository.NotificationStore;
import com.imhear.backend.domain.notification.repository.PushStore;
import com.imhear.backend.global.error.BusinessException;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationServiceTest {
    @Test
    void unsupportedAndDuplicateSymbolsNeverReachStorage() {
        var store = mock(NotificationStore.class);
        var service = new NotificationService(store);
        assertThrows(BusinessException.class, () -> service.add("owner", new Inbox.NewRule("999999", "ABOVE", 1L)));
        assertThrows(
                BusinessException.class,
                () -> service.update("owner", new Inbox.Settings(true, true, true, List.of("005930", "005930"))));
        verifyNoInteractions(store);
    }

    @Test
    void disabledPushAndInvalidEndpointsNeverReachStorage() {
        var store = mock(PushStore.class);
        var service = new PushService(store, mock(WebPush.class));
        assertThrows(BusinessException.class, () -> service.subscribe("owner", "https://web.push.apple.com/test"));
        assertThrows(BusinessException.class, () -> service.remove("owner", "invalid"));
        verifyNoInteractions(store);
    }
}
