package com.yeyamo_mobile.api.event_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
 * G0.2 — remplacer trois photos par une video ne leve plus de violation
 * d'unicite.
 *
 * <p><strong>Le defaut.</strong> {@code event_media} porte
 * {@code UNIQUE (event_id, position)} ({@code V13__partner_events.sql:26}).
 * {@code EventService.replaceGallery} retirait les anciennes lignes par le
 * retrait derive {@code deleteByEventId}, qui les CHARGE puis les retire du
 * contexte sans emettre les {@code DELETE}, puis inserait les nouvelles. La file
 * d'actions d'Hibernate ayant un ordre fixe ou les insertions precedent les
 * suppressions, la nouvelle ligne en position 0 rencontrait l'ancienne :
 * {@code duplicate key value violates unique constraint
 * "uk_event_media_position"}. {@code PUT /events/{id}} rendait 500 — R29, R30,
 * R33, R34.</p>
 *
 * <p><strong>Pourquoi un vrai PostgreSQL.</strong> Le profil de test du module
 * est en H2 avec {@code ddl-auto=create-drop} et {@code flyway.enabled=false} :
 * le schema y vient des annotations de l'entite, et {@code EventMedia} ne declare
 * AUCUNE contrainte d'unicite — elle n'existe que dans la migration. Sur H2, ce
 * defaut est donc invisible, quoi qu'on teste. Il fallait Flyway et PostgreSQL.</p>
 *
 * <p><strong>Ce qui est conduit.</strong> La vraie methode {@code replaceGallery}
 * du vrai {@code EventService}, cablee sur le vrai depot. Elle est privee ; le
 * test l'atteint par reflexion plutot que de la recopier, parce qu'une copie
 * resterait verte le jour ou l'originale regresse.</p>
 *
 * <p>Lancement :
 * {@code mvn -pl event-service test -Dtest=ReplaceEventGalleryWithVideoTest -Dapi.version=1.44}</p>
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
class ReplaceEventGalleryWithVideoTest {

    /** Vrai seulement si Docker repond. Toute erreur vaut « absent » : ignore, jamais rouge. */
    static boolean dockerIsAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable unavailable) {
            return false;
        }
    }

    @Autowired EventMediaRepository eventMedia;
    @Autowired EntityManager entityManager;

    /**
     * Le vrai service, avec le seul depot dont {@code replaceGallery} a besoin.
     * Le constructeur complet accepte {@code null} pour tout le reste : c'est deja
     * ainsi que le module cable ses dependances facultatives.
     */
    private EventService service() {
        return new EventService(null, null, null, null, null, null, null, null, null, eventMedia, null, null);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = EventService.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, arguments);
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
                .setParameter(3, "Soiree a Kribi")
                .setParameter(4, Instant.parse("2027-01-15T18:00:00Z"))
                .setParameter(5, Instant.parse("2027-01-15T23:00:00Z"))
                .setParameter(6, "DRAFT")
                .setParameter(7, 100)
                .setParameter(8, Instant.parse("2026-12-30T10:00:00Z"))
                .executeUpdate();
        entityManager.flush();
        return eventId;
    }

    private Event eventWith(UUID eventId) {
        Event event = new Event();
        event.setId(eventId);
        return event;
    }

    private void seedThreePhotos(UUID eventId) {
        for (int position = 0; position < 3; position++) {
            eventMedia.save(new EventMedia(eventId, UUID.randomUUID(), position));
        }
        eventMedia.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("Trois photos remplacees par une video : une seule ligne, en position 0")
    void threePhotosBecomeOneVideo() {
        UUID eventId = newEventRow();
        seedThreePhotos(eventId);
        UUID video = UUID.randomUUID();
        Event event = eventWith(eventId);

        assertThatCode(() -> {
            call(service(), "replaceGallery", new Class<?>[] { Event.class, List.class },
                    event, List.of(video));
            entityManager.flush();
        }).doesNotThrowAnyException();
        entityManager.clear();

        List<EventMedia> rows = eventMedia.findByEventIdOrderByPositionAsc(eventId);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getPosition()).isZero();
        assertThat(rows.get(0).getMediaId()).isEqualTo(video);
        // L'ancienne galerie a disparu : aucune des trois photos ne subsiste.
        assertThat(rows.get(0).getMediaId()).isEqualTo(video);
        // La position 0 devient la couverture, c'est le contrat de la methode.
        assertThat(event.getCoverMediaId()).isEqualTo(video);
    }

    @Test
    @DisplayName("La couverture passe en VIDEO quand le media en position 0 est une video")
    void coverMediaTypeBecomesVideo() {
        UUID eventId = newEventRow();
        seedThreePhotos(eventId);
        UUID video = UUID.randomUUID();
        Event event = eventWith(eventId);

        call(service(), "replaceGallery", new Class<?>[] { Event.class, List.class },
                event, List.of(video));
        entityManager.flush();
        call(service(), "applyCoverMediaType", new Class<?>[] { Event.class, Map.class },
                event, Map.of(video, "VIDEO"));

        assertThat(event.getCoverMediaType()).isEqualTo("VIDEO");
    }

    @Test
    @DisplayName("Une galerie vide efface tout, sans laisser de ligne orpheline")
    void anEmptyGalleryClearsEverything() {
        UUID eventId = newEventRow();
        seedThreePhotos(eventId);

        assertThatCode(() -> {
            call(service(), "replaceGallery", new Class<?>[] { Event.class, List.class },
                    eventWith(eventId), List.of());
            entityManager.flush();
        }).doesNotThrowAnyException();
        entityManager.clear();

        assertThat(eventMedia.findByEventIdOrderByPositionAsc(eventId)).isEmpty();
        assertThat(eventMedia.countByEventId(eventId)).isZero();
    }

    @Test
    @DisplayName("Le meme media envoye deux fois ne produit qu'une ligne : les positions restent uniques")
    void duplicatesAreCollapsed() {
        UUID eventId = newEventRow();
        UUID photo = UUID.randomUUID();

        assertThatCode(() -> {
            call(service(), "replaceGallery", new Class<?>[] { Event.class, List.class },
                    eventWith(eventId), List.of(photo, photo));
            entityManager.flush();
        }).doesNotThrowAnyException();
        entityManager.clear();

        assertThat(eventMedia.findByEventIdOrderByPositionAsc(eventId)).hasSize(1);
    }
}
