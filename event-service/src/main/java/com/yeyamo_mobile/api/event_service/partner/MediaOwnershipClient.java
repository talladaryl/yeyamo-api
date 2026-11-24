package com.yeyamo_mobile.api.event_service.partner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.event_service.exception.ApiException;

/**
 * Vérifie, auprès de media-service, que les images d'un événement existent, qu'elles
 * appartiennent bien à l'appelant, qu'elles sont des images et qu'elles sont
 * utilisables.
 *
 * <p>Sans ce contrôle, un partenaire pouvait référencer l'identifiant d'un média
 * appartenant à quelqu'un d'autre : rien ne l'en empêchait à l'écriture.</p>
 */
@Component
public class MediaOwnershipClient {
    private static final Logger log = LoggerFactory.getLogger(MediaOwnershipClient.class);

    private final RestClient client;
    private final String internalToken;

    public MediaOwnershipClient(@Value("${yeyamo.services.media-service.url:http://media-service:8080}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /**
     * Leve 422 {@code EVENT_MEDIA_INVALID} avec les identifiants refuses, ou 503
     * {@code DEPENDENCY_UNAVAILABLE} si media-service ne repond pas. Une liste vide
     * ou nulle ne declenche aucun appel.
     */
    public void requireOwnedImages(List<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        List<UUID> refused = new ArrayList<>();
        for (UUID mediaId : mediaIds.stream().distinct().toList()) {
            Summary summary = summary(mediaId).orElse(null);
            if (summary == null
                    || !ownerUserId.equals(summary.ownerId())
                    || !"IMAGE".equals(summary.mediaType())
                    || !"PUBLIC".equals(summary.visibility())) {
                refused.add(mediaId);
            }
        }
        if (!refused.isEmpty()) {
            throw new ApiException("EVENT_MEDIA_INVALID",
                    "Une des images ne peut pas etre utilisee", HttpStatus.UNPROCESSABLE_ENTITY,
                    Map.of("mediaIds", refused.stream().map(UUID::toString).toList()));
        }
    }

    private Optional<Summary> summary(UUID mediaId) {
        if (internalToken == null || internalToken.isBlank()) {
            throw unavailable();
        }
        try {
            return Optional.ofNullable(client.get()
                    .uri("/internal/media/{id}/summary", mediaId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Summary.class));
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            // Un media inexistant est un refus, pas une panne.
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("event=MEDIA_SUMMARY_UNAVAILABLE mediaId={} reason={}", mediaId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private ApiException unavailable() {
        return new ApiException("DEPENDENCY_UNAVAILABLE",
                "Le service des medias est momentanement indisponible", HttpStatus.SERVICE_UNAVAILABLE);
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    public record Summary(UUID id, String ownerId, String status, String visibility, String mediaType) {}
}
