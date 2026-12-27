package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Remplit le PAYS et la POSITION des documents de catalogue deja indexes (P1 2).
 *
 * <p><strong>Le releve de production (27/12, 12:24).</strong> Sept documents
 * PLACE : {@code country_code} VIDE pour les sept, {@code location} NULLE pour les
 * sept, alors que {@code yeyamo_catalog.catalog_assets} porte
 * {@code country_code = 'CM'} et des coordonnees pour chacun. La recherche
 * d'Explorer filtre sur le pays ({@code SpringDiscoveryDocumentRepository:45}) et
 * « Pres de vous » exige {@code d.location is not null} ({@code :87}) : les deux
 * sections etaient donc structurellement vides.</p>
 *
 * <p><strong>Pourquoi un rattrapage en plus du correctif.</strong> La chaine est
 * reparee -- la charge utile porte desormais la position
 * ({@code JpaCatalogOutboxAdapter}) et le consommateur recopie le pays
 * ({@code DiscoveryEventConsumer}) -- mais un evenement passe ne revient pas, et
 * rien ne republiera : le rattrapage de place-service
 * ({@code place.publication_resync.v1}) a deja tourne et porte sa marque. Sans ce
 * rattrapage-ci, les sept documents resteraient vides jusqu'a la prochaine
 * modification manuelle de chaque lieu.</p>
 *
 * <p><strong>Ce qu'il ne fait pas.</strong> Il ne reecrit JAMAIS une valeur
 * existante : seuls un pays vide ou nul et une latitude nulle sont remplis. Il ne
 * touche ni {@code source_id} -- la cle de la projection -- ni
 * {@code external_id}, ni le titre, ni le statut, ni {@code active}. Il ne cree ni
 * ne supprime aucune ligne. Il n'ecrit pas {@code location} non plus : c'est une
 * colonne CALCULEE par PostGIS a partir de la latitude et de la longitude, en SRID
 * 4326 et longitude en premier ({@code V1__discovery_schema.sql:14}) ; ecrire les
 * deux nombres suffit, et c'est la seule facon de ne pas desaccorder le point de
 * ses coordonnees.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que le dernier lot : un redemarrage ne rejoue rien. Et meme rejoue, remplir un
 * vide par la meme valeur ne change rien.</p>
 *
 * <p><strong>Il reessaie seul.</strong> Meme echelle que
 * {@link ExternalIdBackfill} -- 1, 2, 5, 10 puis 15 minutes -- parce que le 27/12
 * a montre qu'un rattrapage qui attend le prochain REDEMARRAGE n'est pas un
 * rattrapage. Les constantes partagees sont lues chez lui plutot que recopiees :
 * les deux rattrapages appellent la meme route, avec les memes delais.</p>
 *
 * <p>Journal : un compte et une raison. Jamais un titre, jamais une ville, jamais
 * une coordonnee.</p>
 */
@Component
public class CountryAndPositionBackfill implements ApplicationRunner {

    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "discovery.country_position_backfill.v1";

    private static final Logger log = LoggerFactory.getLogger(CountryAndPositionBackfill.class);

