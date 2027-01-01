package com.yeyamo_mobile.api.notification_service.application;

import java.util.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.yeyamo_mobile.api.notification_service.application.port.*;
import com.yeyamo_mobile.api.notification_service.domain.*;

class NotificationUsesRecipientLanguageTest {
    @Test void profileWinsOverSenderAndStaleChannelPreference() {
        var repo = mock(NotificationRepositoryPort.class);
        var prefs = mock(PreferenceRepositoryPort.class);
        var templates = mock(TemplatePort.class);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(prefs.find("5")).thenReturn(Optional.of(new NotificationPreference(
                "5", true, true, true, "test@example.org", "device", "fr", true, Instant.now())));
        when(templates.render(anyString(), any(), anyString(), anyMap())).thenAnswer(i ->
                new RenderedTemplate(i.getArgument(2) + "-" + i.getArgument(1), "body"));
        var service = new NotificationApplicationService(repo, prefs, templates,
                mock(DeliveryRepositoryPort.class), mock(DevicePushTokenRepositoryPort.class));
        service.languages = id -> "5".equals(id) ? "en" : "fr";
        var event = new NotificationIntent(UUID.randomUUID(), "TICKET_CONFIRMED", "5", null,
                Map.of("actorId", "4", "language", "fr"), "{}");
        var saved = service.create(event).orElseThrow();
        assertEquals("en-IN_APP", saved.title());
        assertEquals("en-EMAIL", saved.deliveryText().email().subject());
        assertEquals("en-PUSH", saved.deliveryText().push().subject());
        assertEquals("en", saved.read(Instant.now()).deliveryText().language());
        assertEquals("{}", saved.dataJson());
        service.languages = id -> "fr";
        assertEquals("fr-IN_APP", service.create(event).orElseThrow().title());
    }
}
