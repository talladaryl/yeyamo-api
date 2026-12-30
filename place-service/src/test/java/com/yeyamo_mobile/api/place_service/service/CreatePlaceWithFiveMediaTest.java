package com.yeyamo_mobile.api.place_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.testcontainers.DockerClientFactory;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceResponse;
import com.yeyamo_mobile.api.place_service.enums.MediaType;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.event.PlaceEventPublisher;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

import jakarta.persistence.EntityManager;

/**
 * G0.3 — la charge utile EXACTE du mobile cree un lieu avec ses cinq medias.
 *
 * <p><strong>Ce que la recette a vu.</strong> {@code POST /places} rendait 500
 * ({@code mobile-1798625052004-eq4o1k73}, 10:04:12) sans AUCUNE exception
 * journalisee : seulement {@code status=500}. R18, R19, R20.</p>
 *
 * <p><strong>La cause, et sa date.</strong> {@code PlaceService:361-362} pose
 * l'identifiant du lieu — il le doit, le suffixe de slug deterministe de F0.2 en
 * derive — alors que {@code Place} declarait
 * {@code @GeneratedValue(strategy = GenerationType.UUID)}. Spring Data appelait
 * donc {@code merge} au lieu de {@code persist}, et Hibernate 7.4 levait
 * {@code StaleObjectStateException}. La ligne fautive date du commit
 * {@code 2ad3ec27} du <strong>29/12</strong>, soit la veille de la recette : les
 * lieux crees jusqu'au 28/12 existent, et plus aucun depuis. C'est exactement le
 * meme defaut que l'outbox de ticket-service (G0.1), et la correction est la
 * meme : identifiant assigne, {@code Persistable} pour le dire a Spring Data.</p>
 *
 * <p><strong>Pourquoi aucun test ne l'a vu.</strong>
 * {@code PlaceCreationIsIdempotentTest} et
 * {@code PlaceCreationNeverReturns500OnRetryTest} SIMULENT
 * {@code PlaceRepository} ({@code mock(PlaceRepository.class)}) : un {@code save}
 * simule ne passe jamais par la decision « neuve ou pas » de Spring Data. Et le
 * profil de test du module est en H2 {@code create-drop}, donc sans les colonnes
 * de V5. Il fallait le vrai depot, Flyway et PostGIS.</p>
 *
 * <p><strong>La charge utile n'est pas inventee.</strong> Elle est recopiee de
 * {@code src/app/(partner)/add-place-step4.tsx:59-78} du depot mobile :
 * {@code partnerId}, {@code categoryId}, {@code regionId}, {@code cityId},
 * {@code name}, {@code latitude}, {@code longitude}, {@code address},
 * {@code phone}, {@code website}, puis {@code media[]} en
 * {@code {mediaId, type, displayOrder}}.</p>
 *
 * <p>Lancement :
 * {@code mvn -pl place-service test -Dtest=CreatePlaceWithFiveMediaTest -Dapi.version=1.44}</p>
 */
@Tag("integration")
@EnabledIf("dockerIsAvailable")
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.url=jdbc:tc:postgis:16-3.4:///place_service_create",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.show-sql=false",
        "jwt.secret=01234567890123456789012345678901"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
/*
 * `createdAt` vient de `@CreatedDate`, donc de l'audit JPA, que la production
 * active dans `JpaConfig`. `@DataJpaTest` ne charge pas cette configuration :
 * sans cet import, l'insertion echoue sur
 * `null value in column "created_at"` -- un echec du cablage de test, pas du
 * code teste. On importe donc la VRAIE configuration, pas une copie.
 */
@org.springframework.context.annotation.Import(
        com.yeyamo_mobile.api.place_service.config.JpaConfig.class)
class CreatePlaceWithFiveMediaTest {

