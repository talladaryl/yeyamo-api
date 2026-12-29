package com.yeyamo_mobile.api.content_service.infrastructure.client;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.content_service.application.ContentException;

/**
 * Verifie qu'un media rattache a une publication appartient a son auteur (AP 1.2).
 *
 * <p><strong>Le defaut ferme.</strong> {@code PostApplicationService:80} passait
 * {@code c.mediaIds()} directement a {@code Post.draft}, et {@code StoryService}
 * faisait de meme avec son {@code mediaId} : AUCUN des deux ne verifiait a qui
 * appartenait le media. N'importe quel compte pouvait donc publier la photo de
 * n'importe quel autre en citant son identifiant -- il suffisait de l'avoir vu
 * passer dans une URL de contenu. C'est le chemin le plus emprunte de
 * l'application, et c'etait le seul des sept a n'avoir aucun controle.</p>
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

    /** Une publication affiche des images et des videos ; une story aussi. */
    private static final java.util.Set<String> DISPLAYABLE_TYPES = java.util.Set.of("IMAGE", "VIDEO");

    private final RestClient client;
    private final String internalToken;

    public MediaOwnershipClient(
            @Value("${yeyamo.services.media-service.url:http://media-service:8101}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken == null ? "" : internalToken.trim();
        /*
         * F0.2. Le delai de CONNEXION manquait : seul celui de lecture etait pose,
         * donc une connexion jamais acceptee par media-service attendait sans fin
         * et c'est la passerelle qui tranchait. Il se pose sur le client du JDK,
         * la fabrique n'exposant que le delai de lecture.
         */
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(2))
                        .build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /**
     * Leve {@code 403 MEDIA_NOT_OWNED} des qu'un media n'appartient pas a ce compte.
     *
     * <p>Une liste vide ou nulle ne declenche aucun appel : une publication peut
     * n'etre que du texte.</p>
     */
    public void requireOwnedMedia(Collection<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        List<UUID> distinct = List.copyOf(mediaIds).stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinct.isEmpty()) {
            return;
        }

        /*
         * F0.2 : LES APPELS PARTENT ENSEMBLE.
         *
         * <p>Cette boucle etait SEQUENTIELLE : un aller-retour par media, chacun
         * avec trois secondes de delai de lecture. Plusieurs medias sur un
         * media-service a bout de souffle approchaient le delai que l'application
         * mobile s'accorde, et la passerelle tranchait avant la reponse. Le meme
         * defaut avait fait echouer la creation d'un lieu le 28/12 ; il est corrige
         * ici a l'identique.</p>
         *
         * <p>Les appels sont INDEPENDANTS : chacun porte sur un identifiant
         * different. En parallele, le temps total devient celui du PLUS LENT et non
         * leur somme. Les fils sont virtuels : ils attendent du reseau, pas du
         * processeur.</p>
         *
         * <p>Aucun controle n'est relache : les quatre conditions sont les memes et
         * le premier refus leve la meme exception, avec le meme code et le meme
         * message -- qui ne dit toujours pas LEQUEL des refus s'applique.</p>
         *
         * <p>Le delai global est EXPLICITE : sans lui, l'executeur attendrait tout
         * le monde malgre le parallelisme.</p>
         */
        List<java.util.concurrent.Callable<Boolean>> checks = distinct.stream()
                .map(mediaId -> (java.util.concurrent.Callable<Boolean>) () -> {
                    Summary summary = summary(mediaId).orElse(null);
                    return summary != null
                            && ownerUserId != null
                            && ownerUserId.equals(summary.ownerId())
                            && DISPLAYABLE_TYPES.contains(summary.mediaType())
                            && "PUBLIC".equals(summary.visibility());
                })
                .toList();

        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<Boolean>> results =
                    executor.invokeAll(checks, OVERALL_TIMEOUT.toSeconds(),
                            java.util.concurrent.TimeUnit.SECONDS);
            for (java.util.concurrent.Future<Boolean> result : results) {
                if (result.isCancelled()) {
                    // Refus FERME : on ne laisse pas passer un media dont la
                    // propriete n'a pas pu etre verifiee.
                    log.warn("event=CONTENT_MEDIA_CHECK_TIMEOUT count={} seconds={}",
                            distinct.size(), OVERALL_TIMEOUT.toSeconds());
                    throw unavailable();
                }
                boolean usable;
                try {
                    usable = Boolean.TRUE.equals(result.get());
                } catch (java.util.concurrent.ExecutionException failed) {
                    if (failed.getCause() instanceof ContentException already) {
                        throw already;
                    }
                    throw unavailable();
                }
                if (!usable) {
                    // Le message ne dit pas LEQUEL des refus s'applique.
                    throw new ContentException("MEDIA_NOT_OWNED", "Ce media ne peut pas etre utilise");
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    /** Le plafond de l'ensemble des verifications (F0.2). */
    private static final Duration OVERALL_TIMEOUT = Duration.ofSeconds(4);

    private Optional<Summary> summary(UUID mediaId) {
        if (internalToken.isBlank()) {
            log.error("event=CONTENT_INTERNAL_TOKEN_MISSING target=media-service");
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
            log.warn("event=CONTENT_MEDIA_SUMMARY_UNAVAILABLE mediaId={} reason={}", mediaId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private ContentException unavailable() {
        return new ContentException("MEDIA_SERVICE_UNAVAILABLE",
                "Le service des medias est momentanement indisponible");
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
