package com.yeyamo_mobile.api.auth_service.service;

import java.util.Properties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;

class EmailUsesRecipientLanguageTest {
    private static String flatten(Object content) throws Exception {
        if (!(content instanceof jakarta.mail.Multipart parts)) return String.valueOf(content);
        var body = new StringBuilder();
        for (int i = 0; i < parts.getCount(); i++) body.append(flatten(parts.getBodyPart(i).getContent()));
        return body.toString();
    }

    @Test void registrationUsesRequestAndExistingAccountUsesRecipient() throws Exception {
        var sender = mock(JavaMailSender.class);
        var message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        var service = new EmailService(sender, new EmailSenderProperties(true, "sender@example.org", "YeYamo"));
        var request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "en-GB,en;q=0.9,fr;q=0.5");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            service.sendEmailVerificationOtp("test@example.org", "123456", 5);
            assertEquals("Your YeYamo verification code", message.getSubject());
            String text = flatten(message.getContent());
            assertTrue(text.contains("Hello,"));
            assertTrue(text.contains("123456"));
            assertTrue(text.contains("lang=\"en\""));
            assertFalse(text.contains("Bonjour"));
            assertFalse(text.contains("Paramètres"));
            assertFalse(text.contains("QR"));
            service.accountLanguage = email -> "fr";
            service.sendEmailVerificationOtp("test@example.org", "123456", 5);
            assertEquals("Votre code de vérification YeYamo", message.getSubject());
            service.sendPasswordResetOtp("test@example.org", "123456", 5);
            assertTrue(message.getSubject().startsWith("Réinitialisation"));
            service.accountLanguage = email -> "en";
            service.sendAccountDeletionCode("test@example.org", "123456", 5);
            assertEquals("Your YeYamo account deletion code", message.getSubject());
            assertFalse(message.getSubject().contains("123456"));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test void malformedOrUnsupportedHeadersFallBackWithoutChangingTheRequest() {
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertEquals("fr", EmailService.requestLanguage());
            request.addHeader("Accept-Language", "invalid;q=bad");
            assertEquals("fr", EmailService.requestLanguage());
            request.removeHeader("Accept-Language");
            request.addHeader("Accept-Language", "en;q=0,fr;q=0.8");
            assertEquals("fr", EmailService.requestLanguage());
            request.removeHeader("Accept-Language");
            request.addHeader("Accept-Language", "de,en-US;q=0.8,fr;q=0.2");
            assertEquals("en", EmailService.requestLanguage());
            assertEquals("de,en-US;q=0.8,fr;q=0.2", request.getHeader("Accept-Language"));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
