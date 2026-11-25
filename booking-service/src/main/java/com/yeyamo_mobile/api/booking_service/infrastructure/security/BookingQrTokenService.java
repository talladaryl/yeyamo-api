package com.yeyamo_mobile.api.booking_service.infrastructure.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.booking_service.domain.BookingException;

/**
 * Le jeton de contrôle d'une réservation, signé.
 *
 * <p>Forme : {@code YYB1.<charge utile>.<signature>}, où la charge utile est
 * {@code bookingId|slotId|émis_le} en Base64 URL et la signature un HMAC-SHA256 de
 * cette charge utile. Le préfixe est <strong>distinct</strong> de celui des billets :
 * le scanner sait ainsi, sans deviner, s'il tient un billet d'événement ou une
 * réservation, et appelle la bonne route.</p>
 *
 * <p><strong>Pourquoi signer, et pas simplement afficher la référence.</strong>
 * {@code bookings.reference} est lisible et courte — donc devinable, et recopiable. Un
 * jeton signé ne peut être fabriqué sans le secret du service : un QR modifié est
 * rejeté, et le partenaire ne peut pas valider une réservation qui n'existe pas.</p>
 *
 * <p>Le secret est lu par la variable d'environnement <strong>{@code BOOKING_QR_SECRET}</strong>
 * (propriété {@code yeyamo.bookings.qr.secret}). Sans elle, la génération et le
 * contrôle sont refusés en 503 plutôt que signés avec une valeur par défaut — un
 * secret par défaut serait un secret public.</p>
 */
@Component
public class BookingQrTokenService {

    /** Préfixe de version. Les billets d'événement portent le leur. */
    public static final String PREFIX = "YYB1.";
    /** Longueur minimale du secret, en octets. */
    private static final int MINIMUM_SECRET_BYTES = 32;

    private final byte[] secret;

    public BookingQrTokenService(
            @Value("${yeyamo.bookings.qr.secret:${BOOKING_QR_SECRET:}}") String secret) {
        this.secret = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
    }

    /** Vrai quand le service est configuré pour signer. */
    public boolean configured() {
        return secret.length >= MINIMUM_SECRET_BYTES;
    }

    /**
     * Le contenu à encoder dans le QR d'une réservation confirmée.
     *
     * @throws BookingException 503 {@code DEPENDENCY_UNAVAILABLE} si le secret n'est
     *     pas configuré : mieux vaut aucun QR qu'un QR non vérifiable.
     */
    public String issue(UUID bookingId, UUID slotId) {
        requireSecret();
        String payload = bookingId + "|" + slotId + "|" + Instant.now().getEpochSecond();
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return PREFIX + encoded + "." + sign(encoded);
    }

    /**
     * Lit un jeton et rend ce qu'il désigne, ou rien s'il est illisible ou modifié.
     *
     * <p>Aucune exception pour un jeton invalide : le scanner doit afficher
     * « invalide » et continuer, pas tomber en erreur.</p>
     */
    public Optional<Parsed> read(String token) {
        requireSecret();
        if (token == null || !token.startsWith(PREFIX)) {
            return Optional.empty();
        }
        String[] parts = token.substring(PREFIX.length()).split("\\.");
        if (parts.length != 2) {
            return Optional.empty();
        }
        // Comparaison a temps constant : une comparaison naive laisse deviner la
        // signature octet par octet.
        if (!MessageDigest.isEqual(sign(parts[0]).getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            String[] fields = payload.split("\\|");
            if (fields.length != 3) {
                return Optional.empty();
            }
            return Optional.of(new Parsed(UUID.fromString(fields[0]), UUID.fromString(fields[1]),
                    Instant.ofEpochSecond(Long.parseLong(fields[2]))));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private void requireSecret() {
        if (!configured()) {
            throw new BookingException("DEPENDENCY_UNAVAILABLE",
                    "Le secret de signature des QR n'est pas configure", 503);
        }
    }

    private String sign(String encodedPayload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(encodedPayload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("Impossible de signer le jeton de reservation", failure);
        }
    }

    /** Ce qu'un jeton désigne. */
    public record Parsed(UUID bookingId, UUID slotId, Instant issuedAt) {}
}
