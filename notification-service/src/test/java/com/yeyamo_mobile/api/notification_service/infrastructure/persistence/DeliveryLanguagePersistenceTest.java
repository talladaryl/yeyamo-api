package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;

import com.yeyamo_mobile.api.notification_service.domain.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryLanguagePersistenceTest {
    @Test void retryKeepsPrivateChannelTextAndLegacyBodyRemainsReadable() {
        var text = new Notification.DeliveryText("en", new RenderedTemplate("Email only", "Private text"), null);
        var notification = new Notification(UUID.randomUUID(), UUID.randomUUID(), "TICKET_CONFIRMED",
                "5", "Confirmed", "In app", "{}", Instant.now(), null, text);
        var restored = JpaNotificationAdapter.decodeBody(JpaNotificationAdapter.encodeBody(notification));
        assertEquals(text, restored.channels());
        assertEquals("In app", restored.inApp());
        assertNull(JpaNotificationAdapter.decodeBody("Legacy body").channels());
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(notification);
        assertFalse(json.contains("Email only"));
        assertFalse(json.contains("Private text"));
    }
}
