package com.yeyamo_mobile.api.event_service.enums;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.models.Event;

/**
 * T2-C 5 — C1 : une activite terminee acceptait toujours une participation.
 *
 * <p><strong>La cause racine.</strong> {@code finished = endAt.isBefore(now)}
 * n'existait que dans {@code matchesScope} et {@code summarize}, donc UNIQUEMENT
 * dans la liste « Mes evenements » du partenaire. Le detail public et la garde
 * d'inscription lisaient {@code status}, qui reste {@code PUBLISHED} apres la
 * date de fin : {@code COMPLETED} n'est jamais pose automatiquement, seulement
 * par une transition d'administrateur.</p>
 *
 * <p><strong>Ce que la production a montre.</strong> L'unique activite publiee et
 * terminee est une SORTIE d'explorateur -- du 2026-12-11 12:17 au 15:17 UTC,
 * deux inscrits sur vingt. La regle et le refus s'appliquent donc aux sorties
 * autant qu'aux evenements, et le libelle doit dire « Sortie terminee ».</p>
 *
 * <p><strong>Les fuseaux.</strong> {@code endAt} est un {@code Instant} : « est-il
 * passe ? » se tranche sans fuseau. Africa/Douala n'intervient que pour ECRIRE
 * la date, cote application.</p>
 */
class AFinishedActivityRefusesEveryoneTest {

    private Event activity(Instant startAt, Instant endAt) {
        Event activity = new Event();
        activity.setStartAt(startAt);
        activity.setEndAt(endAt);
        return activity;
    }

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    /** Une activite a venir n'est pas terminee. */
    @Test
    void aFutureActivityIsOpen() {
        Event future = activity(NOW.plus(2, ChronoUnit.DAYS), NOW.plus(3, ChronoUnit.DAYS));
        assertFalse(future.isClosedAt(NOW));
    }

    /** Une activite EN COURS non plus : elle a commence, elle n'est pas finie. */
    @Test
    void anActivityInProgressIsStillOpen() {
        Event running = activity(NOW.minus(1, ChronoUnit.HOURS), NOW.plus(2, ChronoUnit.HOURS));
        assertFalse(running.isClosedAt(NOW), "commencee n'est pas terminee");
    }

    /** Une activite dont la fin est passee est terminee. */
    @Test
    void aFinishedActivityIsClosed() {
        Event finished = activity(NOW.minus(5, ChronoUnit.HOURS), NOW.minus(2, ChronoUnit.HOURS));
        assertTrue(finished.isClosedAt(NOW));
    }

    /** Le cas exact de la production : la sortie du 11 decembre. */
    @Test
    void theRealOutingOfDecemberEleventhIsClosed() {
        Event outing = activity(Instant.parse("2026-12-11T12:17:00Z"), Instant.parse("2026-12-11T15:17:00Z"));
        assertTrue(outing.isClosedAt(NOW));
        // F0.1 : l'instant est passe ici aussi. Ce cas-ci etait sans danger -- sa
        // date est dans le passe, et le restera -- mais une forme sans instant
        // dans ce fichier est exactement ce qui a casse.
        assertEquals(Instant.parse("2026-12-11T15:17:00Z"), outing.closedAt(NOW),
                "closedAt est la date de FIN, pas l'instant du constat");
    }

    /** La bascule se fait a la seconde de la fin, pas avant. */
    @Test
    void theSwitchHappensAtTheEndInstant() {
        Event activity = activity(NOW.minus(2, ChronoUnit.HOURS), NOW);
        assertFalse(activity.isClosedAt(NOW), "a l'instant exact de la fin, pas encore terminee");
        assertTrue(activity.isClosedAt(NOW.plusMillis(1)));
    }

    /**
     * Une activite ouverte n'a pas de date de fermeture.
     *
     * <p><strong>F0.1 : l'instant est passe, il n'est plus lu.</strong> Ce test
     * appelait {@code closedAt()}, qui lisait {@code Instant.now()}, alors que
     * l'activite etait construite relativement a {@code NOW}, fige au 24 decembre.
     * Le 28, cette activite « a venir » etait devenue passee et le test echouait --
     * en accusant un code correct. Il aurait echoue tous les jours suivants.</p>
     */
    @Test
    void anOpenActivityHasNoClosedAt() {
        assertNull(activity(NOW.plus(1, ChronoUnit.DAYS), NOW.plus(2, ChronoUnit.DAYS)).closedAt(NOW));
    }

    /**
     * Et le corollaire : une activite terminee rend bien sa date de fin.
     *
     * <p>Absent jusqu'ici. Sans lui, remplacer {@code closedAt(now)} par
     * {@code return null} ferait passer la suite entiere.</p>
     */
    @Test
    void aFinishedActivityReportsItsEndDate() {
        Instant endedAt = NOW.minus(3, ChronoUnit.HOURS);
        assertEquals(endedAt, activity(NOW.minus(5, ChronoUnit.HOURS), endedAt).closedAt(NOW));
    }

    /** Sans date de fin -- impossible en base, `end_at` est NOT NULL -- jamais terminee. */
    @Test
    void anActivityWithoutAnEndIsNeverClosed() {
        assertFalse(activity(NOW.minus(5, ChronoUnit.DAYS), null).isClosedAt(NOW));
    }

    /** Le refus serveur existe, avec son code, avant « deja commencee ». */
    @Test
    void theServerRefusesWithEventClosedBeforeAlreadyStarted() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        String guard = method(service, "private void ensureRegisterable(Event event) {");
        assertTrue(guard.contains("\"EVENT_CLOSED\""));
        assertTrue(guard.contains("HttpStatus.CONFLICT"));
        assertTrue(guard.indexOf("EVENT_CLOSED") < guard.indexOf("EVENT_ALREADY_STARTED"),
                "une activite finie doit se lire « terminee », pas « deja commencee »");
        assertTrue(guard.contains("closedAt"), "la date doit voyager, pour que l'ecran puisse l'ecrire");
    }

    /** La regle est ecrite UNE fois : plus aucune comparaison en double. */
    @Test
    void theRuleIsWrittenOnlyOnce() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        assertFalse(service.contains("event.getEndAt() != null && event.getEndAt().isBefore(now)"),
                "la comparaison ne doit plus etre recopiee dans le service");
        assertTrue(service.contains("event.isClosedAt(now)"));

        String entity = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/models/Event.java"));
        assertEquals(1, entity.split("endAt != null && endAt.isBefore", -1).length - 1,
                "une seule ecriture de la regle, dans l'entite");
    }

    /** Les reponses portent l'etat, pour que l'application n'ait pas a le deviner. */
    @Test
    void theResponsesCarryTheState() {
        String detail = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/dto/EventResponse.java"));
        assertTrue(detail.contains("event.isClosed()") && detail.contains("event.closedAt()"));

        String summary = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/dto/EventSummaryResponse.java"));
        assertTrue(summary.contains("event.isClosed()") && summary.contains("event.closedAt()"));
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "methode introuvable : " + signature);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
