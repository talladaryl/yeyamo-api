package com.yeyamo_mobile.api.notification_service.infrastructure.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo.security.hardening.mail.YeyamoEmail;
import com.yeyamo_mobile.api.notification_service.domain.Notification;

class EmailChannelSenderTest {
    @Test
    void masksRecipient() {
        assertThat(EmailChannelSender.mask("target@example.com")).isEqualTo("ta***@example.com");
    }

    @Test
    void requiresSenderWhenDeliveryIsEnabled() {
        assertThatThrownBy(() -> new EmailSenderProperties(true, null, "YeYamo"))
                .isInstanceOf(IllegalStateException.class);
    }

    /**
     * AP 3.3 - l'apercu d'un message prive ne peut pas devenir du balisage.
     *
     * <p>Le chemin est reel : le modele du message prive est
     * <code>{{actorName}} : {{bodyPreview}}</code>, et {@code bodyPreview} est
     * ecrit par la personne qui envoie le message. Tant que ce canal envoyait du
     * TEXTE BRUT, cela n'avait aucune consequence ; le passage au HTML en cree une,
     * et c'est pour cela que ce test existe sur CE chemin-ci, et pas seulement sur
     * le gabarit.</p>
     */
    @Test
    @DisplayName("un apercu de message contenant du HTML est echappe sur ce chemin")
    void aMessagePreviewCannotInjectHtml() {
        Notification notification = new Notification(UUID.randomUUID(), UUID.randomUUID(),
                "messaging.message.sent", "u1", "Nouveau message",
                "Daryl : <script>alert(1)</script>", "{}", Instant.now(), null);

        String html = YeyamoEmail.html(EmailChannelSender.content(notification));

        assertThat(html).doesNotContain("<script>");
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(html).contains("Daryl :");
    }

    /** Le titre rendu par le modele devient le titre du courriel, tel quel. */
    @Test
    @DisplayName("le canal ne reecrit ni le titre ni le corps")
    void theChannelRewritesNothing() {
        Notification notification = new Notification(UUID.randomUUID(), UUID.randomUUID(),
                "BOOKING_CONFIRMED", "u1", "Réservation confirmée",
                "C’est confirmé. Votre réservation est bien enregistrée, bon séjour !",
                "{}", Instant.now(), null);

        YeyamoEmail.Content content = EmailChannelSender.content(notification);

        assertThat(content.title()).isEqualTo("Réservation confirmée");
        assertThat(content.paragraphs()).containsExactly(notification.body());
        assertThat(YeyamoEmail.text(content)).contains("Réservation confirmée", "bon séjour");
    }
}
