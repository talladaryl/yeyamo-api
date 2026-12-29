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
        /*
         * F0.2. Le delai de LECTURE etait seul ; celui de CONNEXION ne l'etait pas,
         * donc il retombait sur le defaut du JDK -- qui n'en a pas. Un
         * media-service qui n'accepte plus de connexion faisait attendre
         * indefiniment, et c'est la passerelle qui tranchait a 18 s.
         *
         * <p>Il se pose sur le CLIENT, pas sur la fabrique :
         * {@code JdkClientHttpRequestFactory} n'expose que le delai de lecture,
         * celui de connexion appartenant au {@code HttpClient} du JDK. Une premiere
         * version appelait {@code factory.setConnectTimeout(...)} ; elle ne
         * compilait pas, et le balayage complet l'a attrapee.</p>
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
     * <p>Une liste vide ou nulle ne declenche aucun appel : il n'y a rien a
     * verifier, et un lieu sans photo reste refuse plus haut, par la regle de
     * couverture de P2 a.</p>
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
         * <p><strong>La cause des dix-neuf secondes.</strong> Cette boucle etait
         * SEQUENTIELLE : un aller-retour HTTP par photo, chacun avec trois
         * secondes de delai de lecture. Cinq photos sur un media-service a bout de
         * souffle -- un coeur, compilation bridee, 512 Mio, et des envois d'image
         * qui prenaient deja 10 a 11 s -- donnaient jusqu'a quinze secondes rien
         * que pour verifier des proprietes. Avec l'appel a partner-service et le
         * reste, la passerelle tranchait a 18 140 ms. Le 503 du 28/12 est exactement
         * cette addition.</p>
         *
         * <p><strong>Les appels sont INDEPENDANTS</strong> : chacun demande « ce
         * media appartient-il a ce compte ? » pour un identifiant different. Rien
         * n'oblige a attendre le premier pour poser le second. En parallele, le
         * temps total devient celui du PLUS LENT, pas leur somme : cinq photos
         * passent de ~15 s a ~3 s.</p>
         *
         * <p><strong>Aucun controle n'est relache.</strong> Les quatre conditions
         * sont les memes, evaluees sur le meme resume, et le premier refus leve la
         * meme exception avec le meme code et le meme message -- qui ne dit
         * toujours pas LEQUEL des refus s'applique.</p>
         *
         * <p><strong>Les fils sont virtuels</strong> : ils attendent du reseau, pas
         * du processeur. Cinq fils virtuels ne coutent rien, la ou cinq fils
         * systeme sur un conteneur a un coeur seraient une mauvaise idee.</p>
         *
         * <p><strong>Le delai global est EXPLICITE.</strong> Sans lui, dix photos
         * verrouillees cote media-service tiendraient la requete dix fois trois
         * secondes malgre le parallelisme -- l'executeur attend tout le monde.</p>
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
                    // Le delai global a expire : media-service est injoignable ou
                    // trop lent. C'est un refus FERME, comme avant -- on ne laisse
                    // pas passer un media dont on n'a pas pu verifier la propriete.
                    log.warn("event=PLACE_MEDIA_CHECK_TIMEOUT count={} seconds={}",
                            distinct.size(), OVERALL_TIMEOUT.toSeconds());
                    throw unavailable();
                }
                boolean usable;
                try {
                    usable = Boolean.TRUE.equals(result.get());
                } catch (java.util.concurrent.ExecutionException failed) {
                    if (failed.getCause() instanceof ApiException api) {
                        throw api;
                    }
                    throw unavailable();
                }
                if (!usable) {
                    // Le message ne dit pas LEQUEL des refus s'applique.
                    throw new ApiException("MEDIA_NOT_OWNED",
                            "Cette photo ne peut pas etre utilisee", HttpStatus.FORBIDDEN);
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    /**
     * Le plafond de l'ensemble des verifications (F0.2).
     *
     * <p>Quatre secondes : un peu plus que le delai de lecture d'un seul appel, ce
     * qui laisse de la marge a un media-service lent sans jamais rendre la creation
     * d'un lieu dependante du NOMBRE de photos.</p>
     */
    private static final Duration OVERALL_TIMEOUT = Duration.ofSeconds(4);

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
