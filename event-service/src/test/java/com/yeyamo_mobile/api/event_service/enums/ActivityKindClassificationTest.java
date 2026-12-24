package com.yeyamo_mobile.api.event_service.enums;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.models.Event;

/**
 * T2-C 2.3 — Sortie ou evenement : la frontiere, ecrite une seule fois.
 *
 * <p><strong>Le defaut corrige.</strong> La table {@code events} ne portait
 * aucune colonne de type. Une sortie sociale et un evenement billetterie y
 * vivaient melanges, distingues seulement par {@code organizer_type}, et chaque
 * lecture devait rededuire la regle. C'est la cause de C4 : le consommateur de
 * groupes ne regardait que la visibilite, donc l'evenement de partenaire du
 * test 2 a recu un groupe de sortie — un seul identifiant pour les deux
 * modeles.</p>
 */
class ActivityKindClassificationTest {

    /** La regle de classement, identique a celle de la migration. */
    @Test
    void aPartnerOrganiserMakesAnEvent() {
        assertEquals(ActivityKind.EVENT, ActivityKind.of(OrganizerType.PARTNER));
    }

    @Test
    void anExplorerOrganiserMakesAnOuting() {
        assertEquals(ActivityKind.OUTING, ActivityKind.of(OrganizerType.EXPLORER));
    }

    /**
     * Un organisateur inconnu devient une SORTIE : le modele le plus restrictif
     * des deux, ni billetterie ni equipe de controle ni droit de scan. Aucune
     * ligne de production n'est dans ce cas.
     */
    @Test
    void anUnknownOrganiserFallsBackToTheMostRestrictiveModel() {
        assertEquals(ActivityKind.OUTING, ActivityKind.of(null));
    }

    /** Ce que chaque type autorise, lu au meme endroit. */
    @Test
    void eachKindCarriesItsOwnCapabilities() {
        assertTrue(ActivityKind.OUTING.hasDiscussionGroup());
        assertFalse(ActivityKind.OUTING.hasTicketing());
        assertTrue(ActivityKind.EVENT.hasTicketing());
        assertFalse(ActivityKind.EVENT.hasDiscussionGroup());
    }

    /** Une activite d'avant T2-C, sans valeur persistee, est classee pareil. */
    @Test
    void anActivityWithoutAPersistedKindIsStillClassified() {
        Event outing = new Event();
        outing.setOrganizerType(OrganizerType.EXPLORER);
        assertNull(outing.getActivityKind(), "rien n'est persiste sur une activite d'avant T2-C");
        assertEquals(ActivityKind.OUTING, outing.activityKind());

        Event event = new Event();
        event.setOrganizerType(OrganizerType.PARTNER);
        assertEquals(ActivityKind.EVENT, event.activityKind());
    }

    /** La valeur persistee prime sur la deduction. */
    @Test
    void aPersistedKindWins() {
        Event activity = new Event();
        activity.setOrganizerType(OrganizerType.EXPLORER);
        activity.setActivityKind(ActivityKind.EVENT);
        assertEquals(ActivityKind.EVENT, activity.activityKind());
    }

    /** La migration est idempotente, additive, et ne detruit rien. */
    @Test
    void theClassificationMigrationIsIdempotent() {
        String migration = read(Path.of("src/main/resources/db/migration/V17__classify_outings_and_events.sql"));
        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS activity_kind"));
        // Ne touche QUE les lignes nulles : rejouable, et aucune valeur existante
        // n'est ecrasee.
        assertEquals(3, migration.split("activity_kind IS NULL", -1).length - 1,
                "chaque remplissage doit etre garde par activity_kind IS NULL");
        assertTrue(migration.contains("organizer_type = 'PARTNER'"));
        assertTrue(migration.contains("organizer_type = 'EXPLORER'"));
        String statements = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);
        assertFalse(statements.contains("DELETE"));
        assertFalse(statements.contains("TRUNCATE"));
    }

    /** Le type voyage dans l'evenement Kafka, pour que messaging puisse filtrer. */
    @Test
    void theKindTravelsInTheDomainEvent() {
        String payload = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/event/DomainEventPayload.java"));
        assertTrue(payload.contains("ActivityKind activityKind"));

        String publisher = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/event/EventPublisher.java"));
        assertTrue(publisher.contains("event.activityKind()"));
        assertTrue(publisher.contains("payload.put(\"activityKind\""));
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
