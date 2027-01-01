package com.yeyamo_mobile.api.notification_service.infrastructure.channel;

import com.yeyamo.security.hardening.mail.YeyamoEmail;
import com.yeyamo_mobile.api.notification_service.domain.*;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.*;
import com.yeyamo_mobile.api.notification_service.infrastructure.template.JpaTemplateAdapter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TicketEmailLanguageTest {
    @Test void englishV19AfterReadUsesEmailTemplateAndNoQrPayload() throws Exception {
        String migration;
        try (var stream = getClass().getResourceAsStream("/db/migration/V19__english_templates_and_ticket_confirmed.sql")) {
            migration = new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8);
        }
        String row = migration.lines().filter(line -> line.contains("'TICKET_CONFIRMED', 'EMAIL', 'en'"))
                .findFirst().orElseThrow();
        String[] values = row.split("', '");
        var template = mock(TemplateEntity.class);
        when(template.getSubjectTemplate()).thenReturn(values[4]);
        when(template.getBodyTemplate()).thenReturn(values[5].substring(0, values[5].lastIndexOf("')")));
        var repository = mock(SpringTemplateRepository.class);
        when(repository.findByEventTypeAndChannelAndLocaleAndActiveTrue("TICKET_CONFIRMED", NotificationChannel.EMAIL, "en"))
                .thenReturn(Optional.of(template));
        var rendered = new JpaTemplateAdapter(repository).render("TICKET_CONFIRMED", NotificationChannel.EMAIL,
                "en", Map.of("eventTitle", "Sample", "qrCode", "NEVER_INCLUDE_QR_PAYLOAD"));
        var notification = new Notification(UUID.randomUUID(), UUID.randomUUID(), "TICKET_CONFIRMED", "5",
                "App title", "App body", "{}", Instant.now(), null, new Notification.DeliveryText("en", rendered, null));
        var read = notification.read(Instant.now());
        var content = EmailChannelSender.content(read);
        assertEquals("Your ticket for \"Sample\" is confirmed", content.title());
        String html = YeyamoEmail.html(content, read.deliveryText().language());
        assertTrue(html.contains("My tickets"));
        assertTrue(html.contains("Settings &gt; Notifications"));
        assertFalse(html.contains("App body"));
        assertFalse(html.contains("NEVER_INCLUDE_QR_PAYLOAD"));
        assertFalse(html.contains("data:image"));
    }
}