    private final SpringDiscoveryDocumentRepository documents;
    private final DiscoveryBackfillRepository marks;
    /** Un seul fil, en DEMON : il ne doit jamais retenir l'arret du service. */
    private final java.util.concurrent.ScheduledExecutorService retries =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "discovery-country-position-backfill");
                thread.setDaemon(true);
                return thread;
            });
    private final RestClient catalog;
    private final String internalToken;

    public CountryAndPositionBackfill(SpringDiscoveryDocumentRepository documents, DiscoveryBackfillRepository marks,
            @Value("${yeyamo.services.catalog-url:http://catalog-service:8088}") String catalogUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.documents = documents;
        this.marks = marks;
        this.internalToken = internalToken;
        // Delais EXPLICITES, les memes que l'autre rattrapage : catalog a mis
        // 6,4 s a repondre le 27/12 avant de couper sa reponse.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder()
                        .connectTimeout(ExternalIdBackfill.CONNECT_TIMEOUT)
                        .build());
        factory.setReadTimeout(ExternalIdBackfill.READ_TIMEOUT);
        this.catalog = RestClient.builder().baseUrl(catalogUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        attempt(0);
    }

    /** Un essai, et le suivant s'il a echoue. */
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
            scheduleRetry(attempt, failure.getClass().getSimpleName());
        }
    }

    /**
     * L'essai suivant, apres l'attente du palier.
     *
     * <p>Visible dans le paquet : le test la remplace pour eprouver les paliers
     * sans attendre vingt minutes.</p>
     */
    void scheduleRetry(int attempt, String reason) {
        int minutes = ExternalIdBackfill.RETRY_MINUTES[
                Math.min(attempt, ExternalIdBackfill.RETRY_MINUTES.length - 1)];
        log.warn("event=DISCOVERY_COUNTRY_POSITION_BACKFILL_RETRY attempt={} inMinutes={} reason={}",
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
            log.warn("event=DISCOVERY_COUNTRY_POSITION_BACKFILL_POSTPONED reason=INTERNAL_TOKEN_ABSENT");
            return 0;
        }
        int filled = 0;
        /*
         * La requete rend toujours la page 0 : une ligne remplie en sort. Le piege
         * est la ligne qu'on ne PEUT pas remplir -- catalog ne la connait pas, ou
         * n'a lui-meme pas de pays -- qui resterait en tete et ferait relire la
         * meme page sans fin. On compare donc les identifiants d'un tour a l'autre.
         */
        List<UUID> previous = List.of();
        for (int page = 0; page < ExternalIdBackfill.MAX_PAGES; page++) {
            List<DiscoveryDocumentEntity> batch = documents.findCatalogDocumentsWithoutCountryOrPosition(
                    PageRequest.of(0, ExternalIdBackfill.PAGE_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            List<UUID> ids = batch.stream().map(DiscoveryDocumentEntity::getId).toList();
            if (ids.equals(previous)) {
                log.info("event=DISCOVERY_COUNTRY_POSITION_BACKFILL_STALLED remaining={}", ids.size());
                break;
            }
            previous = ids;
            filled += fill(batch);
        }
        marks.save(new DiscoveryBackfillEntity(RUN_ID, filled, Instant.now()));
        log.info("event=DISCOVERY_COUNTRY_POSITION_BACKFILL_DONE rowsFilled={}", filled);
        return filled;
    }

    /**
     * Un lot, relu chez catalog-service puis ecrit.
     *
     * @return le nombre de lignes reellement modifiees.
     */
    private int fill(List<DiscoveryDocumentEntity> batch) {
        Map<String, Reference> byAssetId = referencesOf(batch);
        if (byAssetId.isEmpty()) {
            return 0;
        }
        int filled = 0;
        for (DiscoveryDocumentEntity document : batch) {
            String assetId = ExternalIdBackfill.assetIdOf(document.getSourceId());
            Reference reference = assetId == null ? null : byAssetId.get(assetId);
            if (reference == null) {
                continue;
            }
            boolean changed = false;
            // SEULEMENT les vides : jamais une valeur deja posee.
            if (blank(document.getCountryCode()) && !blank(reference.countryCode())) {
                document.setCountryCode(reference.countryCode());
                changed = true;
            }
            /*
             * Les deux nombres ensemble, ou aucun : `DiscoveryDocument` refuse une
             * latitude sans longitude, et `location` est calculee a partir des
             * deux. Une moitie de position vaudrait un point en pleine mer.
             */
            if (document.getLatitude() == null
                    && reference.latitude() != null && reference.longitude() != null) {
                document.setLatitude(reference.latitude());
                document.setLongitude(reference.longitude());
                changed = true;
            }
            if (changed) {
                documents.save(document);
                filled++;
            }
        }
        return filled;
    }

    /**
     * Le pays et la position des actifs du lot, indexes par identifiant d'actif.
     *
     * <p>Visible dans le paquet : le test la remplace pour eprouver la regle sans
     * reseau.</p>
     */
    Map<String, Reference> referencesOf(List<DiscoveryDocumentEntity> batch) {
        java.util.Set<String> wanted = new java.util.LinkedHashSet<>();
        for (DiscoveryDocumentEntity document : batch) {
            String assetId = ExternalIdBackfill.assetIdOf(document.getSourceId());
            if (assetId != null) {
                wanted.add(assetId);
            }
        }
        if (wanted.isEmpty()) {
            return Map.of();
        }
        Map<String, Reference> found = new LinkedHashMap<>();
        String cursor = null;
        for (int page = 0; page < ExternalIdBackfill.MAX_PAGES && !wanted.isEmpty(); page++) {
            Map<?, ?> body = fetchPage(cursor);
            if (body == null) {
                break;
            }
            if (!(body.get("items") instanceof List<?> rows) || rows.isEmpty()) {
                break;
            }
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)) {
                    continue;
                }
                String assetId = text(entry, "assetId");
                if (assetId != null && wanted.remove(assetId)) {
                    found.put(assetId, new Reference(text(entry, "countryCode"),
                            number(entry, "latitude"), number(entry, "longitude")));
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

    /** Ce que la route interne rend d'un actif, et rien de plus. */
    record Reference(String countryCode, Double latitude, Double longitude) {}

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String text(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() || "null".equals(text) ? null : text;
    }

    private static Double number(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        String text = text(entry, field);
        if (text == null) {
            return null;
        }
        try {
            return Double.valueOf(text);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
