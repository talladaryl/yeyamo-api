package com.yeyamo_mobile.api.event_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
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

import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventMedia;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;

import jakarta.persistence.EntityManager;

/**
 * G0.2 — reordonner trois photos en trois photos passe aussi.
 *
 * <p><strong>Pourquoi ce second test.</strong> La recette n'a signale le 500 que
 * sur le passage « photos vers video ». Ce n'est pas la video qui le causait : la
 * violation d'unicite se produit des que la position 0 est reecrite, donc un
 * SIMPLE REORDONNANCEMENT echouait de la meme facon. Ce test le montre, et
 * empeche qu'une correction qui ne traiterait que le cas « une seule video »
 * passe pour suffisante.</p>
 *
 * <p>Les trois formes verifiees ici sont celles qui reecrivent la position 0 sans
 * rien supprimer du tout : trois pour trois, l'ordre inverse, et un echange des
 * deux premieres. Aucune ne reduit la galerie, donc aucune ne peut etre sauvee
 * par un retrait qui se trouverait partir en premier.</p>
 *
 * <p>Lancement :
 * {@code mvn -pl event-service test -Dtest=ReplaceEventGalleryReorderTest -Dapi.version=1.44}</p>
 */
@Tag("integration")
@EnabledIf("dockerIsAvailable")
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "yeyamo.outbox.enabled=false",
        "spring.datasource.url=jdbc:tc:postgresql:16-alpine:///event_service_gallery",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.show-sql=false",
        "jwt.secret=01234567890123456789012345678901"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ReplaceEventGalleryReorderTest {

    static boolean dockerIsAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable unavailable) {
            return false;
        }
    }

    @Autowired EventMediaRepository eventMedia;
    @Autowired EntityManager entityManager;

    private EventService service() {
        return new EventService(null, null, null, null, null, null, null, null, null, eventMedia, null, null);
    }

    private void replaceGallery(Event event, List<UUID> mediaIds) {
        try {
            Method method = EventService.class.getDeclaredMethod("replaceGallery", Event.class, List.class);
            method.setAccessible(true);
            method.invoke(service(), event, mediaIds);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(failure.getCause());
        } catch (ReflectiveOperationException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private UUID newEventRow() {
        UUID eventId = UUID.randomUUID();
        entityManager.createNativeQuery("INSERT INTO events "
                        + "(id, place_id, title, start_at, end_at, status, capacity, created_at) "
                        + "VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)")
                .setParameter(1, eventId)
                .setParameter(2, UUID.randomUUID())
                .setParameter(3, "Randonnee au mont Cameroun")
                .setParameter(4, Instant.parse("2027-02-01T06:00:00Z"))
                .setParameter(5, Instant.parse("2027-02-01T16:00:00Z"))
                .setParameter(6, "DRAFT")
                .setParameter(7, 30)
                .setParameter(8, Instant.parse("2026-12-30T10:00:00Z"))
                .executeUpdate();
        entityManager.flush();
        return eventId;
    }

    private static Event eventWith(UUID eventId) {
        Event event = new Event();
        event.setId(eventId);
        return event;
    }

    private List<UUID> seedThreePhotos(UUID eventId) {
        List<UUID> photos = new ArrayList<>();
        for (int position = 0; position < 3; position++) {
            UUID photo = UUID.randomUUID();
            photos.add(photo);
            eventMedia.save(new EventMedia(eventId, photo, position));
        }
        eventMedia.flush();
        entityManager.clear();
        return photos;
    }

    private List<UUID> galleryOf(UUID eventId) {
        entityManager.clear();
        return eventMedia.findByEventIdOrderByPositionAsc(eventId).stream()
                .map(EventMedia::getMediaId)
                .toList();
    }

    @Test
    @DisplayName("Trois photos reordonnees en ordre inverse : trois lignes, dans le nouvel ordre")
    void threePhotosReversed() {
        UUID eventId = newEventRow();
        List<UUID> photos = seedThreePhotos(eventId);
        List<UUID> reversed = List.of(photos.get(2), photos.get(1), photos.get(0));
        Event event = eventWith(eventId);

        assertThatCode(() -> {
            replaceGallery(event, reversed);
            entityManager.flush();
        }).doesNotThrowAnyException();

        assertThat(galleryOf(eventId)).containsExactlyElementsOf(reversed);
        assertThat(event.getCoverMediaId()).isEqualTo(photos.get(2));
    }

    @Test
    @DisplayName("Echanger les deux premieres suffit a reecrire la position 0")
    void swappingTheFirstTwo() {
        UUID eventId = newEventRow();
        List<UUID> photos = seedThreePhotos(eventId);
        List<UUID> swapped = List.of(photos.get(1), photos.get(0), photos.get(2));

        assertThatCode(() -> {
            replaceGallery(eventWith(eventId), swapped);
            entityManager.flush();
        }).doesNotThrowAnyException();

        assertThat(galleryOf(eventId)).containsExactlyElementsOf(swapped);
    }

    @Test
    @DisplayName("Remettre exactement la meme galerie passe, et ne la duplique pas")
    void thatSameGalleryAgain() {
        UUID eventId = newEventRow();
        List<UUID> photos = seedThreePhotos(eventId);

        assertThatCode(() -> {
            replaceGallery(eventWith(eventId), photos);
            entityManager.flush();
        }).doesNotThrowAnyException();

        assertThat(galleryOf(eventId)).containsExactlyElementsOf(photos);
        assertThat(eventMedia.countByEventId(eventId)).isEqualTo(3);
    }

    @Test
    @DisplayName("Passer de trois a cinq photos, le maximum, puis revenir a deux")
    void growThenShrink() {
        UUID eventId = newEventRow();
        seedThreePhotos(eventId);

        List<UUID> five = new ArrayList<>();
        for (int index = 0; index < EventMedia.MAXIMUM; index++) {
            five.add(UUID.randomUUID());
        }
        assertThatCode(() -> {
            replaceGallery(eventWith(eventId), five);
            entityManager.flush();
        }).doesNotThrowAnyException();
        assertThat(galleryOf(eventId)).containsExactlyElementsOf(five);

        List<UUID> two = List.of(five.get(3), five.get(4));
        assertThatCode(() -> {
            replaceGallery(eventWith(eventId), two);
            entityManager.flush();
        }).doesNotThrowAnyException();
        assertThat(galleryOf(eventId)).containsExactlyElementsOf(two);
    }
}
