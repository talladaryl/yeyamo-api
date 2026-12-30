package com.yeyamo_mobile.api.recommendation_service.infrastructure.backfill;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanItemRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.CandidateEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.CandidateRepository;

/**
 * Remplit l'identifiant de FICHE des candidats de type LIEU deja projetes (F5 a).
 *
 * <p><strong>Pourquoi il faut un rattrapage, et pas seulement une
 * migration.</strong> {@code V10} ajoute {@code external_id}, mais un
 * {@code ADD COLUMN} laisse les lignes existantes a NUL -- c'est son contrat. Et
 * aucune synchronisation ne viendra les remplir : catalog-service ne republie pas
 * ses actifs. Les candidats de type lieu deja projetes resteraient donc sans
 * identifiant de fiche, et leurs propositions de planning non touchables -- parce
 * que, pour un lieu, retomber sur {@code target_id} ouvrirait une MAUVAISE fiche
 * (c'est l'identifiant du catalogue).</p>
 *
 * <p><strong>Ce qu'il ne fait pas.</strong> Il ne reecrit JAMAIS {@code source_id}
 * ni {@code target_id}, ne remplit que les {@code external_id} NULS, ne touche
 * aucune autre colonne, et ne cree ni ne supprime aucune ligne.</p>
 *
 * <p><strong>La meme mecanique que discovery</strong>
 * ({@code ExternalIdBackfill}), eprouvee en production : une marque ecrite dans la
 * meme transaction que le dernier lot, un reessai qui ne depend PAS d'un
 * redemarrage, une borne de pages, et un demarrage que rien ne bloque.</p>
 *
 * <p>Journal : un compte et un statut. Jamais un titre, jamais une ville.</p>
 */
@Component
public class AdventureExternalIdBackfill implements ApplicationRunner {

    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "recommendation.external_id_backfill.v1";

    /** La taille d'une page : la route interne de catalog en accepte 200. */
    static final int PAGE_SIZE = 200;

    /** Au-dela, on s'arrete : une boucle ne doit pas tourner sans fin. */
    static final int MAX_PAGES = 200;

    /** Le prefixe que porte tout candidat venu du catalogue. */
    static final String CATALOG_PREFIX = "catalog:";

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    /** catalog a mis 6,4 s a rendre une page de projection le 27/12. */
    static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    /**
     * Les attentes entre deux essais, en minutes.
     *
     * <p>Un echec ne reporte PAS le rattrapage au prochain redemarrage : c'est
     * l'incident du 27/12 sur discovery, ou une reponse coupee avait laisse six
     * documents sans identifiant jusqu'au deploiement suivant. Au-dela du dernier
     * palier on reste a 15 minutes : une panne longue n'est ni abandonnee ni
     * martelee.</p>
     */
    static final int[] RETRY_MINUTES = { 1, 2, 5, 10, 15 };

    private static final Logger log = LoggerFactory.getLogger(AdventureExternalIdBackfill.class);

