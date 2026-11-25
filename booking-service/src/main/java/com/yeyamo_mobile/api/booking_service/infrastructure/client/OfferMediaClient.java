package com.yeyamo_mobile.api.booking_service.infrastructure.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.booking_service.domain.BookingException;

/**
 * Vérifie que les images d'une offre sont bien celles du partenaire, et utilisables.
 *
 * <p>Même contrat que {@code MediaOwnershipClient} d'event-service, dont ce client est
 * la copie pour les offres : chaque image doit <strong>exister</strong>, appartenir à
 * l'appelant, être une image, et être <strong>prête</strong>. Sans cela, une offre
 * publique afficherait un cadre vide, ou l'image de quelqu'un d'autre.</p>
 *
 * <p>La route lue est {@code GET /internal/media/{id}/summary}, protégée par
 * l'en-tête {@code X-Internal-Token} et vérifiée par {@code InternalServiceTokenFilter}
 * (shared-lib, {@code com.yeyamo.security.hardening}).</p>
 */
@Component
public class OfferMediaClient {
    private static final Logger log = LoggerFactory.getLogger(OfferMediaClient.class);

    private final RestClient client;
    private final String internalToken;

    public OfferMediaClient(
            @Value("${yeyamo.services.media-service.url:http://media-service:8080}") String baseUrl,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /**
     * Refuse l'écriture si une image n'est pas utilisable par ce propriétaire.
     *
     * @throws BookingException 422 {@code OFFER_MEDIA_INVALID} avec les identifiants
     *     refusés, ou 503 {@code DEPENDENCY_UNAVAILABLE} si media-service ne répond
     *     pas — jamais une acceptation à l'aveugle. Une liste vide ne déclenche aucun
     *     appel.
     */
    public void requireOwnedImages(List<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        List<String> refused = new ArrayList<>();
        for (UUID mediaId : mediaIds.stream().distinct().toList()) {
            MediaSummary summary = find(mediaId);
            if (summary == null
                    || !ownerUserId.equals(summary.ownerId())
                    || !"IMAGE".equals(summary.mediaType())
                    || !"PUBLIC".equals(summary.visibility())) {
                refused.add(mediaId.toString());
            }
        }
        if (!refused.isEmpty()) {
            throw new BookingException("OFFER_MEDIA_INVALID",
                    "Une des images ne peut pas etre utilisee : " + String.join(", ", refused));
        }
    }

    private MediaSummary find(UUID mediaId) {
        if (internalToken == null || internalToken.isBlank()) {
            throw unavailable();
        }
        try {
            return client.get()
                    .uri("/internal/media/{id}/summary", mediaId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(MediaSummary.class);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            // Une image inexistante est un refus, pas une panne.
            return null;
        } catch (RuntimeException failure) {
            log.warn("event=OFFER_MEDIA_UNAVAILABLE mediaId={} reason={}", mediaId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private BookingException unavailable() {
        return new BookingException("DEPENDENCY_UNAVAILABLE",
                "Le service des medias est momentanement indisponible");
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    /** `visibility` est dérivée par media-service : `PUBLIC` quand le média est prêt. */
    public record MediaSummary(UUID id, String ownerId, String status, String visibility, String mediaType) {}
}
