package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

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

import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.DiscoveryDocumentEntity;
import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.SpringDiscoveryDocumentRepository;

/**
 * Remplit l'identifiant d'ORIGINE des documents de catalogue deja indexes (3b.2).
 *
 * <p><strong>Pourquoi il faut un rattrapage, et pas seulement une migration.</strong>
 * {@code source_id} vaut {@code "catalog:<assetId>"} -- l'identifiant du CATALOGUE.
 * Le mobile ouvrait donc {@code GET /api/v1/places/<assetId>} et recevait 404 :
 * « Hotel Mont Febe » porte {@code 0e6838f8} au catalogue et {@code 30603b89} chez
 * place-service. La migration V5 ajoute {@code external_id}, mais un
 * {@code ADD COLUMN} laisse les lignes existantes a NUL. Et la synchronisation qui
 * les remplirait ne viendra pas : le rattrapage de place-service
 * ({@code place.publication_resync.v1}) a DEJA tourne et ne republiera pas. Sans
 * ce rattrapage-ci, les six documents PLACE resteraient donc sans identifiant
 * d'origine, et les 404 persisteraient.</p>
 *
 * <p><strong>Ce qu'il ne fait pas.</strong> Il ne reecrit JAMAIS
 * {@code source_id} : c'est la cle de la projection, et la changer orphelinerait
 * les documents existants tout en creant des doublons a la prochaine
 * synchronisation. Il ne remplit que les {@code external_id} NULS, ne touche
 * aucune autre colonne, et ne cree ni ne supprime aucune ligne.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que le dernier lot : un redemarrage ne rejoue rien. Et meme rejoue, remplir un
 * NUL par la meme valeur ne change rien.</p>
 *
 * <p><strong>Un echec ne bloque pas le demarrage.</strong> catalog-service peut
 * etre indisponible au moment ou discovery demarre -- c'est le cas ordinaire d'un
 * deploiement. {@code run} rattrape tout, et le travail sera retente au prochain
 * demarrage puisque la marque n'aura pas ete ecrite.</p>
 *
 * <p>Journal : un compte et un statut. Jamais un titre, jamais une ville.</p>
 */
@Component
public class ExternalIdBackfill implements ApplicationRunner {

    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "discovery.external_id_backfill.v1";

    /** La taille d'une page : la route interne de catalog en accepte 200. */
    static final int PAGE_SIZE = 200;

    /** Au-dela, on s'arrete : une boucle ne doit pas tourner sans fin. */
    static final int MAX_PAGES = 200;

    /** Le prefixe que porte tout document venu du catalogue. */
    static final String CATALOG_PREFIX = "catalog:";

    private static final Logger log = LoggerFactory.getLogger(ExternalIdBackfill.class);

    private final SpringDiscoveryDocumentRepository documents;
    private final DiscoveryBackfillRepository marks;
    private final RestClient catalog;
    private final String internalToken;

    public ExternalIdBackfill(SpringDiscoveryDocumentRepository documents, DiscoveryBackfillRepository marks,
            @Value("${yeyamo.services.catalog-url:http://catalog-service:8088}") String catalogUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.documents = documents;
        this.marks = marks;
        this.internalToken = internalToken;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.catalog = RestClient.builder().baseUrl(catalogUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            backfillOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : sans marque,
            // il sera retente au prochain.
            log.warn("event=DISCOVERY_EXTERNAL_ID_BACKFILL_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int backfillOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        if (internalToken == null || internalToken.isBlank()) {
            // Sans jeton, la route interne refusera : ne pas marquer, et
            // reessayer au prochain demarrage.
            log.warn("event=DISCOVERY_EXTERNAL_ID_BACKFILL_POSTPONED reason=INTERNAL_TOKEN_ABSENT");
            return 0;
        }
        int filled = 0;
        /*
         * La requete rend toujours la page 0 : une ligne remplie sort du resultat.
         * Le piege est la ligne qu'on ne PEUT pas remplir -- catalog ne la connait
         * pas -- qui resterait en tete et ferait relire la meme page sans fin. On
         * compare donc les identifiants d'un tour a l'autre.
         */
        List<UUID> previous = List.of();
        for (int page = 0; page < MAX_PAGES; page++) {
            List<DiscoveryDocumentEntity> batch =
                    documents.findCatalogDocumentsWithoutExternalId(PageRequest.of(0, PAGE_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            List<UUID> ids = batch.stream().map(DiscoveryDocumentEntity::getId).toList();
            if (ids.equals(previous)) {
                log.info("event=DISCOVERY_EXTERNAL_ID_BACKFILL_STALLED remaining={}", ids.size());
                break;
            }
            previous = ids;
            filled += fill(batch);
        }
        marks.save(new DiscoveryBackfillEntity(RUN_ID, filled, Instant.now()));
        log.info("event=DISCOVERY_EXTERNAL_ID_BACKFILL_DONE rowsFilled={}", filled);
        return filled;
    }

    /**
     * Un lot, relu chez catalog-service puis ecrit.
     *
     * @return le nombre de lignes reellement modifiees.
     */
    private int fill(List<DiscoveryDocumentEntity> batch) {
        Map<String, String> byAssetId = externalIdsOf(batch.stream()
                .map(DiscoveryDocumentEntity::getSourceId)
                .map(ExternalIdBackfill::assetIdOf)
                .filter(Objects::nonNull)
                .toList());
        if (byAssetId.isEmpty()) {
            return 0;
        }
        int filled = 0;
        for (DiscoveryDocumentEntity document : batch) {
            String assetId = assetIdOf(document.getSourceId());
            String externalId = assetId == null ? null : byAssetId.get(assetId);
            // SEULEMENT les nuls, et jamais `source_id` : c'est la cle de la
            // projection, la reecrire orphelinerait le document.
            if (externalId == null || document.getExternalId() != null) {
                continue;
            }
            document.setExternalId(externalId);
            documents.save(document);
            filled++;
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
     * <p>Visible dans le paquet : {@code DiscoveryExternalIdBackfillTest} la
     * remplace pour eprouver la regle sans reseau. Le constructeur fabrique son
     * propre {@code RestClient} a partir d'une URL, donc rien d'autre ne peut etre
     * substitue.</p>
     */
    Map<String, String> externalIdsOf(List<String> assetIds) {
        if (assetIds.isEmpty()) {
            return Map.of();
        }
        List<?> rows = catalog.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/internal/catalog/assets/references");
                    assetIds.forEach(id -> uriBuilder.queryParam("assetIds", id));
                    return uriBuilder.build();
                })
                .header("X-Internal-Token", internalToken)
                .retrieve()
                .body(List.class);
        if (rows == null) {
            return Map.of();
        }
        Map<String, String> found = new LinkedHashMap<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> entry)) {
                continue;
            }
            String assetId = text(entry, "assetId");
            String externalId = text(entry, "externalId");
            if (assetId != null && externalId != null) {
                found.put(assetId, externalId);
            }
        }
        return found;
    }

    private static String text(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() || "null".equals(text) ? null : text;
    }
}
