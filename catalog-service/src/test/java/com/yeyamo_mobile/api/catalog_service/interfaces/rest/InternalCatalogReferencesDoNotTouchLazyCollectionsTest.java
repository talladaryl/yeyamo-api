package com.yeyamo_mobile.api.catalog_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;
import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;
import com.yeyamo_mobile.api.catalog_service.infrastructure.persistence.CatalogAssetEntity;
import com.yeyamo_mobile.api.catalog_service.infrastructure.persistence.SpringDataCatalogAssetRepository;

/**
 * L'incident du 27/12 23:47 UTC, reproduit puis verrouille.
 *
 * <p><strong>Ce qui s'est passe.</strong> Le rattrapage
 * {@code discovery.external_id_backfill.v1} a appele
 * {@code GET /internal/catalog/assets/references}. catalog a journalise la route
 * en 200 avec {@code durationMs=6415}, puis
 * {@code LazyInitializationException: Cannot lazily initialize collection of role
 * 'CatalogAssetEntity.mediaIds'} ; la reponse a ete coupee en pleine
 * serialisation et discovery a recu {@code ResourceAccessException}.</p>
 *
 * <p><strong>La cause racine, exactement.</strong> La route appelait
 * {@code CatalogAssetRepository.findAllById}, dont l'adaptateur mappe chaque
 * entite vers le domaine ; ce mappage lit {@code mediaIds}
 * ({@code JpaCatalogAssetRepositoryAdapter:84}, puis {@code includedItems} et
 * {@code excludedItems} en {@code :86}) -- des {@code @ElementCollection}, donc
 * {@code LAZY}. Le controleur, lui, s'execute HORS transaction.</p>
 *
 * <p><strong>Pourquoi aucun test existant ne l'a vu.</strong> Les tests de la
 * route etaient des tests unitaires sur un {@code mock} du depot : un mock rend
 * des objets deja complets, il n'a pas de session, donc rien a perdre. Il fallait
 * un VRAI contexte JPA, un vrai PostgreSQL, des lignes dans
 * {@code catalog_asset_media}, et surtout AUCUNE session ouverte autour du
 * controleur. C'est le role de {@code spring.jpa.open-in-view=false}, la valeur de
 * la production ({@code cloud-conf-yeyamo/catalog-service.properties:11}) : sans
 * elle, Spring garde l'{@code EntityManager} ouvert pendant toute la requete et
 * le defaut devient invisible.</p>
 *
 * <p>Lancement :
 * {@code RUN_TESTCONTAINERS=true mvn -pl catalog-service test -Dtest=InternalCatalogReferencesDoNotTouchLazyCollectionsTest}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIfEnvironmentVariable(named = "RUN_TESTCONTAINERS", matches = "true")
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.jpa.open-in-view=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "yeyamo.security.internal-token=test-internal-token",
        "jwt.secret=test-secret-that-is-long-enough-for-hmac-256"
})
@AutoConfigureMockMvc
class InternalCatalogReferencesDoNotTouchLazyCollectionsTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final GeometryFactory GEOMETRY = new GeometryFactory(new PrecisionModel(), 4326);

    /** L'identite de production : « Hotel Mont Febe », cote place-service. */
    private static final String EXTERNAL_ID = "30603b89-cb92-4ad2-9586-fdca14e4ed0b";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SpringDataCatalogAssetRepository entities;
    @Autowired private CatalogAssetRepository domain;

    private UUID assetId;

    /**
     * Un actif QUI PORTE DES MEDIAS : sans lignes dans
     * {@code catalog_asset_media}, Hibernate n'aurait aucune collection a charger
     * et le test passerait meme avec le code fautif.
     */
    @BeforeEach
    void seed() {
        entities.deleteAll();
        CatalogAssetEntity entity = new CatalogAssetEntity();
        assetId = UUID.randomUUID();
        entity.setId(assetId);
        entity.setType(AssetType.PLACE);
        entity.setSource("place-service");
        entity.setExternalId(EXTERNAL_ID);
        entity.setName("Hotel Mont Febe");
        entity.setSlug("hotel-mont-febe");
        entity.setDescription("Description de l'hotel");
        entity.setRegionCode("CE");
        entity.setCategoryCode("hotel");
        entity.setLatitude(3.89);
        entity.setLongitude(11.49);
        entity.setLocation(GEOMETRY.createPoint(new Coordinate(11.49, 3.89)));
        entity.setMediaIds(List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        entity.setStatus(AssetStatus.PUBLISHED);
        entity.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        entities.saveAndFlush(entity);
    }

    /**
     * Le garde-fou de la fixture : l'actif porte bien trois medias en base.
     *
     * <p>Compte les LIGNES de {@code catalog_asset_media} en SQL, et non
     * {@code entity.getMediaIds().size()} : ce dernier passerait par la collection
     * LAZY et tomberait sur le defaut meme quand la route est correcte -- le
     * garde-fou doit etre independant de ce qu'il garde.</p>
     *
     * <p>Si ce test tombait a zero, les deux suivants ne prouveraient plus
     * rien.</p>
     */
    @Test
    @DisplayName("La fixture porte bien une collection LAZY non vide")
    void theFixtureCarriesANonEmptyLazyCollection() {
        Integer rows = jdbc.queryForObject(
                "select count(*) from catalog_asset_media where catalog_asset_id = ?",
                Integer.class, assetId);

        assertEquals(3, rows, "l'actif du scenario doit porter des medias");
    }

    /**
     * LE TEST QUI AURAIT DU ATTRAPER L'INCIDENT.
     *
     * <p>La route est appelee par HTTP, a travers la vraie chaine de filtres, sans
     * aucune session ouverte autour du controleur. Avec l'ancien code -- une liste
     * d'identifiants passee a {@code findAllById} -- cet appel leve
     * {@code LazyInitializationException}. Avec la projection, il rend l'identite
     * demandee.</p>
     *
     * <p>Les deux parametres sont envoyes ensemble ({@code assetIds} de l'ancienne
     * signature, {@code source} de la nouvelle) pour que le MEME appel s'adresse
     * aux deux versions du controleur : c'est ce qui rend le rouge-avant et le
     * vert-apres comparables.</p>
     */
    @Test
    @DisplayName("La route rend l'identité d'origine sans toucher une collection LAZY")
    void theRouteAnswersWithoutTouchingALazyCollection() throws Exception {
        String body = mockMvc.perform(get("/internal/catalog/assets/references")
                        .param("assetIds", assetId.toString())
                        .param("source", "place-service")
                        .header("X-Internal-Token", "test-internal-token"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertTrue(body.contains(EXTERNAL_ID),
                "la reponse doit porter l'identifiant d'origine, recu : " + body);
        assertTrue(body.contains(assetId.toString()),
                "la reponse doit porter l'identifiant de l'actif, recu : " + body);
        assertFalse(body.contains("mediaIds"),
                "la reponse ne doit porter aucun media, recu : " + body);
        assertFalse(body.contains("Mont Febe"),
                "la reponse ne doit porter aucun nom, recu : " + body);
    }

    /**
     * La cause racine, isolee : l'ANCIEN chemin echoue toujours hors transaction.
     *
     * <p>Ce test n'interroge pas la route ; il appelle directement ce que la route
     * appelait, {@code CatalogAssetRepository.findAllById}, depuis un test sans
     * transaction. L'exception attendue est la trace exacte de la production. Il
     * documente pourquoi la correction est une PROJECTION et pas seulement un
     * {@code @Transactional} pose sur le controleur : l'entite elle-meme ne peut
     * pas sortir d'une session.</p>
     */
    @Test
    @DisplayName("L'ancien chemin (findAllById) échoue encore hors transaction")
    void theFormerPathStillFailsOutsideATransaction() {
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> domain.findAllById(List.of(assetId)));

        String trace = String.valueOf(failure);
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
            trace += " | " + cause;
        }
        assertNotNull(trace);
        assertTrue(trace.contains("LazyInitializationException") || trace.contains("no session"),
                "la cause attendue est la collection LAZY, recu : " + trace);
        assertTrue(trace.contains("mediaIds"),
                "la collection en cause est mediaIds, recu : " + trace);
    }

    /**
     * Sans jeton interne, la route reste fermee.
     *
     * <p>{@code permitAll} dans {@code SecurityConfig} ouvre la chaine de Spring
     * Security, pas la route : {@code InternalServiceTokenFilter}, enregistre par
     * {@code security-hardening-starter}, s'execute avant et refuse. La correction
     * de la fuite LAZY ne devait pas ouvrir la porte au passage.</p>
     */
    @Test
    @DisplayName("Sans jeton interne, la route refuse")
    void withoutATokenTheRouteStaysClosed() throws Exception {
        int status = mockMvc.perform(get("/internal/catalog/assets/references"))
                .andReturn()
                .getResponse()
                .getStatus();

        assertEquals(401, status, "la route interne doit refuser sans X-Internal-Token");
    }
}
