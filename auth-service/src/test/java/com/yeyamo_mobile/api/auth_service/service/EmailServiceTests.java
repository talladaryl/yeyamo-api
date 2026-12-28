package com.yeyamo_mobile.api.auth_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import com.yeyamo_mobile.api.auth_service.exception.ApiException;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

class EmailServiceTests {

    @Test
    void buildsPasswordResetEmailWithoutHardcodedExpiration() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        EmailService service = new EmailService(sender, properties(true));

        service.sendPasswordResetOtp("target@example.com", "123456", 7);

        verify(sender).send(message);
        message.saveChanges();
        assertThat(message.getSubject()).isEqualTo("Réinitialisation de votre mot de passe YeYamo");
        assertThat(message.getFrom()[0].toString()).contains("YeYamo", "sender@example.com");

        /*
         * AP 3.3 : le message est desormais un multipart/alternative -- une version
         * texte et une version HTML -- et non plus une seule chaine HTML.
         * `getContent().toString()` rendait donc « jakarta.mail.internet.MimeMultipart@... ».
         * La formule finale a change aussi : « Ne le partagez avec personne. »
         * remplace « Ne partagez jamais ce code », parce que le gabarit partage
         * ecrit la meme phrase dans les trois courriels a code.
         */
        String everything = flatten(message);
        assertThat(everything).contains("123456", "7 minutes", "Ne le partagez avec personne");
    }

    /**
     * Les deux versions d'un courriel, concatenees.
     *
     * <p><strong>La descente est RECURSIVE, et il le faut.</strong>
     * {@code MimeMessageHelper} en mode multipart construit trois niveaux
     * imbriques -- {@code mixed}, puis {@code related}, puis {@code alternative} --
     * avant d'arriver au texte. Une premiere version de ce test n'en descendait que
     * deux et concatenait donc « jakarta.mail.internet.MimeMultipart@... », ce qui
     * ne contenait evidemment ni le code ni le HTML.</p>
     *
     * <p>Les assertions portent sur l'ensemble : ce qui compte est que le code et
     * sa duree soient lisibles QUEL QUE SOIT le client. Les proprietes propres a
     * chaque version -- le code espace en texte, le bandeau et le rayon en HTML --
     * sont verifiees par {@code EmailTemplateIsFlatAndSafeTest}, au plus pres du
     * gabarit.</p>
     */
    private static String flatten(MimeMessage message) throws Exception {
        StringBuilder out = new StringBuilder();
        append(message.getContent(), out);
        return out.toString();
    }

    private static void append(Object part, StringBuilder out) throws Exception {
        if (part instanceof MimeMultipart multipart) {
            for (int index = 0; index < multipart.getCount(); index++) {
                append(multipart.getBodyPart(index).getContent(), out);
            }
            return;
        }
        out.append(part).append('\n');
    }

    /**
     * AP 3.3 - les deux versions existent, et le code est lisible dans chacune.
     *
     * <p>Un client qui refuse le HTML -- frequent pour un courriel contenant un
     * code -- doit pouvoir lire le code, pas une page vide.</p>
     */
    @Test
    void sendsBothAPlainTextAndAnHtmlVersion() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);

        new EmailService(sender, properties(true))
                .sendEmailVerificationOtp("target@example.com", "483915", 10);

        message.saveChanges();
        String everything = flatten(message);
        assertThat(everything).contains("<!doctype html>");
        assertThat(everything).contains("4 8 3 9 1 5");
        assertThat(everything).contains("YeYamo");
        assertThat(everything).doesNotContain("#ff6b35");
    }

    @Test
    void mapsSmtpFailureToPublicApplicationError() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("535 secret provider detail")).when(sender).send(any(MimeMessage.class));
        EmailService service = new EmailService(sender, properties(true));

        assertThatThrownBy(() -> service.sendEmailVerificationOtp("target@example.com", "123456", 10))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("EMAIL_DELIVERY_FAILED");
                    assertThat(error.getMessage()).doesNotContain("535", "secret");
                });
    }

    @Test
    void masksRecipientAndRequiresSenderWhenEnabled() {
        assertThat(EmailService.mask("target@example.com")).isEqualTo("ta***@example.com");
        assertThatThrownBy(() -> new EmailSenderProperties(true, "", "YeYamo"))
                .isInstanceOf(IllegalStateException.class);
    }

    private EmailSenderProperties properties(boolean enabled) {
        return new EmailSenderProperties(enabled, "sender@example.com", "YeYamo");
    }
}