    private final CandidateRepository candidates;
    private final AdventurePlanItemRepository items;
    private final RecommendationBackfillRepository marks;
    /** Un seul fil, en DEMON : il ne doit jamais retenir l'arret du service. */
    private final java.util.concurrent.ScheduledExecutorService retries =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "recommendation-external-id-backfill");
                thread.setDaemon(true);
                return thread;
            });
    private final RestClient catalog;
    private final String internalToken;

    public AdventureExternalIdBackfill(CandidateRepository candidates, AdventurePlanItemRepository items,
            RecommendationBackfillRepository marks,
            @Value("${yeyamo.services.catalog-url:http://catalog-service:8088}") String catalogUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.candidates = candidates;
        this.items = items;
        this.marks = marks;
        this.internalToken = internalToken;
        /*
         * Delais EXPLICITES. Le delai de CONNEXION se pose sur le client JDK, pas
         * sur la fabrique : `JdkClientHttpRequestFactory` ne connait que la lecture.
         */
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.catalog = RestClient.builder().baseUrl(catalogUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        attempt(0);
    }

    /**
     * Un essai, et le suivant s'il a echoue.
     *
     * <p>Rien n'est marque tant que le travail n'a pas abouti : la marque et le
     * dernier lot sont ecrits dans la meme transaction.</p>
     */
    void attempt(int attempt) {
        try {
            if (marks.existsById(RUN_ID)) {
                return;
            }
            backfillOnce();
            if (!marks.existsById(RUN_ID)) {
                // `backfillOnce` a renonce sans lever -- jeton absent, par exemple.
                scheduleRetry(attempt, "NOT_COMPLETED");
            }
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage.
            scheduleRetry(attempt, failure.getClass().getSimpleName());
        }
    }

    /** L'essai suivant, apres l'attente du palier. Visible pour les tests. */
    void scheduleRetry(int attempt, String reason) {
        int minutes = RETRY_MINUTES[Math.min(attempt, RETRY_MINUTES.length - 1)];
        log.warn("event=RECOMMENDATION_EXTERNAL_ID_BACKFILL_RETRY attempt={} inMinutes={} reason={}",
                attempt + 1, minutes, reason);
        retries.schedule(() -> attempt(attempt + 1), minutes, java.util.concurrent.TimeUnit.MINUTES);
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int backfillOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        if (internalToken == null || internalToken.isBlank()) {
            // Sans jeton, la route interne refusera : ne pas marquer, et reessayer.
            log.warn("event=RECOMMENDATION_EXTERNAL_ID_BACKFILL_POSTPONED reason=INTERNAL_TOKEN_ABSENT");
            return 0;
        }
        int filled = 0;
        /*
         * La requete rend toujours la page 0 : une ligne remplie sort du resultat.
         * Le piege est la ligne qu'on ne PEUT pas remplir -- catalog ne la connait
         * pas -- qui resterait en tete et ferait relire la meme page sans fin. On
         * compare donc les identifiants d'un tour a l'autre.
         */
        List<String> previous = List.of();
        for (int page = 0; page < MAX_PAGES; page++) {
            List<CandidateEntity> batch =
                    candidates.findPlaceCandidatesWithoutExternalId(PageRequest.of(0, PAGE_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            List<String> ids = batch.stream().map(CandidateEntity::getSourceId).toList();
            if (ids.equals(previous)) {
                log.info("event=RECOMMENDATION_EXTERNAL_ID_BACKFILL_STALLED remaining={}", ids.size());
                break;
            }
            previous = ids;
            filled += fill(batch);
        }
        marks.save(new RecommendationBackfillEntity(RUN_ID, filled, Instant.now()));
        log.info("event=RECOMMENDATION_EXTERNAL_ID_BACKFILL_DONE rowsFilled={}", filled);
        return filled;
    }

    /**
     * Un lot, relu chez catalog-service puis ecrit.
     *
     * <p>Les PROPOSITIONS deja enregistrees sont remplies dans la foulee : un
     * planning sauvegarde garde sa copie de l'identifiant, et sans cela il
     * resterait non touchable meme une fois le candidat rattrape.</p>
     *
     * @return le nombre de candidats reellement modifies.
     */
    private int fill(List<CandidateEntity> batch) {
        Map<String, String> byAssetId = externalIdsOf(batch.stream()
                .map(candidate -> assetIdOf(candidate.getSourceId()))
                .filter(Objects::nonNull)
                .toList());
        if (byAssetId.isEmpty()) {
            return 0;
        }
        int filled = 0;
        for (CandidateEntity candidate : batch) {
            String assetId = assetIdOf(candidate.getSourceId());
            String externalId = assetId == null ? null : byAssetId.get(assetId);
            // SEULEMENT les nuls : aucune valeur existante n'est ecrasee.
            if (externalId == null || candidate.getExternalId() != null) {
                continue;
            }
            candidate.setExternalId(externalId);
            candidates.save(candidate);
            filled++;
            items.findBySourceIdAndExternalIdIsNull(candidate.getSourceId()).forEach(item -> {
                item.setExternalId(externalId);
                items.save(item);
            });
        }
        return filled;
    }

    /** L'identifiant de l'actif que porte un {@code source_id} du catalogue. */
    static String assetIdOf(String sourceId) {
        if (sourceId == null || !sourceId.startsWith(CATALOG_PREFIX)) {
            return null;
        }
        String assetId = sourceId.substring(CATALOG_PREFIX.length()).trim();
        return assetId.isEmpty() ? null : assetId;
    }

    /**
     * Les identifiants d'origine d'un lot d'actifs, indexes par identifiant d'actif.
     *
     * <p>Le contrat de catalog est un CURSEUR, et non une liste d'identifiants :
     * sa route rend une projection paginee, pour qu'aucune entite ne soit chargee
     * et donc qu'aucune collection LAZY ne soit lue. On parcourt les actifs de
     * source « place-service » jusqu'a avoir vu tous ceux du lot.</p>
     *
     * <p>Visible dans le paquet : les tests la remplacent pour eprouver la regle
     * sans reseau.</p>
     */
    Map<String, String> externalIdsOf(List<String> assetIds) {
        if (assetIds.isEmpty()) {
            return Map.of();
        }
        java.util.Set<String> wanted = new java.util.LinkedHashSet<>(assetIds);
        Map<String, String> found = new LinkedHashMap<>();
        String cursor = null;
        for (int page = 0; page < MAX_PAGES && !wanted.isEmpty(); page++) {
            Map<?, ?> body = fetchPage(cursor);
            if (body == null) {
                break;
            }
            Object rows = body.get("items");
            if (!(rows instanceof List<?> list) || list.isEmpty()) {
                break;
            }
            for (Object row : list) {
                if (!(row instanceof Map<?, ?> entry)) {
                    continue;
                }
                String assetId = text(entry, "assetId");
                String externalId = text(entry, "externalId");
                if (assetId != null && externalId != null && wanted.remove(assetId)) {
                    found.put(assetId, externalId);
                }
            }
            cursor = text(body, "nextCursor");
            if (cursor == null) {
                break;
            }
        }
        return found;
    }

    /** Une page de la projection de catalog. Visible pour les tests. */
    Map<?, ?> fetchPage(String cursor) {
        return catalog.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/internal/catalog/assets/references");
                    uriBuilder.queryParam("source", "place-service");
                    if (cursor != null) {
                        uriBuilder.queryParam("cursor", cursor);
                    }
                    return uriBuilder.build();
                })
                .header("X-Internal-Token", internalToken)
                .retrieve()
                .body(Map.class);
    }

    private static String text(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() || "null".equals(text) ? null : text;
    }
}
