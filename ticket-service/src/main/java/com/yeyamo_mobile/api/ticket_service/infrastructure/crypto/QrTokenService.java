package com.yeyamo_mobile.api.ticket_service.infrastructure.crypto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import io.jsonwebtoken.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class QrTokenService {
    
    private static final Logger logger = LoggerFactory.getLogger(QrTokenService.class);
    
    private final SpringTicketQrCredentialRepository credentialRepository;
    private final Map<String, KeyPair> keyStore = new ConcurrentHashMap<>();
    private volatile String currentKeyId;
    private final int tokenTtlDays;
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    public QrTokenService(
            SpringTicketQrCredentialRepository credentialRepository,
            @Value("${yeyamo.tickets.qr.token-ttl-days:30}") int tokenTtlDays) {
        this(credentialRepository, tokenTtlDays, "", "", "", "");
    }

    @Autowired
    public QrTokenService(
            SpringTicketQrCredentialRepository credentialRepository,
            @Value("${yeyamo.tickets.qr.token-ttl-days:30}") int tokenTtlDays,
            /*
             * F3.3 : SUBSTITUANT IMBRIQUE, comme booking le fait depuis toujours.
             *
             * <p><strong>Le defaut ferme.</strong> Ces trois proprietes n'etaient
             * declarees NULLE PART -- il n'existe aucun `ticket-service.properties`
             * dans cloud-conf-yeyamo -- et la forme simple `${...:}` ne retombe
             * PAS sur une variable d'environnement du meme nom. Les variables
             * {@code TICKET_QR_PRIVATE_KEY_BASE64} et
             * {@code TICKET_QR_PUBLIC_KEY_BASE64} etaient donc bien transmises au
             * conteneur ({@code docker-compose.production.yml:197-198}) et ne se
             * liaient a rien : la liaison relachee de Spring aurait attendu
             * {@code YEYAMO_TICKETS_QR_PRIVATE_KEY_BASE64}.</p>
             *
             * <p><strong>La consequence.</strong> Les cles etant vides,
             * {@code initializeKeys} partait dans sa branche de GENERATION et
             * fabriquait une paire RSA neuve a chaque demarrage. Tout redemarrage
             * de ticket-service rendait donc INVERIFIABLES les QR deja emis : leur
             * `kid` n'existait plus dans le magasin en memoire.</p>
             *
             * <p>La forme imbriquee est celle de
             * {@code BookingQrTokenService.java:48}, qui fonctionne : le repli va
             * chercher la variable d'environnement par son nom.</p>
             */
            @Value("${yeyamo.tickets.qr.key-id:${TICKET_QR_KEY_ID:}}") String configuredKeyId,
            @Value("${yeyamo.tickets.qr.private-key-base64:${TICKET_QR_PRIVATE_KEY_BASE64:}}") String privateKeyBase64,
            @Value("${yeyamo.tickets.qr.public-key-base64:${TICKET_QR_PUBLIC_KEY_BASE64:}}") String publicKeyBase64,
            /**
             * Les profils actifs, pour interdire la generation en production (F3.3).
             *
             * <p>Lus ainsi plutot que par un {@code Environment} injecte : un
             * {@code @Value} se teste sans contexte Spring, et ce constructeur est
             * deja appele directement par plusieurs tests.</p>
             */
            @Value("${spring.profiles.active:}") String activeProfiles) {
        this.credentialRepository = credentialRepository;
        this.tokenTtlDays = tokenTtlDays;
        initializeKeys(configuredKeyId, privateKeyBase64, publicKeyBase64, activeProfiles);
    }
    
    /**
     * Charge la cle de signature, ou ECHOUE en production (F3.3).
     *
     * <p><strong>Pourquoi l'echec est obligatoire en production.</strong> La
     * generation de repli fabrique une paire neuve a chaque demarrage. Un billet
     * emis avant un redemarrage porte dans son en-tete le `kid` de l'ancienne
     * cle, qui n'existe plus : son QR devient inverifiable, et la personne se
     * presente a l'entree avec un billet paye que le scan refuse. Mieux vaut un
     * service qui ne demarre pas -- le defaut se voit tout de suite, et aucun
     * billet n'est emis entre-temps.</p>
     *
     * <p><strong>La generation reste permise hors production</strong>, pour qu'un
     * poste de developpement et la suite de tests n'aient pas besoin d'une vraie
     * paire de cles.</p>
     *
     * <p><strong>La cle n'est JAMAIS journalisee</strong>, ni en entier, ni en
     * partie, ni sa longueur -- seuls son existence et son identifiant le sont. Le
     * message d'echec nomme les VARIABLES a renseigner, jamais leur contenu.</p>
     */
    private void initializeKeys(String configuredKeyId, String privateKeyBase64, String publicKeyBase64,
            String activeProfiles) {
        if (privateKeyBase64.isBlank() || publicKeyBase64.isBlank()) {
            if (isProduction(activeProfiles)) {
                throw new IllegalStateException(
                        "TICKET_QR_PRIVATE_KEY_BASE64 et TICKET_QR_PUBLIC_KEY_BASE64 sont obligatoires en "
                                + "production : sans elles, une paire de cles serait generee a chaque "
                                + "demarrage et tous les QR de billets deja emis deviendraient "
                                + "inverifiables.");
            }
            logger.warn("event=TICKET_QR_KEY_GENERATED reason=NO_CONFIGURED_KEY profile=non-production");
        }
        try {
            if (!privateKeyBase64.isBlank() && !publicKeyBase64.isBlank()) {
                KeyFactory factory = KeyFactory.getInstance("RSA");
                PrivateKey privateKey = factory.generatePrivate(
                    new java.security.spec.PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyBase64))
                );
                PublicKey publicKey = factory.generatePublic(
                    new java.security.spec.X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64))
                );
                String keyId = configuredKeyId.isBlank() ? "configured-key" : configuredKeyId;
                keyStore.put(keyId, new KeyPair(publicKey, privateKey));
                currentKeyId = keyId;
                logger.info("Loaded persistent QR signing key: {}", keyId);
                return;
            }
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            
            String keyId = "key-" + Instant.now().toString().substring(0, 10);
            KeyPair keyPair = generator.generateKeyPair();
            
            keyStore.put(keyId, keyPair);
            currentKeyId = keyId;
            
            logger.info("Initialized QR token signing key: {}", keyId);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            /*
             * F3.3. Une cle PRESENTE mais invalide -- base64 abime, mauvais format
             * d'encodage -- arrete le demarrage, et sans jamais afficher la cle. Le
             * message ne porte que le nom des variables et la nature de l'erreur.
             */
            throw new IllegalStateException(
                    "TICKET_QR_PRIVATE_KEY_BASE64 ou TICKET_QR_PUBLIC_KEY_BASE64 n'est pas une cle RSA "
                            + "valide encodee en base64 (" + e.getClass().getSimpleName() + ").", e);
        }
    }
    
    /**
     * Si ce service tourne en PRODUCTION (F3.3).
     *
     * <p>La liste des profils est lue telle que Spring la rend : des noms separes
     * par des virgules. {@code prod} est celui que pose
     * {@code docker-compose.production.yml} ; {@code production} est accepte aussi,
     * parce qu'une variante de nom ne doit pas RELACHER la regle.</p>
     *
     * <p>Aucun profil du tout vaut « pas la production » : c'est l'etat d'un poste
     * de developpement et de la suite de tests.</p>
     */
    static boolean isProduction(String activeProfiles) {
        if (activeProfiles == null || activeProfiles.isBlank()) {
            return false;
        }
        for (String profile : activeProfiles.split(",")) {
            String name = profile.trim().toLowerCase(java.util.Locale.ROOT);
            if ("prod".equals(name) || "production".equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Le billet courant, pour comparer la version du jeton a la sienne (T2-C 9.1).
     *
     * <p>Injecte par mutateur et {@code required = false} : absent, la comparaison
     * est inactive et le comportement d'avant est conserve a l'identique. Elle
     * n'est jamais CONTOURNEE -- un depot present qui ne trouve pas le billet
     * laisse passer, parce que le controle de credential, lui, a deja eu
     * lieu.</p>
     */
    private SpringTicketRepository ticketVersions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTicketVersions(SpringTicketRepository value) { this.ticketVersions = value; }

    public String generateQrToken(TicketEntity ticket) {
        String tokenId = UUID.randomUUID().toString();
        KeyPair keyPair = keyStore.get(currentKeyId);
        
        if (keyPair == null) {
            throw new IllegalStateException("No active signing key available");
        }
        
        Instant now = Instant.now();
        Instant expiration = now.plus(tokenTtlDays, ChronoUnit.DAYS);
        
        // Build JWT with minimal claims (no PII)
        String token = Jwts.builder()
            .header()
                .add("kid", currentKeyId)
                .add("typ", "JWT")
                .and()
            .id(tokenId)
            .subject(ticket.getId().toString())
            .issuer("ticket-service")
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiration))
            .claim("evt", ticket.getEventId())
            .claim("typ", "TICKET_QR")
            // T2-C 9.1 : la version du billet, et non plus la constante 1. Un
            // billet qui n'a jamais change de main vaut 1 -- exactement ce que
            // portent les jetons deja emis, donc aucun QR existant n'est
            // invalide.
            .claim("ver", ticket.qrVersion())
            .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
            .compact();
        
        // Store credential (hash only for security)
        TicketQrCredentialEntity credential = credentialRepository.findByTicketId(ticket.getId())
            .orElseGet(TicketQrCredentialEntity::new);
        credential.setTicketId(ticket.getId());
        credential.setTokenId(tokenId);
        credential.setTokenHash(hashToken(token));
        credential.setKeyId(currentKeyId);
        credential.setExpiresAt(expiration);
        credential.setRevokedAt(null);
        
        credentialRepository.save(credential);
        
        logger.debug("Generated QR token for ticket: {} with token ID: {}", ticket.getId(), tokenId);
        
        return token;
    }
    
    public QrValidationResult validateQrToken(String token, String expectedEventId) {
        try {
            String keyId = readKeyId(token);
            KeyPair verificationKey = keyStore.get(keyId);
            if (verificationKey == null) {
                return QrValidationResult.failure("INVALID", "Unknown signing key");
            }

            // Resolve the public key from kid so tokens remain valid after key rotation.
            JwtParser parser = Jwts.parser()
                .verifyWith(verificationKey.getPublic())
                .requireIssuer("ticket-service")
                .build();
            
            Jws<Claims> jws = parser.parseSignedClaims(token);
            Claims claims = jws.getPayload();
            
            // Extract claims
            String tokenId = claims.getId();
            String ticketIdStr = claims.getSubject();
            String tokenEventId = claims.get("evt", String.class);
            String tokenType = claims.get("typ", String.class);

            if (!"TICKET_QR".equals(tokenType) || tokenId == null || ticketIdStr == null) {
                return QrValidationResult.failure("INVALID", "Invalid token claims");
            }
            
            // Verify event match
            if (!expectedEventId.equals(tokenEventId)) {
                logger.warn("Event mismatch: expected={}, got={}", expectedEventId, tokenEventId);
                return QrValidationResult.failure("WRONG_EVENT", "Token is for different event");
            }
            
            // Check revocation in database
            var credential = credentialRepository.findByTokenId(tokenId);
            
            if (credential.isEmpty()) {
                logger.warn("Token ID not found in database: {}", tokenId);
                return QrValidationResult.failure("INVALID", "Token not found");
            }

            UUID ticketId = UUID.fromString(ticketIdStr);
            if (!credential.get().getTicketId().equals(ticketId)
                    || !credential.get().getKeyId().equals(keyId)
                    || !constantTimeEquals(credential.get().getTokenHash(), hashToken(token))) {
                return QrValidationResult.failure("INVALID", "Token credential mismatch");
            }
            
            if (credential.get().isRevoked()) {
                logger.warn("Token revoked: {}", tokenId);
                return QrValidationResult.failure("REVOKED", "Token has been revoked");
            }
            
            if (credential.get().isExpired()) {
                logger.warn("Token expired: {}", tokenId);
                return QrValidationResult.failure("EXPIRED", "Token has expired");
            }

            /*
             * T2-C 9.1. La version du jeton doit etre celle du billet.
             *
             * <p>Le remplacement de la ligne de `ticket_qr_credentials` suffisait
             * deja a refuser un ancien jeton -- son `tokenId` n'est plus trouve --
             * mais ce controle-ci rend le refus EXPLICITE et audite : apres un
             * changement de titulaire, l'ancien QR est refuse pour la vraie
             * raison, pas comme un jeton inconnu. Un jeton sans revendication
             * `ver` vaut 1, comme tous ceux deja emis.
             *
             * <p>Le controle vit ici, et nulle part ailleurs : c'est le seul
             * endroit ou un jeton est verifie.</p>
             */
            Integer tokenVersion = claims.get("ver", Integer.class);
            Integer currentVersion = ticketVersions == null ? null
                    : ticketVersions.findById(ticketId).map(TicketEntity::qrVersion).orElse(null);
            if (currentVersion != null && (tokenVersion == null ? 1 : tokenVersion) != currentVersion.intValue()) {
                logger.warn("Token version mismatch for ticket {}: token={} current={}",
                        ticketId, tokenVersion, currentVersion);
                return QrValidationResult.failure("REVOKED", "Ticket has been transferred");
            }
            
            // Success
            return QrValidationResult.success(ticketId);
            
        } catch (ExpiredJwtException e) {
            logger.warn("JWT expired: {}", e.getMessage());
            return QrValidationResult.failure("EXPIRED", "Token has expired");
        } catch (JwtException e) {
            logger.error("JWT validation failed: {}", e.getMessage());
            return QrValidationResult.failure("INVALID", "Invalid token signature");
        } catch (Exception e) {
            logger.error("Unexpected error validating QR token", e);
            return QrValidationResult.failure("INVALID", "Token validation error");
        }
    }
    
    public void revokeQrToken(UUID ticketId) {
        credentialRepository.findByTicketId(ticketId).ifPresent(credential -> {
            credential.revoke();
            credentialRepository.save(credential);
            logger.info("Revoked QR token for ticket: {}", ticketId);
        });
    }
    
    private String readKeyId(String token) throws Exception {
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new JwtException("Malformed JWT");
        }
        byte[] header = Base64.getUrlDecoder().decode(parts[0]);
        return objectMapper.readTree(header).path("kid").asText(null);
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.US_ASCII),
            actual.getBytes(StandardCharsets.US_ASCII)
        );
    }
    
    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
    
    private String bytesToHex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) {
            result.append(String.format("%02x", b));
        }
        return result.toString();
    }
    
    // Result class
    public static class QrValidationResult {
        private final boolean valid;
        private final UUID ticketId;
        private final String errorCode;
        private final String errorMessage;
        
        private QrValidationResult(boolean valid, UUID ticketId, String errorCode, String errorMessage) {
            this.valid = valid;
            this.ticketId = ticketId;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }
        
        public static QrValidationResult success(UUID ticketId) {
            return new QrValidationResult(true, ticketId, null, null);
        }
        
        public static QrValidationResult failure(String errorCode, String errorMessage) {
            return new QrValidationResult(false, null, errorCode, errorMessage);
        }
        
        public boolean isValid() { return valid; }
        public UUID getTicketId() { return ticketId; }
        public String getErrorCode() { return errorCode; }
        public String getErrorMessage() { return errorMessage; }
    }
}
