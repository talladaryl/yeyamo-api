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

    java.util.function.Function<String, String> accountLanguage = email -> null;

    @org.springframework.beans.factory.annotation.Autowired
    void configureRecipients(com.yeyamo_mobile.api.auth_service.repository.UserRepository users,
            @org.springframework.beans.factory.annotation.Value("${yeyamo.services.user.url:http://user-service:8086}") String url,
            @org.springframework.beans.factory.annotation.Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String token) {
        var client = new com.yeyamo.security.hardening.mail.RecipientLanguageClient(url, token);
        accountLanguage = email -> users.findByEmail(email)
                .map(user -> client.apply(String.valueOf(user.getId()))).orElse(null);
    }

    static String requestLanguage() {
        var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs instanceof org.springframework.web.context.request.ServletRequestAttributes servlet) {
            String header = servlet.getRequest().getHeader("Accept-Language");
            if (header != null && header.length() <= 512) {
                try {
                    for (var range : java.util.Locale.LanguageRange.parse(header)) {
                        if (range.getWeight() == 0) continue;
                        String code = range.getRange().split("-", 2)[0];
                        if ("en".equals(code) || "fr".equals(code)) return code;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Malformed headers do not prevent registration.
                }
            }
        }
        return "fr";
    }

    private boolean englishFor(String email) {
        String language = accountLanguage.apply(email);
        return "en".equals(language == null ? requestLanguage() : language);
    }

    private void englishCode(String email, String title, String purpose, String code, int minutes, String closing) {
        var content = new YeyamoEmail.Content(title, java.util.List.of("Hello,", purpose), code,
                java.util.List.of("This code expires in " + minutes + (minutes == 1 ? " minute." : " minutes.")
                        + " Do not share it with anyone.", closing), null, null);
        send(email, title, content, "en");
    }

    public void sendEmailVerificationOtp(String email, String otp, int expirationMinutes) {
        if (englishFor(email)) {
            englishCode(email, "Your YeYamo verification code", "Here is your YeYamo verification code:", otp,
                    expirationMinutes, "If you did not request this code, ignore this message.");
            return;
        }
        send(email, "Votre code de vérification YeYamo",
                otpContent("Votre code de vérification", otp, expirationMinutes, false));
    }

    public void sendPasswordResetOtp(String email, String otp, int expirationMinutes) {
        if (englishFor(email)) {
            englishCode(email, "Reset your YeYamo password", "Here is your password reset code:", otp,
                    expirationMinutes, "If you did not request this code, ignore this message. Your password will stay the same.");
            return;
        }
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
        if (englishFor(email)) {
            englishCode(email, "Your YeYamo account deletion code", "You requested deletion of your YeYamo account. Here is your confirmation code:",
                    code, expirationMinutes, "If you did not request this, ignore this message and change your password.");
            return;
        }
        send(email, "Votre code de suppression de compte YeYamo",
                YeyamoEmail.Content.code("Suppression de votre compte",
                        "Vous avez demandé la suppression de votre compte YeYamo. "
                                + "Voici votre code de confirmation :",
                        code,
                        "Ce code expire dans " + expirationMinutes + " minutes. "
                                + "Ne le partagez avec personne.",
                        "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message "
                                + "et changez votre mot de passe."));
    }

    /**
     * Envoie un message au gabarit YeYamo, en deux versions (AP 3.3).
     *
     * <p>{@code multipart/alternative} : la version texte et la version HTML. Un
     * client qui refuse le HTML -- et c'est frequent pour un courriel contenant un
     * code -- doit pouvoir lire le code, pas une page vide.</p>
     */
    private void send(String to, String subject, YeyamoEmail.Content content) {
        send(to, subject, content, "fr");
    }

    private void send(String to, String subject, YeyamoEmail.Content content, String language) {
        if (!properties.deliveryEnabled()) {
            log.info("Email delivery disabled");
            return;
        }
        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.fromAddress(), properties.fromName()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(YeyamoEmail.text(content, language), YeyamoEmail.html(content, language));
            mailSender.send(message);
        } catch (MailException | MessagingException exception) {
            log.error("Email delivery failed. errorType={}", exception.getClass().getSimpleName());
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
                ? "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message : "
                        + "votre mot de passe reste inchangé."
                : "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message.";
        return YeyamoEmail.Content.code(title, purpose, otp,
                "Ce code expire dans " + expirationMinutes + " minutes. Ne le partagez avec personne.",
                closing);
    }
}
