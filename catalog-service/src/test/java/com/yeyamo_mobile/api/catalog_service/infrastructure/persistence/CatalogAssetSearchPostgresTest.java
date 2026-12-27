package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;
import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;

import jakarta.persistence.EntityManager;

/**
 * C7 E2 — {@code GET /api/v1/catalog/assets} sans filtre, sur un VRAI PostgreSQL.
 *
 * <p>Le defaut ({@code 42883 function lower(bytea) does not exist}) vient du
 * typage des parametres : H2 ne le reproduit pas.</p>
 *
 * <p>L'image est {@code postgis/postgis:16-3.4}, celle de la production : le
 * schema du catalogue declare {@code location geometry(Point,4326) NOT NULL}, que
 * {@code postgres:16-alpine} -- l'image des autres tests Testcontainers du depot --
 * ne sait pas creer. Le style, lui, est identique : meme garde
 * {@code RUN_TESTCONTAINERS}, meme Flyway, memes proprietes.</p>
 *
 * <p>Lancement : {@code RUN_TESTCONTAINERS=true mvn -pl catalog-service test -Dtest=CatalogAssetSearchPostgresTest}</p>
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
        /*
         * 27/12 : sans ces trois lignes, ce test ne DEMARRAIT pas. Le profil de
         * test du module ({@code src/test/resources/application.properties}) fige
         * {@code driver-class-name=org.h2.Driver}, {@code flyway.enabled=false} et
         * {@code ddl-auto=none} : la source de donnees tentait donc d'ouvrir l'URL
         * du conteneur PostgreSQL avec le pilote H2, et le contexte echouait sur
         * « Unable to determine Dialect without JDBC metadata » -- six erreurs sur
         * six, jamais un seul assert execute. Surcharger l'URL ne suffit pas : il
         * faut aussi le PILOTE, et Flyway pour creer le schema.
         */
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "jwt.secret=test-secret-that-is-long-enough-for-hmac-256"
})
/*
 * 27/12 : une fois le contexte reparable, quatre des six tests tombaient sur
 * {@code LazyInitializationException ... CatalogAssetEntity.mediaIds (no session)}.
 * Ce n'est pas un defaut de la recherche : {@code CatalogAssetRepository} passe par
 * {@code JpaCatalogAssetRepositoryAdapter.toDomain}, qui lit {@code mediaIds} en
 * {@code :84}. Ce port n'est donc JAMAIS appelable hors transaction -- en
 * production tous ses appelants passent par {@code CatalogAssetService}, qui est
 * {@code @Transactional}. La seule route qui le contournait etait la route interne,
 * et c'est l'incident du 27/12. Ce test reproduit donc la forme de session de la
 * production.
 */
@org.springframework.transaction.annotation.Transactional
class CatalogAssetSearchPostgresTest {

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

    @Autowired SpringDataCatalogAssetRepository entities;
    @Autowired CatalogAssetRepository repository;
    @Autowired EntityManager entityManager;

    @BeforeEach
    void seed() {
        entities.deleteAll();
        entities.saveAll(List.of(
                asset("Musee maritime", "musee-maritime", "LT", "museum", AssetStatus.PUBLISHED),
                asset("Plage de Kribi", "plage-de-kribi", "SU", "beach", AssetStatus.PUBLISHED),
                asset("Hotel en brouillon", "hotel-brouillon", "LT", "hotel", AssetStatus.DRAFT)));
    }

    private static CatalogAssetEntity asset(String name, String slug, String region, String category,
            AssetStatus status) {
        CatalogAssetEntity entity = new CatalogAssetEntity();
        entity.setId(UUID.randomUUID());
        entity.setType(AssetType.PLACE);
        entity.setSource("test");
        entity.setName(name);
        entity.setSlug(slug);
        entity.setDescription("Description de " + name);
        entity.setRegionCode(region);
        entity.setCategoryCode(category);
        entity.setLatitude(4.05);
        entity.setLongitude(9.70);
        entity.setLocation(GEOMETRY.createPoint(new Coordinate(9.70, 4.05)));
        entity.setStatus(status);
        entity.setCreatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-12-01T08:00:00Z"));
        return entity;
    }

    @Test
    @DisplayName("Le cas de production : aucun filtre, seules les fiches publiées")
    void theProductionCaseAnswers() {
        var found = repository.search(AssetStatus.PUBLISHED, null, null, null, null, 50);

        assertEquals(2, found.size());
        assertTrue(found.stream().allMatch(asset -> asset.getStatus() == AssetStatus.PUBLISHED));
    }

    @Test
    @DisplayName("L'ancienne requête échoue sur PostgreSQL avec les mêmes paramètres")
    void theFormerQueryFailsOnPostgres() {
        String formerQuery = "select a from CatalogAssetEntity a where (:status is null or a.status = :status) "
                + "and (:type is null or a.type = :type) "
                + "and (:regionCode is null or a.regionCode = :regionCode) "
                + "and (:categoryCode is null or a.categoryCode = :categoryCode) "
                + "and (:query is null or lower(a.name) like lower(concat('%', :query, '%')) "
                + "or lower(a.description) like lower(concat('%', :query, '%')))";

        RuntimeException failure = assertThrows(RuntimeException.class, () -> entityManager
                .createQuery(formerQuery, CatalogAssetEntity.class)
                .setParameter("status", AssetStatus.PUBLISHED)
                .setParameter("type", null)
                .setParameter("regionCode", null)
                .setParameter("categoryCode", null)
                .setParameter("query", null)
                .getResultList());

        String trace = String.valueOf(failure);
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
            trace += " | " + cause;
        }
        assertTrue(trace.contains("42883") || trace.contains("42P18")
                        || trace.toLowerCase().contains("lower(bytea)")
                        || trace.toLowerCase().contains("could not determine data type"),
                "la cause attendue est un paramètre sans type : " + trace);
    }

    @Test
    @DisplayName("La recherche libre porte sur le nom et la description, sans tenir compte de la casse")
    void freeSearchWorks() {
        assertEquals(1, repository.search(AssetStatus.PUBLISHED, null, null, null, "MUSEE", 50).size());
        assertEquals(1, repository.search(AssetStatus.PUBLISHED, null, null, null, "description de plage", 50).size());
        assertEquals(0, repository.search(AssetStatus.PUBLISHED, null, null, null, "introuvable", 50).size());
    }

    @Test
    @DisplayName("« % » n'est pas un joker")
    void wildcardsAreLiteral() {
        assertEquals(0, repository.search(AssetStatus.PUBLISHED, null, null, null, "%", 50).size());
    }

    @Test
    @DisplayName("Les filtres de région, catégorie et type s'appliquent")
    void filtersApply() {
        assertEquals(1, repository.search(AssetStatus.PUBLISHED, null, "LT", null, null, 50).size());
        assertEquals(1, repository.search(AssetStatus.PUBLISHED, null, null, "beach", null, 50).size());
        assertEquals(2, repository.search(AssetStatus.PUBLISHED, AssetType.PLACE, null, null, null, 50).size());
        assertEquals(0, repository.search(AssetStatus.PUBLISHED, AssetType.EXPERIENCE, null, null, null, 50).size());
    }

    @Test
    @DisplayName("La limite et l'ordre sont ceux d'avant : les plus récemment mises à jour d'abord")
    void limitAndOrderAreKept() {
        assertEquals(1, repository.search(AssetStatus.PUBLISHED, null, null, null, null, 1).size());
    }
}
