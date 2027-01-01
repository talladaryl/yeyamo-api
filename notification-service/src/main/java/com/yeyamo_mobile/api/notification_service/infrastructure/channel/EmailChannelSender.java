package com.yeyamo_mobile.api.notification_service.infrastructure.channel;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import com.yeyamo.security.hardening.mail.YeyamoEmail;
import com.yeyamo_mobile.api.notification_service.application.port.ChannelSender;
import com.yeyamo_mobile.api.notification_service.domain.Delivery;
import com.yeyamo_mobile.api.notification_service.domain.Notification;
import com.yeyamo_mobile.api.notification_service.domain.NotificationChannel;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;

/**
 * Le canal courriel (AP 3.3).
 *
 * <p><strong>Ce qu'il envoyait.</strong> {@code helper.setText(notification.body(),
 * false)} : du texte brut, sans bandeau, sans titre, sans pied de page. Le
 * {@code false} disait explicitement \u00ab ceci n'est pas du HTML \u00bb.</p>
 *
 * <p><strong>Ce qu'il envoie.</strong> Un {@code multipart/alternative} : la
 * version HTML du gabarit {@link YeyamoEmail}, et la version texte a cote. Le
 * client choisit ; un client qui refuse le HTML lit un message ecrit pour etre lu
 * tel quel, pas une page vide.</p>
 *
 * <p><strong>Attention a l'echappement.</strong> Le corps d'une notification
 * contient du texte ECRIT PAR DES UTILISATEURS -- {@code bodyPreview} d'un
 * message prive, {@code conversationTitle} d'un groupe. En texte brut cela ne
 * posait aucun probleme ; en HTML, une balise ecrite dans un message deviendrait
 * du balisage. {@code YeyamoEmail} echappe tout ce qui entre, et le test
 * {@code EmailTemplateIsFlatAndSafeTest} le verifie sur ce chemin precis.</p>
 */
@Component
public class EmailChannelSender implements ChannelSender {

    private static final Logger log = LoggerFactory.getLogger(EmailChannelSender.class);

    private final JavaMailSender mail;
    private final EmailSenderProperties properties;

    public EmailChannelSender(JavaMailSender m, EmailSenderProperties p) {
        mail = m;
        properties = p;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(Delivery delivery, Notification notification) {
        String destination = delivery.destination();
        if (destination == null || destination.isBlank()) {
            throw new IllegalArgumentException("Email destination is missing");
        }
        if (!properties.deliveryEnabled()) {
            log.info("Email delivery disabled");
            return;
        }
        var rendered = notification.deliveryText();
        String language = rendered == null ? "fr" : rendered.language();
        YeyamoEmail.Content content = content(notification);
        try {
            var message = mail.createMimeMessage();
            // `true` : message multipart. C'est ce qui permet les deux versions.
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.fromAddress(), properties.fromName()));
            helper.setTo(destination);
            helper.setSubject(content.title());
            // L'ordre compte : le texte d'abord, le HTML ensuite. C'est celui que
            // MimeMessageHelper attend, et le dernier est celui que les clients
            // capables preferent.
            helper.setText(YeyamoEmail.text(content, language), YeyamoEmail.html(content, language));
            mail.send(message);
        } catch (MailException | MessagingException e) {
            log.error("Email delivery failed. errorType={}", e.getClass().getSimpleName());
            throw new IllegalStateException("EMAIL_DELIVERY_FAILED", e);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("Invalid email sender name encoding", e);
        }
    }

    /**
     * Le contenu du gabarit, a partir de la notification.
     *
     * <p>Le titre et le corps viennent du modèle dédié au courriel, ou du texte historique : ce canal ne
     * reecrit rien. Pas de bouton -- une adresse web vers l'application mobile
     * n'existe pas encore, et un bouton qui ne mene nulle part est pire que pas de
     * bouton du tout.</p>
     */
    static YeyamoEmail.Content content(Notification notification) {
        var email = notification.deliveryText() == null ? null : notification.deliveryText().email();
        return new YeyamoEmail.Content(email == null ? notification.title() : email.subject(),
                List.of(email == null ? notification.body() : email.body()),
                null, List.of(), null, null);
    }

    static String mask(String email) {
        int separator = email.indexOf('@');
        if (separator <= 1) return "***" + (separator >= 0 ? email.substring(separator) : "");
        return email.substring(0, 2) + "***" + email.substring(separator);
    }
}
