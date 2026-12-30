package com.yeyamo_mobile.api.ticket_service;

import com.yeyamo_mobile.api.ticket_service.infrastructure.security.QrSigningKeyManager;
import com.yeyamo_mobile.api.ticket_service.infrastructure.security.QrTokenService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.security.KeyPair;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test QR token security features
 */
/**
 * La signature des QR de la pile HERITEE de billetterie.
 *
 * <p><strong>F3.3 : ce test ne passe plus par le contexte Spring, et c'est
 * necessaire.</strong> Les deux classes qu'il eprouve --
 * {@code infrastructure/security/QrTokenService} et son
 * {@code QrSigningKeyManager} -- appartiennent a la pile heritee, desormais
 * entierement conditionnee a {@code @Profile("legacy-ticket-api")}. Elles etaient
 * les deux seules a ne pas l'etre : elles etaient donc creees en production pour
 * n'etre injectees nulle part, et {@code init()} generait une paire RSA 2048 a
 * chaque demarrage, pour rien.</p>
 *
 * <p><strong>Pourquoi pas {@code @ActiveProfiles("legacy-ticket-api")}.</strong>
 * Parce que ce profil est INDEMARRABLE. Les deux {@code UserTicketController} --
 * celui de {@code interfaces/rest} et celui de {@code presentation/controller} --
 * portent le meme nom de classe, donc le meme nom de bean par defaut. Activer le
 * profil fait echouer le contexte sur
 * {@code ConflictingBeanDefinitionException: ... bean name 'userTicketController'
 * ... conflicts with existing ...}. La pile heritee n'est donc pas seulement
 * dormante : elle ne peut pas demarrer.</p>
 *
 * <p>Construire les deux classes directement est donc la seule voie, et c'est
 * aussi la plus juste : elles ne dependent de rien d'autre que d'elles-memes, et
 * la signature se verifie sans base ni serveur.</p>
 */
class QrTokenSecurityTest {

    private final QrSigningKeyManager keyManager = newKeyManager();
    private final QrTokenService qrTokenService = new QrTokenService(keyManager);

    /** Le gestionnaire de cles, amorce comme Spring le ferait. */
    private static QrSigningKeyManager newKeyManager() {
        QrSigningKeyManager manager = new QrSigningKeyManager();
        // `@PostConstruct` n'est pas appele hors contexte : on l'appelle ici.
        manager.init();
        return manager;
    }
    
    @Test
    void testGenerateValidToken() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        QrTokenService.QrTokenData tokenData = qrTokenService.generateToken(ticketId, eventId, 365);
        
        assertThat(tokenData.token()).isNotNull();
        assertThat(tokenData.tokenId()).isNotNull();
        assertThat(tokenData.tokenHash()).isNotNull();
        assertThat(tokenData.keyId()).isNotNull();
        assertThat(tokenData.expiresAt()).isAfter(Instant.now());
    }
    
    @Test
    void testValidateValidToken() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        QrTokenService.QrTokenData tokenData = qrTokenService.generateToken(ticketId, eventId, 365);
        
        QrTokenService.TokenValidationResult result = qrTokenService.validateToken(tokenData.token());
        
        assertThat(result.isValid()).isTrue();
        assertThat(result.getTicketId()).isEqualTo(ticketId);
        assertThat(result.getEventId()).isEqualTo(eventId);
        assertThat(result.getTokenId()).isEqualTo(tokenData.tokenId());
    }
    
    @Test
    void testValidateTamperedToken() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        QrTokenService.QrTokenData tokenData = qrTokenService.generateToken(ticketId, eventId, 365);
        
        // Tamper with the token
        String tamperedToken = tokenData.token().substring(0, tokenData.token().length() - 10) + "XXXXXXXXXX";
        
        QrTokenService.TokenValidationResult result = qrTokenService.validateToken(tamperedToken);
        
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).isIn("Invalid signature", "Malformed token", "Validation failed");
    }
    
    @Test
    void testValidateExpiredToken() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        // Create an expired token (expires 1 day ago)
        String tokenId = UUID.randomUUID().toString();
        String keyId = keyManager.getCurrentKeyId();
        Instant now = Instant.now();
        Instant expiry = now.minus(1, ChronoUnit.DAYS);
        
        String expiredToken = Jwts.builder()
                .setId(tokenId)
                .setSubject(ticketId)
                .claim("eventId", eventId)
                .setIssuedAt(Date.from(now.minus(2, ChronoUnit.DAYS)))
                .setExpiration(Date.from(expiry))
                .setHeaderParam("kid", keyId)
                .signWith(keyManager.getCurrentPrivateKey(), SignatureAlgorithm.RS256)
                .compact();
        
        QrTokenService.TokenValidationResult result = qrTokenService.validateToken(expiredToken);
        
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).contains("expired");
    }
    
    @Test
    void testValidateTokenWithWrongKey() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        // Create token signed with different key
        KeyPair wrongKeyPair = Keys.keyPairFor(SignatureAlgorithm.RS256);
        
        String tokenId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Instant expiry = now.plus(365, ChronoUnit.DAYS);
        
        String tokenWithWrongKey = Jwts.builder()
                .setId(tokenId)
                .setSubject(ticketId)
                .claim("eventId", eventId)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(expiry))
                .setHeaderParam("kid", "wrong-key-id")
                .signWith(wrongKeyPair.getPrivate(), SignatureAlgorithm.RS256)
                .compact();
        
        QrTokenService.TokenValidationResult result = qrTokenService.validateToken(tokenWithWrongKey);
        
        assertThat(result.isValid()).isFalse();
    }
    
    @Test
    void testTokenHashIsConsistent() {
        String token = "test-token-123";
        
        String hash1 = qrTokenService.hashToken(token);
        String hash2 = qrTokenService.hashToken(token);
        
        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).hasSize(64); // SHA-256 produces 64 hex characters
    }
    
    @Test
    void testTokenDoesNotContainPersonalData() {
        String ticketId = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        
        QrTokenService.QrTokenData tokenData = qrTokenService.generateToken(ticketId, eventId, 365);
        
        // Token should not contain user name, email, phone, etc.
        String token = tokenData.token();
        assertThat(token).doesNotContain("@");
        assertThat(token).doesNotContain("user");
        assertThat(token).doesNotContain("name");
        assertThat(token).doesNotContain("email");
        assertThat(token).doesNotContain("phone");
    }
}
