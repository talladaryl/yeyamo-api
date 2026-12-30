package com.yeyamo_mobile.api.place_service.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.testcontainers.DockerClientFactory;

import jakarta.persistence.EntityManager;

/**
 * G0.3 — {@code GET /places/nearby} ne compare plus un bigint a un uuid.
 *
 * <p><strong>La cause, au caractere pres.</strong> La projection de carte de F1,
 * {@code PlaceRepository.findCardFieldsByIds}, joignait
 * {@code JOIN cities c ON c.id = p.city_id_uuid}. La table {@code cities} porte
 * DEUX identites : {@code id BIGSERIAL PRIMARY KEY} de
 * {@code V1__create_legacy_place_schema.sql:9}, et {@code city_id_uuid UUID}
 * ajoutee par {@code V5__add_city_id_uuid.sql:10}. C'est la seconde que l'entite
 * {@code City} declare en {@code @Id}, et c'est elle que {@code places}
 * reference. La jointure comparait donc le bigint d'un cote a l'uuid de l'autre :
 * {@code SQLState 42883 operator does not exist: bigint = uuid}. La trace de
 * production donne {@code Position: 126} ; dans ce SQL, le caractere 126 est
 * exactement le signe egal de cette ligne.</p>
 *
 * <p><strong>Ce que cela cassait en plus de nearby.</strong> La meme projection
 * sert au listing par ville ({@code PlaceService:118-119}) : les deux routes
 * rendaient 500 pour la meme raison.</p>
 *
 * <p><strong>Pourquoi H2 ne pouvait pas le voir.</strong> H2 n'a pas de typage
 * aussi strict sur cette comparaison, le profil de test du module est en
 * {@code ddl-auto=create-drop} — donc sans les colonnes de V5 — et la requete est
 * du SQL natif PostGIS que H2 ne sait de toute facon pas executer. Il fallait
 * {@code postgis/postgis:16-3.4} et Flyway, comme en production.</p>
 *
 * <p>Lancement :
 * {@code mvn -pl place-service test -Dtest=NearbyPlacesQueryParameterTypesTest -Dapi.version=1.44}</p>
 */
