package com.yeyamo_mobile.api.user_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.support.TransactionTemplate;

import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileStatus;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;

/**
 * T2-A 7.1 et 7.2. Noter l'activite ne reecrit plus le profil.
 *
 * <p><strong>Le defaut mesure en production.</strong>
 * {@code POST /api/v1/users/me/activity} repondait 500 :
 * {@code ObjectOptimisticLockingFailureException: Unexpected row count (expected
 * row count 1 but was 0)}, avec la requete
 * {@code update user_profiles set <TOUTES les colonnes> ... where id=? and
 * version=?}. Le mobile envoyait DEUX appels a quelques millisecondes
 * d'intervalle, et le second perdait la course. La version du profil d'auth 55
 * etait montee a 63, celle d'auth 4 a 44 : autant de reecritures completes.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : dix appels
 * concurrents produisaient des conflits, et la version augmentait.</p>
 */
@DataJpaTest
/*
 * Pas de transaction ambiante : `@DataJpaTest` en ouvre une et l'annule a la
 * fin, donc la ligne semee ne serait visible QUE dans le fil du test. Les dix
 * appels concurrents, eux, tournent dans leurs propres transactions et ne
 * verraient aucun profil a mettre a jour. Chaque test ouvre donc sa transaction
 * explicitement, et nettoie ce qu'il a ecrit.
 */
@org.springframework.transaction.annotation.Transactional(
        propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
class ActivityDoesNotRewriteTheProfileTest {

    @Autowired private SpringDataUserProfileRepository repository;
    @Autowired private TransactionTemplate transactions;

    private UserProfileEntity profile;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        profile = new UserProfileEntity();
        profile.setId(java.util.UUID.randomUUID());
        profile.setAuthUserId("55");
        profile.setDisplayName("Explorateur");
        profile.setLanguage(Language.FRENCH);
        profile.setVisibility(ProfileVisibility.PUBLIC);
        profile.setStatus(ProfileStatus.ACTIVE);
        profile.setCreatedAt(Instant.now());
        profile.setUpdatedAt(Instant.now());
        profile.setLastActiveAt(Instant.now().minus(1, ChronoUnit.HOURS));
        profile = repository.saveAndFlush(profile);
    }

    @Test
    @DisplayName("dix appels concurrents : aucune erreur, et une seule écriture")
    void tenConcurrentCallsNeverFail() throws Exception {
        Instant now = Instant.now();
        Instant notBefore = now.minusSeconds(300);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            List<Callable<Integer>> calls = java.util.Collections.nCopies(10,
                    () -> transactions.execute(status -> repository.touchActivity("55", now, notBefore)));
            List<Future<Integer>> results = pool.invokeAll(calls, 30, TimeUnit.SECONDS);
            int written = 0;
            for (Future<Integer> result : results) {
                // Aucune ne lève : c'est tout l'objet du test. Une exception ici
                // ferait échouer `result.get()`.
                written += result.get();
            }
            assertEquals(1, written, "une seule des dix écritures passe, les neuf autres rendent 0");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("la version du profil ne bouge pas")
    void theProfileVersionDoesNotMove() {
        long before = repository.findById(profile.getId()).orElseThrow().getVersion();

        transactions.execute(status -> repository.touchActivity("55",
                Instant.now(), Instant.now().minusSeconds(300)));

        long after = repository.findById(profile.getId()).orElseThrow().getVersion();
        assertEquals(before, after, "une mise à jour technique n'incrémente pas la version");
    }

    @Test
    @DisplayName("un champ modifié en parallèle n'est jamais écrasé")
    void aFieldChangedInParallelIsNeverOverwritten() {
        // La biographie est modifiée comme le ferait l'écran « Modifier le profil ».
        transactions.execute(status -> {
            UserProfileEntity live = repository.findById(profile.getId()).orElseThrow();
            live.setBio("Ma nouvelle biographie");
            return repository.saveAndFlush(live);
        });

        transactions.execute(status -> repository.touchActivity("55",
                Instant.now(), Instant.now().minusSeconds(300)));

        UserProfileEntity reloaded = repository.findById(profile.getId()).orElseThrow();
        assertEquals("Ma nouvelle biographie", reloaded.getBio(),
                "l'écriture d'activité ne porte que sur ses propres colonnes");
        assertNotNull(reloaded.getLastActiveAt());
    }

    @Test
    @DisplayName("la limitation de fréquence est appliquée en base")
    void theThrottleIsEnforcedInTheDatabase() {
        Instant first = Instant.now();
        Integer written = transactions.execute(status ->
                repository.touchActivity("55", first, first.minusSeconds(300)));
        assertEquals(1, written);

        // Immédiatement après : la dernière activité est trop récente.
        Integer again = transactions.execute(status ->
                repository.touchActivity("55", Instant.now(), first.minusSeconds(1)));
        assertEquals(0, again, "rien n'est écrit, et rien n'échoue");
    }

    @Test
    @DisplayName("une connexion est toujours notée, et fixe les deux dates")
    void aLoginIsAlwaysRecorded() {
        Instant now = Instant.now();
        Integer written = transactions.execute(status -> repository.touchLogin("55", now));

        assertEquals(1, written);
        UserProfileEntity reloaded = repository.findById(profile.getId()).orElseThrow();
        assertNotNull(reloaded.getLastLoginAt());
        assertTrue(reloaded.getLastActiveAt().isAfter(now.minusSeconds(5)));
    }

    @Test
    @DisplayName("un compte sans profil n'écrit rien et ne lève rien")
    void anAccountWithoutAProfileIsHarmless() {
        Integer written = transactions.execute(status -> repository.touchActivity("1",
                Instant.now(), Instant.now().minusSeconds(300)));

        assertEquals(0, written);
    }
}