    static boolean dockerIsAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable unavailable) {
            return false;
        }
    }

    @Autowired PlaceRepository places;
    @Autowired EntityManager entityManager;

    private static final double LATITUDE = 2.9400;
    private static final double LONGITUDE = 9.9100;

    /** Une region, une ville et une categorie reelles, par leurs colonnes. */
    private record Geography(Region region, City city, PlaceCategory category) {}

    private Geography seedGeography(String suffix) {
        Number regionId = (Number) entityManager.createNativeQuery(
                        "INSERT INTO regions (name, slug, code) VALUES (?1, ?2, ?3) RETURNING id")
                .setParameter(1, "Sud " + suffix).setParameter(2, "sud-" + suffix)
                .setParameter(3, "S" + suffix).getSingleResult();

        Object[] cityRow = (Object[]) entityManager.createNativeQuery(
                        "INSERT INTO cities (region_id, name, slug, latitude, longitude) "
                                + "VALUES (?1, ?2, ?3, ?4, ?5) RETURNING id, city_id_uuid")
                .setParameter(1, regionId.longValue()).setParameter(2, "Kribi " + suffix)
                .setParameter(3, "kribi-" + suffix).setParameter(4, LATITUDE)
                .setParameter(5, LONGITUDE).getSingleResult();

        Number categoryId = (Number) entityManager.createNativeQuery(
                        "INSERT INTO place_categories (name, slug) VALUES (?1, ?2) RETURNING id")
                .setParameter(1, "Plage " + suffix).setParameter(2, "plage-" + suffix)
                .getSingleResult();
        entityManager.flush();
        entityManager.clear();

        Region region = entityManager.find(Region.class, regionId.longValue());
        City city = entityManager.find(City.class, (UUID) cityRow[1]);
        PlaceCategory category = entityManager.find(PlaceCategory.class, categoryId.longValue());
        return new Geography(region, city, category);
    }

    /** Le vrai service, avec le VRAI depot et des doubles pour le reste. */
    private PlaceService service(Geography geography, UUID partnerId) {
        RegionService regions = mock(RegionService.class);
        CityService cities = mock(CityService.class);
        CategoryService categories = mock(CategoryService.class);
        DistrictService districts = mock(DistrictService.class);
        PlaceEventPublisher publisher = mock(PlaceEventPublisher.class);
        PartnerReadModelRepository partners = mock(PartnerReadModelRepository.class);

        when(regions.getEntityById(any())).thenReturn(geography.region());
        when(cities.getEntityById(any())).thenReturn(geography.city());
        when(categories.getById(any())).thenReturn(geography.category());
        return new PlaceService(places, regions, cities, districts, categories, publisher, partners);
    }

    /** La charge utile de {@code add-place-step4.tsx}, cinq medias compris. */
    private PlaceRequest mobilePayload(UUID partnerId, Geography geography, String name, int mediaCount) {
        PlaceRequest request = new PlaceRequest();
        request.setPartnerId(partnerId);
        request.setCategoryId(geography.category().getId());
        request.setRegionId(geography.region().getId());
        request.setCityId(geography.city().getId());
        request.setName(name);
        request.setLatitude(LATITUDE);
        request.setLongitude(LONGITUDE);
        request.setAddress("Route de la plage");
        request.setPhone("+237600000000");
        request.setWebsite("https://exemple.invalid");

        List<PlaceRequest.PlaceMediaRequest> media = new ArrayList<>();
        for (int index = 0; index < mediaCount; index++) {
            PlaceRequest.PlaceMediaRequest entry = new PlaceRequest.PlaceMediaRequest();
            entry.setMediaId(UUID.randomUUID());
            entry.setType(MediaType.IMAGE);
            entry.setDisplayOrder(index);
            media.add(entry);
        }
        request.setMedia(media);
        return request;
    }

    @Test
    @DisplayName("Cinq medias, la charge utile du mobile : 201 et un lieu publie")
    void fiveMediaFromTheMobilePayload() {
        Geography geography = seedGeography("a");
        UUID partnerId = UUID.randomUUID();
        PlaceRequest request = mobilePayload(partnerId, geography, "Falaise A", 5);

        PlaceResponse[] created = new PlaceResponse[1];
        assertThatCode(() -> {
            // Sans acteur : la route d'administration, qui ne demande pas de
            // partenaire approuve. Le chemin d'ecriture est le meme.
            created[0] = service(geography, partnerId).create(request);
            entityManager.flush();
        }).doesNotThrowAnyException();
        entityManager.clear();

        assertThat(created[0]).isNotNull();
        assertThat(created[0].id()).isNotNull();

        Place saved = places.findById(created[0].id()).orElseThrow();
        assertThat(saved.getName()).isEqualTo("Falaise A");
        assertThat(saved.getMedia()).hasSize(5);
        assertThat(saved.getMedia()).extracting(media -> media.getDisplayOrder())
                .containsExactlyInAnyOrder(0, 1, 2, 3, 4);
        assertThat(saved.getCity().getId()).isEqualTo(geography.city().getId());
    }

    @Test
    @DisplayName("La couverture est le media de rang 0, et la carte la retrouve")
    void theCoverIsTheFirstMedia() {
        Geography geography = seedGeography("b");
        UUID partnerId = UUID.randomUUID();
        PlaceRequest request = mobilePayload(partnerId, geography, "Falaise B", 5);
        UUID firstMedia = request.getMedia().get(0).getMediaId();

        PlaceResponse created = service(geography, partnerId).create(request);
        entityManager.flush();
        entityManager.clear();

        /*
         * La projection de carte : c'est elle qui portait la jointure fautive de
         * G0.3. La verifier ICI prouve que creation et lecture de carte
         * fonctionnent sur la MEME donnee, ce qu'aucun des deux tests pris
         * separement ne montre.
         */
        List<Object[]> cards = places.findCardFieldsByIds(List.of(created.id()));
        assertThat(cards).hasSize(1);
        assertThat((String) cards.get(0)[1]).isEqualTo("Kribi b");
        assertThat((UUID) cards.get(0)[2]).isEqualTo(firstMedia);
    }

    @Test
    @DisplayName("Un seul media passe aussi : la limite basse n'est pas un cas a part")
    void oneMediaIsEnough() {
        Geography geography = seedGeography("c");
        UUID partnerId = UUID.randomUUID();

        PlaceResponse created = service(geography, partnerId)
                .create(mobilePayload(partnerId, geography, "Falaise C", 1));
        entityManager.flush();
        entityManager.clear();

        assertThat(places.findById(created.id()).orElseThrow().getMedia()).hasSize(1);
    }

    @Test
    @DisplayName("Le lieu cree est relisible, et une modification reste un merge")
    void theCreatedPlaceCanBeUpdatedAfterwards() {
        Geography geography = seedGeography("d");
        UUID partnerId = UUID.randomUUID();
        PlaceResponse created = service(geography, partnerId)
                .create(mobilePayload(partnerId, geography, "Falaise D", 2));
        entityManager.flush();
        entityManager.clear();

        /*
         * Le drapeau `fresh` de `Persistable` doit retomber a faux apres la
         * relecture, sans quoi cet enregistrement deviendrait un INSERT en
         * double. C'est le risque introduit par la correction, donc il se teste.
         */
        Place reloaded = places.findById(created.id()).orElseThrow();
        reloaded.setPhone("+237699999999");
        assertThatCode(() -> {
            places.save(reloaded);
            entityManager.flush();
        }).doesNotThrowAnyException();
        entityManager.clear();

        // Un seul lieu porte ce nom : si l'enregistrement avait reinsere, il y en aurait deux.
        assertThat(countPlacesNamed("Falaise D")).isEqualTo(1);
        assertThat(places.findById(created.id()).orElseThrow().getPhone()).isEqualTo("+237699999999");
    }

    private long countPlacesNamed(String name) {
        Number total = (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM places WHERE name = ?1")
                .setParameter(1, name).getSingleResult();
        return total.longValue();
    }

    @Test
    @DisplayName("Le lieu cree est PUBLIE quand il vient d'un partenaire approuve")
    void aPlaceFromAnApprovedPartnerIsPublished() {
        Geography geography = seedGeography("e");
        UUID partnerId = UUID.randomUUID();
        var partners = mock(PartnerReadModelRepository.class);
        var partner = mock(PartnerReadModel.class);
        when(partner.getOwnerUserId()).thenReturn("auth-5");
        when(partner.isApproved()).thenReturn(true);
        when(partners.findById(partnerId)).thenReturn(Optional.of(partner));

        RegionService regions = mock(RegionService.class);
        CityService cities = mock(CityService.class);
        CategoryService categories = mock(CategoryService.class);
        when(regions.getEntityById(any())).thenReturn(geography.region());
        when(cities.getEntityById(any())).thenReturn(geography.city());
        when(categories.getById(any())).thenReturn(geography.category());
        PlaceService withPartner = new PlaceService(places, regions, cities,
                mock(DistrictService.class), categories, mock(PlaceEventPublisher.class), partners);

        PlaceResponse created = withPartner.create(
                mobilePayload(partnerId, geography, "Falaise E", 5), "auth-5", "mobile-cle-e");
        entityManager.flush();
        entityManager.clear();

        Place saved = places.findById(created.id()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(PlaceStatus.PUBLISHED);
        assertThat(saved.isClaimed()).isTrue();
        assertThat(saved.getIdempotencyKey()).isEqualTo("mobile-cle-e");
    }
}
