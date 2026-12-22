package com.imhear.backend.domain.notification.service;

public enum NotificationError {
    DEVICES,
    PUSH_DISABLED,
    INVALID,
    LIMIT,
    DUPLICATE;

    public String code() {
        return "NOTIFICATION_" + name();
    }
}
