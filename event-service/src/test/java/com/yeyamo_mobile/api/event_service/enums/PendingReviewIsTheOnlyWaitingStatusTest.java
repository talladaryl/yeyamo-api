package com.yeyamo_mobile.api.event_service.enums;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.models.Event;

/**
 * T2-C 1.3 — C8 : {@code PENDING} et {@code PENDING_REVIEW} disaient la meme chose.
 *
 * <p>Deux valeurs pour une seule idee — une activite en attente de moderation —
 * obligeaient chaque lecture a ecrire {@code case PENDING, PENDING_REVIEW} :
 * {@code EventService:988}, {@code AdminEventService:10}, et la garde de
 * publication {@code EventService:924}. Tout oubli de l'une des deux valeurs est
 * un defaut silencieux, impossible a voir a la lecture.</p>
 *
 * <p>{@code PENDING_REVIEW} devient le seul statut ECRIT ; {@code PENDING} reste
 * declare comme alias de LECTURE, pour qu'un ancien message Kafka ou un
 * enregistrement residuel reste deserialisable. Les donnees de production du
 * 24/12/2026 ne portent aucune ligne dans l'un ou l'autre (DRAFT 3,
 * PUBLISHED 3) : la migration est sans effet aujourd'hui, et c'est precisement
 * pourquoi elle doit etre idempotente.</p>
 */
class PendingReviewIsTheOnlyWaitingStatusTest {

    /** L'alias reste deserialisable : un ancien message Kafka ne casse pas. */
    @Test
    void theReadAliasStillParses() {
        assertEquals(EventStatus.PENDING, EventStatus.valueOf("PENDING"));
        assertEquals(EventStatus.PENDING_REVIEW, EventStatus.valueOf("PENDING_REVIEW"));
    }

    /** Et il se ramene au statut canonique avant toute ecriture. */
    @Test
    void theAliasResolvesToTheCanonicalStatus() {
        assertEquals(EventStatus.PENDING_REVIEW, EventStatus.PENDING.canonical());
        assertEquals(EventStatus.PENDING_REVIEW, EventStatus.PENDING_REVIEW.canonical());
    }

    /** Les autres statuts ne sont jamais reecrits par la canonisation. */
    @Test
    void everyOtherStatusIsLeftAlone() {
        for (EventStatus status : EventStatus.values()) {
            if (status == EventStatus.PENDING) continue;
            assertSame(status, status.canonical(), status.name() + " ne doit pas changer");
        }
    }

    /** Une seule lecture remplace les paires `case PENDING, PENDING_REVIEW`. */
    @Test
    void bothValuesAreReadAsAwaitingReview() {
        assertTrue(EventStatus.PENDING.isAwaitingReview());
        assertTrue(EventStatus.PENDING_REVIEW.isAwaitingReview());
        assertFalse(EventStatus.DRAFT.isAwaitingReview());
        assertFalse(EventStatus.PUBLISHED.isAwaitingReview());
        assertFalse(EventStatus.COMPLETED.isAwaitingReview());
    }

    /** Une activite naissante n'est plus creee avec l'alias. */
    @Test
    void aNewEventIsBornWithTheCanonicalStatus() {
        assertEquals(EventStatus.PENDING_REVIEW, new Event().getStatus());
    }

    /**
     * Aucun chemin d'ecriture ne pose plus l'alias.
     *
     * <p>Le test lit le code du service : une AFFECTATION de {@code PENDING} ne
     * doit plus apparaitre. Une comparaison ({@code == PENDING}, {@code case
     * PENDING}) reste permise : c'est une lecture, et c'est l'alias qui doit
     * continuer de fonctionner.</p>
     */
    @Test
    void noWritePathStillSetsTheAlias() {
        List<Path> sources = List.of(
                Path.of("src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"),
                Path.of("src/main/java/com/yeyamo_mobile/api/event_service/service/AdminEventService.java"),
                Path.of("src/main/java/com/yeyamo_mobile/api/event_service/models/Event.java"));
        sources.forEach(source -> {
            String code = read(source);
            assertFalse(code.contains("= EventStatus.PENDING;"),
                    source + " ecrit encore l'alias comme valeur par defaut");
            assertFalse(code.contains("setStatus(EventStatus.PENDING)"),
                    source + " ecrit encore l'alias");
            assertFalse(code.contains(": EventStatus.PENDING)"),
                    source + " ecrit encore l'alias dans une expression conditionnelle");
        });
    }

    /** La migration de fusion existe, est idempotente, et ne detruit rien. */
    @Test
    void theMergeMigrationIsIdempotentAndDestroysNothing() {
        String migration = read(Path.of("src/main/resources/db/migration/V16__merge_pending_review_status.sql"));
        assertTrue(migration.contains("WHERE status = 'PENDING'"),
                "la migration doit cibler le seul alias");
        assertTrue(migration.contains("SET status = 'PENDING_REVIEW'"));
        // Les commentaires de la migration CITENT « DELETE » et « TRUNCATE » pour
        // dire qu'elle n'en contient pas : l'assertion ne porte donc que sur les
        // instructions, lignes de commentaire retirees.
        String statements = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);
        assertFalse(statements.contains("DELETE"));
        assertFalse(statements.contains("TRUNCATE"));
        assertFalse(statements.contains("= NULL"), "aucune valeur existante n'est effacee");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
