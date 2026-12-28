package com.yeyamo_mobile.api.auth_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

/**
 * AP 3.3 - le code a usage unique ne sort jamais du CORPS du message.
 *
 * <p><strong>Pourquoi c'est une exigence et pas un detail.</strong> L'objet d'un
 * courriel voyage en clair dans les en-tetes, il s'affiche dans la liste des
 * messages -- donc sur un ecran verrouille, en notification -- et il est conserve
 * par les passerelles anti-spam. Un journal, lui, part dans l'agregateur de logs,
 * ou il est lu par des gens qui n'ont aucune raison de voir un code de
 * reinitialisation, et conserve bien plus longtemps que la validite du code.</p>
 *
 * <p>Les trois courriels a code sont couverts : verification d'adresse,
 * reinitialisation de mot de passe, suppression de compte.</p>
 */
class OneTimeCodeNeverLeavesTheBodyTest {

    private static final String CODE = "483915";

    @Test
    @DisplayName("le code n'est dans aucun objet")
    void theCodeIsInNoSubject() throws Exception {
        for (Consumer<EmailService> send : sends()) {
            MimeMessage message = capture(send);
            assertThat(message.getSubject())
                    .as("un objet porte le code : %s", message.getSubject())
                    .doesNotContain(CODE);
        }
    }

    @Test
    @DisplayName("le code est bien dans le corps, lui")
    void theCodeIsInTheBody() throws Exception {
        for (Consumer<EmailService> send : sends()) {
            MimeMessage message = capture(send);
            String body = flatten(message.getContent());
            assertThat(body).as("le code doit etre lisible dans le message").contains(CODE);
            // Et espace, dans la version texte, pour se recopier chiffre par chiffre.
            assertThat(body).contains("4 8 3 9 1 5");
        }
    }

    /**
     * Rien dans les journaux, meme quand la livraison est coupee.
     *
     * <p>C'est le chemin le plus exposé : avec {@code deliveryEnabled = false},
     * {@code EmailService.send} ECRIT une ligne de journal au lieu d'envoyer. Si le
     * code devait fuiter quelque part, ce serait la -- et c'est le mode dans lequel
     * tourne tout environnement qui n'a pas de SMTP.</p>
     */
    @Test
    @DisplayName("le code n'est dans aucun journal, meme livraison coupee")
    void theCodeIsInNoLogLine() {
        Logger logger = (Logger) LoggerFactory.getLogger(EmailService.class);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
        Level previous = logger.getLevel();
        logger.setLevel(Level.TRACE);
        try {
            JavaMailSender sender = mock(JavaMailSender.class);
            // Livraison coupee : le service journalise au lieu d'envoyer.
            EmailService service = new EmailService(sender,
                    new EmailSenderProperties(false, "sender@example.com", "YeYamo"));

            service.sendEmailVerificationOtp("target@example.com", CODE, 10);
            service.sendPasswordResetOtp("target@example.com", CODE, 10);
            service.sendAccountDeletionCode("target@example.com", CODE, 10);

            assertThat(captured.list).isNotEmpty();
            for (ILoggingEvent event : captured.list) {
                String line = event.getFormattedMessage();
                assertThat(line).as("une ligne de journal porte le code : %s", line)
                        .doesNotContain(CODE);
                // Et l'adresse reste masquee, comme ailleurs.
                assertThat(line).doesNotContain("target@example.com");
            }
        } finally {
            logger.setLevel(previous);
            logger.detachAppender(captured);
        }
    }

    /* ---------------- montage ---------------- */

    private static List<Consumer<EmailService>> sends() {
        return List.of(
                service -> service.sendEmailVerificationOtp("target@example.com", CODE, 10),
                service -> service.sendPasswordResetOtp("target@example.com", CODE, 10),
                service -> service.sendAccountDeletionCode("target@example.com", CODE, 10));
    }

    private static MimeMessage capture(Consumer<EmailService> send) throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);

        send.accept(new EmailService(sender,
                new EmailSenderProperties(true, "sender@example.com", "YeYamo")));

        message.saveChanges();
        return message;
    }

    /** La descente est recursive : MimeMessageHelper imbrique mixed, related, alternative. */
    private static String flatten(Object part) throws Exception {
        if (part instanceof MimeMultipart multipart) {
            StringBuilder out = new StringBuilder();
            for (int index = 0; index < multipart.getCount(); index++) {
                out.append(flatten(multipart.getBodyPart(index).getContent()));
            }
            return out.toString();
        }
        return String.valueOf(part) + "\n";
    }
}
