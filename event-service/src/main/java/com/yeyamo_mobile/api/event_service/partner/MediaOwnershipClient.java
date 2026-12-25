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
 * Vérifie, auprès de media-service, que les médias d'un événement existent, qu'ils
 * appartiennent bien à l'appelant, qu'ils sont d'un type affichable et qu'ils sont
 * utilisables.
 *
 * <p>Sans ce contrôle, un partenaire pouvait référencer l'identifiant d'un média
 * appartenant à quelqu'un d'autre : rien ne l'en empêchait à l'écriture.</p>
 *
 * <p><strong>T2-D 4.1 : une VIDÉO est désormais acceptée.</strong> Ce client
 * refusait tout média dont {@code mediaType} n'était pas {@code IMAGE}
 * ({@code MediaOwnershipClient:55}) : c'était la cause du refus E4, et le refus
 * venait d'ici, pas de media-service, qui accepte les vidéos depuis toujours.
 * Un événement peut maintenant être présenté par une vidéo, dont media-service
 * tire une miniature qui sert de couverture.</p>
 *
 * <p><strong>Ce qui reste refusé.</strong> Le son seul, un document, un
 * certificat : une page d'événement les afficherait comme un rectangle vide. Et
 * tout média qui n'appartient pas à l'appelant ou qui n'est pas prêt.</p>
 *
 * <p><strong>Pourquoi l'état de la miniature n'est PAS une condition.</strong>
 * La vignette d'une vidéo est produite après la réponse d'envoi
 * ({@code MediaApplicationService}, {@code deferThumbnail}) : l'exiger ici
 * refuserait un événement créé juste après le téléversement, pour une raison que
 * l'organisateur ne peut ni comprendre ni corriger. L'état est rendu dans le
 * résumé pour que l'application sache quoi afficher en attendant, et c'est à
 * elle de le faire.</p>
 */
@Component
public class MediaOwnershipClient {
    private static final Logger log = LoggerFactory.getLogger(MediaOwnershipClient.class);

    private final RestClient client;
    private final String internalToken;

    public MediaOwnershipClient(@Value("${yeyamo.services.media-service.url:http://media-service:8101}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /** Les types qu'une page d'evenement sait afficher (T2-D 4.1). */
    private static final java.util.Set<String> DISPLAYABLE_TYPES = java.util.Set.of("IMAGE", "VIDEO");

    /**
     * Leve 422 {@code EVENT_MEDIA_INVALID} avec les identifiants refuses, ou 503
     * {@code DEPENDENCY_UNAVAILABLE} si media-service ne repond pas. Une liste vide
     * ou nulle ne declenche aucun appel.
     */
    public void requireOwnedMedia(List<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        List<UUID> refused = new ArrayList<>();
        for (UUID mediaId : mediaIds.stream().distinct().toList()) {
            Summary summary = summary(mediaId).orElse(null);
            if (summary == null
                    || !ownerUserId.equals(summary.ownerId())
                    || !DISPLAYABLE_TYPES.contains(summary.mediaType())
                    || !"PUBLIC".equals(summary.visibility())) {
                refused.add(mediaId);
            }
        }
        if (!refused.isEmpty()) {
            throw new ApiException("EVENT_MEDIA_INVALID",
                    "Un des medias ne peut pas etre utilise", HttpStatus.UNPROCESSABLE_ENTITY,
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

    /**
     * {@code thumbnailStatus} est un AJOUT de media-service, en fin de record :
     * {@code null} quand la reponse ne le porte pas, ce qui n'est pas un refus.
     */
    public record Summary(UUID id, String ownerId, String status, String visibility, String mediaType,
            String thumbnailStatus) {}
}
