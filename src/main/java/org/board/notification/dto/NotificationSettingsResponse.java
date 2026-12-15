package org.board.notification.dto;

import com.fasterxml.jackson.annotation.JsonValue;
import org.board.notification.domain.NotificationType;

import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;

/** 모든 알림 종류의 현재 값(docs/39). `{"COMMENT": true, "REPLY": true, "MENTION": true}` 모양이다. */
public record NotificationSettingsResponse(@JsonValue Map<NotificationType, Boolean> settings) {

    public static NotificationSettingsResponse fromDisabled(Collection<NotificationType> disabled) {
        Map<NotificationType, Boolean> settings = new EnumMap<>(NotificationType.class);
        for (NotificationType type : NotificationType.values()) {
            settings.put(type, !disabled.contains(type));
        }
        return new NotificationSettingsResponse(settings);
    }
}
