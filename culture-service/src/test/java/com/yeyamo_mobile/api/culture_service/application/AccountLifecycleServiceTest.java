package com.yeyamo_mobile.api.culture_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.culture_service.domain.CultureChallengeSubmission;
import com.yeyamo_mobile.api.culture_service.domain.CultureDeactivatedAuthor;
import com.yeyamo_mobile.api.culture_service.infrastructure.persistence.ChallengeRepositories;
import com.yeyamo_mobile.api.culture_service.infrastructure.persistence.CultureRepositories;

/** Les trois transitions de la suppression de compte, cote culture. */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";
    private static final Instant T1 = Instant.parse("2026-03-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-03-01T10:05:00Z");

    private final Map<String, CultureDeactivatedAuthor> rows = new HashMap<>();
    private final List<CultureChallengeSubmission> owned = new ArrayList<>();

    private ChallengeRepositories.DeactivatedAuthors lifecycles;
    private ChallengeRepositories.Submissions submissions;
    private ChallengeRepositories.Participants participants;
    private CultureRepositories.Attempts attempts;
    private CultureRepositories.RecipeRevisions revisions;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        lifecycles = mock(ChallengeRepositories.DeactivatedAuthors.class);
        submissions = mock(ChallengeRepositories.Submissions.class);
        participants = mock(ChallengeRepositories.Participants.class);
        attempts = mock(CultureRepositories.Attempts.class);
        revisions = mock(CultureRepositories.RecipeRevisions.class);

        when(lifecycles.findById(anyString()))
                .thenAnswer(call -> Optional.ofNullable(rows.get(call.<String>getArgument(0))));
        when(lifecycles.save(any(CultureDeactivatedAuthor.class))).thenAnswer(call -> {
            CultureDeactivatedAuthor row = call.getArgument(0);
            rows.put(row.getUserId(), row);
            return row;
        });
        when(submissions.findByUserId(anyString())).thenReturn(owned);
        when(submissions.save(any(CultureChallengeSubmission.class))).thenAnswer(call -> call.getArgument(0));
        when(participants.deleteByUserId(anyString())).thenReturn(2);
        when(attempts.deleteByUserId(anyString())).thenReturn(5);
        when(revisions.deleteInFlightByAuthor(anyString())).thenReturn(1);

        service = new AccountLifecycleService(lifecycles, submissions, participants, attempts, revisions);
    }

    private CultureChallengeSubmission accepted() {
        return CultureChallengeSubmission.create(USER, UUID.randomUUID(), UUID.randomUUID(), null,
                List.of(), "bas", null, false, null);
    }

    @Test
    void aPendingDeletionHidesTheContributionsWithoutDestroyingThem() {
        owned.add(accepted());

        assertTrue(service.mask(USER, T1));

        CultureDeactivatedAuthor row = rows.get(USER);
        assertTrue(row.isMasked());
        assertFalse(row.isErased());
        assertEquals(T1, row.getLastEventAt());
        // La lecture publique des soumissions filtre sur cette ligne ; rien
        // n'est retire ni retracte a ce stade.
        assertEquals(CultureChallengeSubmission.Status.ACCEPTED, owned.get(0).getStatus());
        verify(participants, never()).deleteByUserId(anyString());
    }

    @Test
    void aReactivationBringsTheContributionsBackAsTheyWere() {
        service.mask(USER, T1);
        owned.add(accepted());

        assertTrue(service.unmask(USER, T2));

        assertFalse(rows.get(USER).isMasked());
        assertEquals(T2, rows.get(USER).getLastEventAt());
        assertEquals(CultureChallengeSubmission.Status.ACCEPTED, owned.get(0).getStatus());
    }

    @Test
    void anEventOlderThanTheLastOneAppliedIsIgnored() {
        service.mask(USER, T2);

        assertFalse(service.unmask(USER, T1));

        assertTrue(rows.get(USER).isMasked());
        assertEquals(T2, rows.get(USER).getLastEventAt());
    }

    @Test
    void erasureWithdrawsTheSubmissionsAndClearsTheRest() {
        owned.add(accepted());
        owned.add(accepted());

        assertEquals(2, service.erase(USER, T1));

        // WITHDRAWN est le chemin de retrait que le service connait deja, et
        // que la lecture publique filtre deja.
        assertTrue(owned.stream()
                .allMatch(s -> s.getStatus() == CultureChallengeSubmission.Status.WITHDRAWN));
        verify(participants).deleteByUserId(USER);
        verify(attempts).deleteByUserId(USER);
        // Seules les revisions en cours : une revision approuvee est la
        // provenance d'une recette publiee que d'autres lisent.
        verify(revisions).deleteInFlightByAuthor(USER);
    }

    @Test
    void erasureKeepsTheRowMaskedUnlikeAComment() {
        service.erase(USER, T1);

        CultureDeactivatedAuthor row = rows.get(USER);
        assertTrue(row.isErased());
        // Ecart assume avec interaction et messaging, ou `masked` revient a
        // false : une contribution a un defi n'appartient pas a la
        // conversation des autres, elle n'a pas a revenir anonymisee.
        assertTrue(row.isMasked());
    }

    @Test
    void erasureIsAbsorbing() {
        service.erase(USER, T1);

        // Un demasquage arrive apres l'effacement -- une annulation rejouee
        // depuis la DLQ -- ne doit pas faire reapparaitre les contributions.
        assertFalse(service.unmask(USER, T2));
        assertTrue(rows.get(USER).isMasked());
        assertEquals(0, service.erase(USER, T2));
    }

    @Test
    void anAlreadyWithdrawnSubmissionIsNotTouchedAgain() {
        CultureChallengeSubmission already = accepted();
        already.withdraw(USER);
        owned.add(already);
        owned.add(accepted());

        // Une seule retractation comptee : le compteur du journal doit refleter
        // ce que cet appel a vraiment change.
        assertEquals(1, service.erase(USER, T1));
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertFalse(service.mask(null, T1));
        assertFalse(service.unmask("   ", T1));
        assertEquals(0, service.erase(null, T1));
        verify(lifecycles, never()).save(any(CultureDeactivatedAuthor.class));
    }
}
