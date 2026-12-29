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
            @Value("${yeyamo.services.media-service.url:http://media-service:8101}") String baseUrl,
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
        List<UUID> distinct = mediaIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinct.isEmpty()) {
            return;
        }

        /*
         * F0.2 : LES APPELS PARTENT ENSEMBLE.
         *
         * <p>Cette boucle etait SEQUENTIELLE : un aller-retour par image, chacun
         * avec trois secondes de delai de lecture. Une offre illustree de plusieurs
         * images sur un media-service a bout de souffle approchait le delai que
         * l'application mobile s'accorde, et la passerelle tranchait avant la
         * reponse. Le meme defaut avait fait echouer la creation d'un lieu le
         * 28/12 ; il est corrige ici a l'identique.</p>
         *
         * <p>Les appels sont INDEPENDANTS : chacun porte sur un identifiant
         * different. En parallele, le temps total devient celui du PLUS LENT et non
         * leur somme. Les fils sont virtuels : ils attendent du reseau, pas du
         * processeur.</p>
         *
         * <p>Aucun controle n'est relache, et la LISTE des identifiants refuses est
         * conservee telle quelle : l'indice de chaque resultat designe la meme image
         * que l'indice correspondant de la liste dedoublonnee.</p>
         *
         * <p>Le delai global est EXPLICITE : sans lui, l'executeur attendrait tout
         * le monde malgre le parallelisme.</p>
         */
        List<java.util.concurrent.Callable<Boolean>> checks = distinct.stream()
                .map(mediaId -> (java.util.concurrent.Callable<Boolean>) () -> {
                    MediaSummary summary = find(mediaId);
                    return summary != null
                            && ownerUserId != null
                            && ownerUserId.equals(summary.ownerId())
                            && "IMAGE".equals(summary.mediaType())
                            && "PUBLIC".equals(summary.visibility());
                })
                .toList();

        List<String> refused = new ArrayList<>();
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<Boolean>> results =
                    executor.invokeAll(checks, OVERALL_TIMEOUT.toSeconds(),
                            java.util.concurrent.TimeUnit.SECONDS);
            for (int index = 0; index < results.size(); index++) {
                java.util.concurrent.Future<Boolean> result = results.get(index);
                if (result.isCancelled()) {
                    // Refus FERME : on ne laisse pas passer une image dont la
                    // propriete n'a pas pu etre verifiee.
                    log.warn("event=OFFER_MEDIA_CHECK_TIMEOUT count={} seconds={}",
                            distinct.size(), OVERALL_TIMEOUT.toSeconds());
                    throw unavailable();
                }
                try {
                    if (!Boolean.TRUE.equals(result.get())) {
                        refused.add(distinct.get(index).toString());
                    }
                } catch (java.util.concurrent.ExecutionException failed) {
                    if (failed.getCause() instanceof BookingException already) {
                        throw already;
                    }
                    throw unavailable();
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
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

    /** Le plafond de l'ensemble des verifications (F0.2). */
    private static final Duration OVERALL_TIMEOUT = Duration.ofSeconds(4);

    private static JdkClientHttpRequestFactory requestFactory() {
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
        return factory;
    }

    /** `visibility` est dérivée par media-service : `PUBLIC` quand le média est prêt. */
    public record MediaSummary(UUID id, String ownerId, String status, String visibility, String mediaType) {}
}
