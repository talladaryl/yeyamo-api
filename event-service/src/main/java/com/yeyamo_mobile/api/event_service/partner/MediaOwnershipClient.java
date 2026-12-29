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
        requireOwnedMediaTypes(mediaIds, ownerUserId);
    }

    /**
     * La meme verification, mais elle REND le type de chaque media (F2.2).
     *
     * <p><strong>Pourquoi ici et pas dans un appel a part.</strong> Cette methode
     * demande deja le resume de chaque media a media-service, et ce resume PORTE
     * son type. Ajouter un appel pour relire ce qu'on vient de recevoir serait
     * refaire le defaut que F0.2 vient de corriger -- un aller-retour de plus sur
     * un service qui etait deja le goulot. Le type est donc capte au passage.</p>
     *
     * <p>Les refus sont exactement les memes, dans le meme ordre, avec le meme
     * code et le meme message : seule la valeur de retour change.</p>
     *
     * @return le type de chaque media verifie, par identifiant. Jamais nul, et
     *     vide quand il n'y avait rien a verifier.
     */
    public Map<UUID, String> requireOwnedMediaTypes(List<UUID> mediaIds, String ownerUserId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> distinct = mediaIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }

        /*
         * F0.2 : LES APPELS PARTENT ENSEMBLE.
         *
         * <p>Cette boucle etait SEQUENTIELLE : un aller-retour par media, chacun
         * avec trois secondes de delai de lecture. Une galerie de cinq medias sur un
         * media-service a bout de souffle approchait les quinze secondes rien que
         * pour verifier des proprietes -- au-dela du delai que l'application mobile
         * s'accorde. Le meme defaut avait fait echouer la creation d'un lieu le
         * 28/12 ; il est corrige ici a l'identique.</p>
         *
         * <p>Les appels sont INDEPENDANTS : chacun porte sur un identifiant
         * different. En parallele, le temps total devient celui du PLUS LENT et non
         * leur somme. Les fils sont virtuels : ils attendent du reseau, pas du
         * processeur.</p>
         *
         * <p>Aucun controle n'est relache. Les quatre conditions sont les memes, et
         * la LISTE des identifiants refuses est conservee telle quelle dans la
         * reponse : l'indice de chaque resultat designe le meme media que l'indice
         * correspondant de la liste dedoublonnee.</p>
         *
         * <p>Le delai global est EXPLICITE : sans lui, l'executeur attendrait tout
         * le monde et dix medias bloques tiendraient la requete dix fois trois
         * secondes malgre le parallelisme.</p>
         */
        /*
         * F2.2. Le resultat n'est plus un booleen mais le TYPE du media -- ou
         * `null` quand il est refuse. Les quatre conditions sont inchangees ; on
         * rend simplement ce que le resume portait deja, au lieu de le jeter.
         * `Optional` plutot que `null` dans le `Callable` : `invokeAll` n'admet
         * pas qu'une tache rende null sans que `Future.get()` le confonde avec
         * autre chose, et `Optional.empty()` dit « refuse » sans ambiguite.
         */
        List<java.util.concurrent.Callable<java.util.Optional<String>>> checks = distinct.stream()
                .map(mediaId -> (java.util.concurrent.Callable<java.util.Optional<String>>) () -> {
                    Summary summary = summary(mediaId).orElse(null);
                    boolean usable = summary != null
                            && ownerUserId != null
                            && ownerUserId.equals(summary.ownerId())
                            && DISPLAYABLE_TYPES.contains(summary.mediaType())
                            && "PUBLIC".equals(summary.visibility());
                    return usable ? java.util.Optional.of(summary.mediaType()) : java.util.Optional.<String>empty();
                })
                .toList();

        List<UUID> refused = new ArrayList<>();
        Map<UUID, String> types = new java.util.LinkedHashMap<>();
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<java.util.Optional<String>>> results =
                    executor.invokeAll(checks, OVERALL_TIMEOUT.toSeconds(),
                            java.util.concurrent.TimeUnit.SECONDS);
            for (int index = 0; index < results.size(); index++) {
                java.util.concurrent.Future<java.util.Optional<String>> result = results.get(index);
                if (result.isCancelled()) {
                    // Refus FERME : on ne laisse pas passer un media dont la
                    // propriete n'a pas pu etre verifiee.
                    log.warn("event=EVENT_MEDIA_CHECK_TIMEOUT count={} seconds={}",
                            distinct.size(), OVERALL_TIMEOUT.toSeconds());
                    throw unavailable();
                }
                try {
                    java.util.Optional<String> mediaType = result.get();
                    if (mediaType.isEmpty()) {
                        refused.add(distinct.get(index));
                    } else {
                        types.put(distinct.get(index), mediaType.get());
                    }
                } catch (java.util.concurrent.ExecutionException failed) {
                    if (failed.getCause() instanceof ApiException api) {
                        throw api;
                    }
                    throw unavailable();
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
        if (!refused.isEmpty()) {
            throw new ApiException("EVENT_MEDIA_INVALID",
                    "Un des medias ne peut pas etre utilise", HttpStatus.UNPROCESSABLE_ENTITY,
                    Map.of("mediaIds", refused.stream().map(UUID::toString).toList()));
        }
        return Map.copyOf(types);
    }

    /**
     * La seule NATURE d'un media, sans controle de propriete (F2.2).
     *
     * <p><strong>Pourquoi sans controle.</strong> Elle ne sert qu'au rattrapage
     * des couvertures deja attachees : leur propriete a ete verifiee au moment ou
     * elles ont ete posees sur l'evenement. La reverifier ici ne protegerait rien
     * et ferait echouer le rattrapage d'un evenement dont le partenaire a change
     * de compte -- alors que sa couverture, elle, est toujours la.</p>
     *
     * <p>Elle ne leve JAMAIS : un media-service injoignable rend {@code empty()},
     * et le rattrapage laisse simplement ce type inconnu pour le reprendre au
     * demarrage suivant. Une exception ferait tomber tout le lot.</p>
     */
    public Optional<String> mediaTypeOf(UUID mediaId) {
        if (mediaId == null) {
            return Optional.empty();
        }
        try {
            return summary(mediaId).map(Summary::mediaType).filter(type -> type != null && !type.isBlank());
        } catch (RuntimeException unavailable) {
            return Optional.empty();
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

    /**
     * {@code thumbnailStatus} est un AJOUT de media-service, en fin de record :
     * {@code null} quand la reponse ne le porte pas, ce qui n'est pas un refus.
     */
    public record Summary(UUID id, String ownerId, String status, String visibility, String mediaType,
            String thumbnailStatus) {}
}
