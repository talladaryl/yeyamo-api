package com.yeyamo_mobile.api.partner_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.yeyamo_mobile.api.partner_service.domain.model.BusinessType;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;

import jakarta.persistence.EntityManager;

/**
 * C7 E1 — la liste d'administration des partenaires, sur un VRAI PostgreSQL.
 *
 * <p>H2 accepte un parametre sans type ; PostgreSQL le refuse
 * ({@code 42P18 could not determine data type of parameter}). Le defaut n'etait
 * donc visible qu'ici, et c'est pourquoi aucun test existant ne l'avait vu.</p>
 *
 * <p>Comme les tests Testcontainers deja presents dans le depot
 * ({@code CulturePostgresIntegrationTest}, {@code GraphProjectionIntegrationTest}),
 * celui-ci ne tourne que si {@code RUN_TESTCONTAINERS=true} : une machine sans
 * Docker execute le reste de la suite sans rien ignorer d'autre.</p>
 *
 * <p>Lancement : {@code RUN_TESTCONTAINERS=true mvn -pl partner-service test -Dtest=AdminPartnerSearchPostgresTest}</p>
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
         * G4, 31/12 : ce test ne DEMARRAIT pas. Le profil de test du module
         * ({@code src/test/resources/application.properties:4-10}) fige
         * {@code driver-class-name=org.h2.Driver}, {@code flyway.enabled=false}
         * et {@code ddl-auto=create-drop}. Le conteneur PostgreSQL demarrait
         * bien et {@code @DynamicPropertySource} posait bien son URL, mais
         * Hikari l'ouvrait avec le pilote H2 :
         *
         * <pre>Driver org.h2.Driver claims to not accept jdbcUrl,
         * jdbc:postgresql://localhost:62614/test</pre>
         *
         * d'ou « Unable to determine Dialect without JDBC metadata » -- onze
         * erreurs sur onze, jamais un seul assert execute.
         *
         * <p>C'est EXACTEMENT le defaut corrige le 27/12 dans
         * {@code CatalogAssetSearchPostgresTest:67-69}, par ces trois memes
         * lignes. partner-service ne l'avait jamais recu. Surcharger l'URL ne
         * suffit pas : il faut aussi le PILOTE, et Flyway pour creer le schema.</p>
         */
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "jwt.secret=test-secret-that-is-long-enough-for-hmac-256"
})
class AdminPartnerSearchPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired SpringPartnerRepository partners;
    @Autowired EntityManager entityManager;

    private static final Instant JANUARY = Instant.parse("2026-01-10T08:00:00Z");
    private static final Instant JUNE = Instant.parse("2026-06-10T08:00:00Z");
    private static final Instant DECEMBER = Instant.parse("2026-12-10T08:00:00Z");

    @BeforeEach
    void seed() {
        partners.deleteAll();
        partners.saveAll(List.of(
                partner("owner-1", "Hotel Akwa Palace SARL", "Akwa Palace", "contact@akwapalace.cm",
                        PartnerStatus.APPROVED, JANUARY),
                partner("owner-2", "Restaurant Le Wouri", null, "hello@wouri.cm",
                        PartnerStatus.SUBMITTED, JUNE),
                partner("owner-3", "Agence Dideros Voyages", "Dideros", "info@dideros.cm",
                        PartnerStatus.APPROVED, DECEMBER)));
    }

    private static PartnerEntity partner(String owner, String legalName, String tradeName, String email,
            PartnerStatus status, Instant createdAt) {
        PartnerEntity partner = new PartnerEntity();
        partner.setId(UUID.randomUUID());
        partner.setOwnerUserId(owner);
        partner.setLegalName(legalName);
        partner.setTradeName(tradeName);
        partner.setBusinessType(BusinessType.COMPANY);
        partner.setContactEmail(email);
        partner.setStatus(status);
        partner.setCreatedAt(createdAt);
        partner.setUpdatedAt(createdAt);
        return partner;
    }

    private Page<PartnerEntity> search(String term, PartnerStatus status, Instant from, Instant to) {
        return partners.findAll(AdminPartnerSpecifications.of(term, status, from, to), PageRequest.of(0, 20));
    }

    // ─── a) LE CAS DE PRODUCTION ────────────────────────────────────────────

    @Test
    @DisplayName("a) search vide, aucun autre filtre : les trois partenaires, sans exception")
    void theProductionCaseAnswers() {
        Page<PartnerEntity> page = search("", null, null, null);

        assertEquals(3, page.getTotalElements());
        assertEquals(3, page.getContent().size());
    }

    /**
     * La preuve du defaut, sur la MEME base.
     *
     * <p>L'ancienne requete est rejouee telle qu'elle etait ecrite dans
     * {@code SpringPartnerRepository.adminSearch}. Le code de production ne la
     * contient plus ; ce test garde la trace de ce qu'elle faisait, pour que la
     * correction ne soit pas defaite par inadvertance.</p>
     */
    @Test
    @DisplayName("a bis) l'ancienne requête échoue sur PostgreSQL avec les mêmes paramètres")
    void theFormerQueryFailsOnPostgres() {
        String formerQuery = "select p from PartnerEntity p where (:q='' or lower(concat(coalesce(p.tradeName,''),"
                + "' ',p.legalName,' ',p.contactEmail)) like lower(concat('%',:q,'%'))) "
                + "and (:status is null or p.status=:status) "
                + "and (:from is null or p.createdAt>=:from) and (:to is null or p.createdAt<=:to)";

        RuntimeException failure = assertThrows(RuntimeException.class, () -> entityManager
                .createQuery(formerQuery, PartnerEntity.class)
                .setParameter("q", "")
                .setParameter("status", null)
                .setParameter("from", null)
                .setParameter("to", null)
                .getResultList());

        String trace = String.valueOf(failure);
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
            trace += " | " + cause;
        }
        assertTrue(trace.contains("42P18") || trace.toLowerCase().contains("could not determine data type"),
                "la cause attendue est 42P18 : " + trace);
    }

    // ─── b) a h) ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("b) une recherche faite d'espaces ne filtre pas")
    void blankSearchDoesNotFilter() {
        assertEquals(3, search("  ", null, null, null).getTotalElements());
    }

    @Test
    @DisplayName("c) la casse du nom légal est ignorée")
    void legalNameIsCaseInsensitive() {
        Page<PartnerEntity> page = search("WOURI", null, null, null);
        assertEquals(1, page.getTotalElements());
        assertEquals("Restaurant Le Wouri", page.getContent().get(0).getLegalName());
    }

    @Test
    @DisplayName("d) l'adresse de contact est cherchée aussi")
    void contactEmailIsSearchable() {
        assertEquals(1, search("dideros.cm", null, null, null).getTotalElements());
    }

    @Test
    @DisplayName("d bis) un partenaire sans nom commercial reste trouvable par son nom légal")
    void aPartnerWithoutTradeNameIsStillFound() {
        Page<PartnerEntity> page = search("Restaurant", null, null, null);
        assertEquals(1, page.getTotalElements());
        // `trade_name` est nul : sans coalesce, la concaténation effaçait la ligne.
        assertEquals(null, page.getContent().get(0).getTradeName());
    }

    @Test
    @DisplayName("e) « % » et « _ » ne sont pas des jokers")
    void wildcardsAreLiteral() {
        assertEquals(0, search("%", null, null, null).getTotalElements());
        assertEquals(0, search("_", null, null, null).getTotalElements());
        assertEquals(0, search("Hotel%Palace", null, null, null).getTotalElements());
    }

    @Test
    @DisplayName("f) le statut seul filtre")
    void statusAloneFilters() {
        assertEquals(2, search("", PartnerStatus.APPROVED, null, null).getTotalElements());
        assertEquals(1, search("", PartnerStatus.SUBMITTED, null, null).getTotalElements());
    }

    @Test
    @DisplayName("g) les dates filtrent, seules puis ensemble")
    void datesFilter() {
        assertEquals(2, search("", null, JUNE, null).getTotalElements());
        assertEquals(2, search("", null, null, JUNE).getTotalElements());
        assertEquals(1, search("", null, JUNE.minus(1, ChronoUnit.DAYS), JUNE.plus(1, ChronoUnit.DAYS))
                .getTotalElements());
    }

    @Test
    @DisplayName("h) le total compte tous les partenaires filtrés, pas seulement la page")
    void totalElementsCountsEverything() {
        Page<PartnerEntity> firstOfThree = partners.findAll(
                AdminPartnerSpecifications.of("", null, null, null), PageRequest.of(0, 2));

        assertEquals(3, firstOfThree.getTotalElements());
        assertEquals(2, firstOfThree.getContent().size());
        assertEquals(2, firstOfThree.getTotalPages());
    }

    @Test
    @DisplayName("Les filtres se combinent : recherche, statut et dates")
    void filtersCombine() {
        assertEquals(1, search("dideros", PartnerStatus.APPROVED, DECEMBER.minus(1, ChronoUnit.DAYS), null)
                .getTotalElements());
        assertEquals(0, search("dideros", PartnerStatus.SUBMITTED, null, null).getTotalElements());
    }
}