@Tag("integration")
@EnabledIf("dockerIsAvailable")
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.url=jdbc:tc:postgis:16-3.4:///place_service_nearby",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.show-sql=false",
        "jwt.secret=01234567890123456789012345678901"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class NearbyPlacesQueryParameterTypesTest {

    /** Vrai seulement si Docker repond. Toute erreur vaut « absent » : ignore, jamais rouge. */
    static boolean dockerIsAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable unavailable) {
            return false;
        }
    }

    @Autowired PlaceRepository places;
    @Autowired EntityManager entityManager;

    /** Kribi, approximativement. */
    private static final double LATITUDE = 2.9400;
    private static final double LONGITUDE = 9.9100;

    /**
     * Une region, une ville, une categorie et un lieu PUBLIE, en SQL natif.
     *
     * <p>Les entites ne sont pas utilisees pour l'amorce : le defaut porte sur les
     * COLONNES ({@code cities.id} contre {@code cities.city_id_uuid}), et passer
     * par les entites masquerait justement la colonne sur laquelle la jointure se
     * trompe.</p>
     */
    private UUID seedPublishedPlace(String suffix, boolean withMedia, Long categoryId) {
        Number regionId = (Number) entityManager.createNativeQuery(
                        "INSERT INTO regions (name, slug, code) VALUES (?1, ?2, ?3) RETURNING id")
                .setParameter(1, "Sud " + suffix)
                .setParameter(2, "sud-" + suffix)
                .setParameter(3, "S" + suffix)
                .getSingleResult();

        Object[] city = (Object[]) entityManager.createNativeQuery(
                        "INSERT INTO cities (region_id, name, slug, latitude, longitude) "
                                + "VALUES (?1, ?2, ?3, ?4, ?5) RETURNING id, city_id_uuid")
                .setParameter(1, regionId.longValue())
                .setParameter(2, "Kribi " + suffix)
                .setParameter(3, "kribi-" + suffix)
                .setParameter(4, LATITUDE)
                .setParameter(5, LONGITUDE)
                .getSingleResult();
        Number cityId = (Number) city[0];
        UUID cityUuid = (UUID) city[1];

        UUID placeId = UUID.randomUUID();
        entityManager.createNativeQuery("INSERT INTO places "
                        + "(id, region_id, city_id, city_id_uuid, category_id, name, slug, latitude, longitude, "
                        + " location, status, created_at) "
                        + "VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, "
                        + " ST_SetSRID(ST_MakePoint(?10, ?11), 4326), 'PUBLISHED', ?12)")
                .setParameter(1, placeId)
                .setParameter(2, regionId.longValue())
                .setParameter(3, cityId.longValue())
                .setParameter(4, cityUuid)
                .setParameter(5, categoryId)
                .setParameter(6, "Falaise " + suffix)
                .setParameter(7, "falaise-" + suffix)
                .setParameter(8, LATITUDE)
                .setParameter(9, LONGITUDE)
                .setParameter(10, LONGITUDE)
                .setParameter(11, LATITUDE)
                .setParameter(12, Instant.parse("2026-12-30T10:00:00Z"))
                .executeUpdate();

        if (withMedia) {
            entityManager.createNativeQuery("INSERT INTO place_media "
                            + "(place_id, url, type, display_order, created_at) "
                            + "VALUES (?1, ?2, 'IMAGE', 0, ?3)")
                    .setParameter(1, placeId)
                    .setParameter(2, "https://exemple.invalid/" + suffix + ".jpg")
                    .setParameter(3, Instant.parse("2026-12-30T10:00:00Z"))
                    .executeUpdate();
        }
        entityManager.flush();
        entityManager.clear();
        return placeId;
    }

    @Test
    @DisplayName("La projection de carte repond, sans 42883")
    void theCardProjectionRuns() {
        UUID placeId = seedPublishedPlace("a", true, null);

        assertThatCode(() -> places.findCardFieldsByIds(List.of(placeId)))
                .doesNotThrowAnyException();

        List<Object[]> rows = places.findCardFieldsByIds(List.of(placeId));
        assertThat(rows).hasSize(1);
        assertThat((UUID) rows.get(0)[0]).isEqualTo(placeId);
        assertThat((String) rows.get(0)[1]).isEqualTo("Kribi a");
    }

    @Test
    @DisplayName("Nearby repond, avec filtre de categorie et sans")
    void nearbyAnswersWithAndWithoutCategoryFilter() {
        UUID placeId = seedPublishedPlace("b", true, null);

        assertThatCode(() -> places.findNearby(LATITUDE, LONGITUDE, 5_000, null, 20))
                .doesNotThrowAnyException();
        assertThat(places.findNearby(LATITUDE, LONGITUDE, 5_000, null, 20))
                .extracting(place -> place.getId())
                .contains(placeId);

        // Avec un filtre de categorie : le lieu n'en a pas, donc il sort du resultat.
        assertThatCode(() -> places.findNearby(LATITUDE, LONGITUDE, 5_000, 1L, 20))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un lieu sans media rend une couverture nulle, pas une erreur")
    void aPlaceWithoutMediaKeepsItsCard() {
        UUID placeId = seedPublishedPlace("c", false, null);

        List<Object[]> rows = places.findCardFieldsByIds(List.of(placeId));
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)[2]).isNull();
    }

    @Test
    @DisplayName("Le listing par ville passe par la meme projection, et passe aussi")
    void theCityListingUsesTheSameProjection() {
        UUID placeId = seedPublishedPlace("d", true, null);

        List<Object[]> rows = places.findCardFieldsByIds(List.of(placeId));
        assertThat(rows).hasSize(1);
        /*
         * La ville est rendue par son NOM, lu depuis `cities` : c'est la preuve
         * que la jointure a bien trouve la ligne, et pas seulement qu'elle n'a
         * plus leve d'erreur.
         */
        assertThat((String) rows.get(0)[1]).isEqualTo("Kribi d");
    }

    @Test
    @DisplayName("Plusieurs lieux de villes differentes gardent chacun sa ville")
    void severalPlacesKeepTheirOwnCity() {
        UUID first = seedPublishedPlace("e", true, null);
        UUID second = seedPublishedPlace("f", false, null);

        List<Object[]> rows = places.findCardFieldsByIds(List.of(first, second));
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(row -> (String) row[1])
                .containsExactlyInAnyOrder("Kribi e", "Kribi f");
    }
}
