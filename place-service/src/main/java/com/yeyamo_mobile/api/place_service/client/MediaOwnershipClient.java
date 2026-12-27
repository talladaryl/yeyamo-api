package com.yeyamo_mobile.api.place_service.client;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.place_service.exception.ApiException;

/**
 * Verifie qu'un media rattache a un lieu appartient bien a l'appelant (AP 1.2).
 *
 * <p><strong>Le defaut ferme.</strong> L'etape « Photos » de P2 a ouvert un champ
 * {@code mediaId} dans {@code PlaceRequest.PlaceMediaRequest}, et
 * {@code PlaceService.applyMedia} le recopiait tel quel. N'importe quel partenaire
 * approuve pouvait donc rattacher a SON lieu l'identifiant d'un media televerse
 * par quelqu'un d'autre : la photo apparaissait alors sur sa fiche, dans Explorer
 * et dans la recherche. Rien ne l'en empechait a l'ecriture.</p>
 *
 * <p><strong>Une seule reponse, quoi qu'il arrive.</strong> Un media inexistant et
 * un media appartenant a autrui recoivent le MEME refus --
 * {@code 403 MEDIA_NOT_OWNED} --, sans dire lequel des deux : repondre 404 pour
 * l'un et 403 pour l'autre permettrait de deviner quels identifiants existent.</p>
 *
 * <p><strong>Refus FERME, et c'est delibere.</strong> Contrairement a la lecture
 * d'un commentaire, rattacher un media ECRIT quelque chose. Si media-service ne
 * repond pas, on refuse ({@code 503}) plutot que de laisser passer un rattachement
 * qu'on n'a pas pu verifier.</p>
 *
 * <p>Le journal ne porte qu'un identifiant de media et une raison : jamais le
 * proprietaire, jamais une URL.</p>
 */
@Component
public class MediaOwnershipClient {

    private static final Logger log = LoggerFactory.getLogger(MediaOwnershipClient.class);

    /** Un lieu n'affiche que des images : une video de fiche n'existe pas en V1. */
    private static final java.util.Set<String> DISPLAYABLE_TYPES = java.util.Set.of("IMAGE");

    private final RestClient client;
    private final String internalToken;

    public MediaOwnershipClient(
            @Value("${yeyamo.services.media-service.url:http://media-service:8101}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken == null ? "" : internalToken.trim();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /**
     * Leve {@code 403 MEDIA_NOT_OWNED} des qu'un media n'appartient pas a ce compte.
     *
     * <p>Une liste vide ou nulle ne declenche aucun appel : il n'y a rien a
     * verifier, et un lieu sans photo reste refuse plus haut, par la regle de
     * couverture de P2 a.</p>
     */
    public void requireOwnedMedia(Collection<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        for (UUID mediaId : List.copyOf(mediaIds).stream().distinct().toList()) {
            if (mediaId == null) {
                continue;
            }
            Summary summary = summary(mediaId).orElse(null);
            boolean usable = summary != null
                    && ownerUserId != null
                    && ownerUserId.equals(summary.ownerId())
                    && DISPLAYABLE_TYPES.contains(summary.mediaType())
                    && "PUBLIC".equals(summary.visibility());
            if (!usable) {
                // Le message ne dit pas LEQUEL des refus s'applique.
                throw new ApiException("MEDIA_NOT_OWNED",
                        "Cette photo ne peut pas etre utilisee", HttpStatus.FORBIDDEN);
            }
        }
    }

    private Optional<Summary> summary(UUID mediaId) {
        if (internalToken.isBlank()) {
            log.error("event=PLACE_INTERNAL_TOKEN_MISSING target=media-service");
            throw unavailable();
        }
        try {
            return Optional.ofNullable(client.get()
                    .uri("/internal/media/{id}/summary", mediaId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Summary.class));
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            // Un media inexistant est un REFUS, pas une panne.
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("event=PLACE_MEDIA_SUMMARY_UNAVAILABLE mediaId={} reason={}", mediaId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private ApiException unavailable() {
        return new ApiException("DEPENDENCY_UNAVAILABLE",
                "Le service des medias est momentanement indisponible", HttpStatus.SERVICE_UNAVAILABLE);
    }

    /**
     * Ce que media-service rend d'un media.
     *
     * <p>{@code thumbnailStatus} est un AJOUT en fin de record : {@code null} quand
     * la reponse ne le porte pas, ce qui n'est pas un refus.</p>
     */
    public record Summary(UUID id, String ownerId, String status, String visibility, String mediaType,
            String thumbnailStatus) {}
}
