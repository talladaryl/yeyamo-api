package com.yeyamo_mobile.api.auth_service.service;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import com.yeyamo.security.hardening.mail.YeyamoEmail;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;

@Service
public class EmailService {
    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final EmailSenderProperties properties;

    public EmailService(JavaMailSender mailSender, EmailSenderProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    public void sendEmailVerificationOtp(String email, String otp, int expirationMinutes) {
        send(email, "Votre code de vérification YeYamo",
                otpContent("Votre code de vérification", otp, expirationMinutes, false));
    }

    public void sendPasswordResetOtp(String email, String otp, int expirationMinutes) {
        send(email, "Réinitialisation de votre mot de passe YeYamo",
                otpContent("Réinitialisation de votre mot de passe", otp, expirationMinutes, true));
    }

    /**
     * Le code de suppression de compte.
     *
     * <p>Contenu distinct de {@code otpContent} : le message doit dire ce que
     * le code declenche, et inviter a changer de mot de passe si la demande ne
     * vient pas du titulaire — ce qu'un code de verification n'a pas a dire.</p>
     */
    public void sendAccountDeletionCode(String email, String code, int expirationMinutes) {
        send(email, "Votre code de suppression de compte YeYamo",
                new YeyamoEmail.Content("Suppression de votre compte",
                        java.util.List.of(
                                "Bonjour,",
                                "Vous avez demandé la suppression de votre compte YeYamo. Voici votre code de confirmation :",
                                "Ce code expire dans " + expirationMinutes + " minutes. Ne le partagez avec personne.",
                                "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message et changez votre mot de passe."),
                        code, null, null));
    }

    /**
     * Envoie un message au gabarit YeYamo, en deux versions (AP 3.3).
     *
     * <p>{@code multipart/alternative} : la version texte et la version HTML. Un
     * client qui refuse le HTML -- et c'est frequent pour un courriel contenant un
     * code -- doit pouvoir lire le code, pas une page vide.</p>
     */
    private void send(String to, String subject, YeyamoEmail.Content content) {
        if (!properties.deliveryEnabled()) {
            log.info("Email delivery disabled. recipient={} subject={}", mask(to), subject);
            return;
        }
        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.fromAddress(), properties.fromName()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(YeyamoEmail.text(content), YeyamoEmail.html(content));
            mailSender.send(message);
        } catch (MailException | MessagingException exception) {
            log.error("Email delivery failed. recipient={} errorType={}", mask(to), exception.getClass().getSimpleName());
            throw new ApiException("EMAIL_DELIVERY_FAILED",
                    "Impossible d'envoyer l'email pour le moment. Veuillez réessayer.",
                    HttpStatus.SERVICE_UNAVAILABLE);
        } catch (java.io.UnsupportedEncodingException exception) {
            throw new IllegalStateException("Invalid email sender name encoding", exception);
        }
    }

    static String mask(String email) {
        if (email == null || email.isBlank()) return "***";
        int separator = email.indexOf('@');
        if (separator <= 1) return "***" + (separator >= 0 ? email.substring(separator) : "");
        return email.substring(0, 2) + "***" + email.substring(separator);
    }

    /**
     * Le contenu d'un courriel a usage unique (AP 3.3).
     *
     * <p><strong>Ce qu'il y avait.</strong> Du HTML ecrit a la main, avec un
     * {@code <h1>} orange {@code #ff6b35} -- une couleur qui n'est le jeton
     * d'aucun theme : la marque YeYamo est rouge. Le code etait deja en grand et
     * espace, c'est la seule chose qui a ete gardee.</p>
     *
     * <p>Le code passe par {@code highlight} : le gabarit le pose sur un fond
     * {@code accentSoft}, en 34 points gras, avec 10 points d'espacement, ce qui
     * le rend recopiable chiffre par chiffre. La version texte l'espace aussi.</p>
     */
    private YeyamoEmail.Content otpContent(String title, String otp, int expirationMinutes,
            boolean passwordReset) {
        String purpose = passwordReset
                ? "Voici votre code de réinitialisation de mot de passe YeYamo :"
                : "Voici votre code de vérification YeYamo :";
        String closing = passwordReset
                ? "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message : votre mot de passe reste inchangé."
                : "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message.";
        return new YeyamoEmail.Content(title,
                java.util.List.of(
                        "Bonjour,",
                        purpose,
                        "Ce code expire dans " + expirationMinutes + " minutes. Ne le partagez avec personne.",
                        closing),
                otp, null, null);
    }
}
