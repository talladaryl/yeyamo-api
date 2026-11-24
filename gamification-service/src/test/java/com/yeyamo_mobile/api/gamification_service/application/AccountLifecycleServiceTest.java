package com.yeyamo_mobile.api.gamification_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.BadgeRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.CounterRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.ProfileEntity;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.ProfileRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.RewardRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.StampRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.XpLedgerRepository;

/** Les trois transitions de la suppression de compte, cote jeu. */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";
    private static final Instant T1 = Instant.parse("2026-03-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-03-01T10:05:00Z");

    private ProfileRepository profiles;
    private BadgeRepository badges;
    private StampRepository stamps;
    private CounterRepository counters;
    private RewardRepository rewards;
    private XpLedgerRepository ledger;
    private AccountLifecycleService service;
    private ProfileEntity profile;

    @BeforeEach
    void setup() {
        profiles = mock(ProfileRepository.class);
        badges = mock(BadgeRepository.class);
        stamps = mock(StampRepository.class);
        counters = mock(CounterRepository.class);
        rewards = mock(RewardRepository.class);
        ledger = mock(XpLedgerRepository.class);
        profile = new ProfileEntity();
        when(profiles.findByUserId(USER)).thenReturn(Optional.of(profile));
        when(profiles.save(any(ProfileEntity.class))).thenAnswer(call -> call.getArgument(0));
        when(ledger.deleteByUserId(anyString())).thenReturn(31);
        service = new AccountLifecycleService(profiles, badges, stamps, counters, rewards, ledger);
    }

    @Test
    void aPendingDeletionLeavesTheLeaderboardWithoutLosingAnything() {
        assertTrue(service.mask(USER, T1));

        assertTrue(profile.isDeactivated());
        assertEquals(T1, profile.getLifecycleEventAt());
        // Rien n'est detruit : seule la ligne de profil est marquee, aucune
        // suppression n'est demandee.
        verify(ledger, never()).deleteByUserId(anyString());
        verify(badges, never()).deleteByUserId(anyString());
    }

    @Test
    void aReactivationPutsThePersonBackAtTheirExactPlace() {
        service.mask(USER, T1);

        assertTrue(service.unmask(USER, T2));

        assertFalse(profile.isDeactivated());
        assertEquals(T2, profile.getLifecycleEventAt());
    }

    @Test
    void anEventOlderThanTheLastOneAppliedIsIgnored() {
        service.mask(USER, T2);

        // La cle de partition est l'identifiant, donc l'ordre est deja garanti
        // par Kafka. Ce curseur est la ceinture par-dessus la bretelle : un
        // rejeu depuis la DLQ ne doit pas ressusciter un etat perime.
        assertFalse(service.unmask(USER, T1));

        assertTrue(profile.isDeactivated());
        assertEquals(T2, profile.getLifecycleEventAt());
    }

    @Test
    void anEventWithoutATimestampIsStillApplied() {
        assertTrue(service.mask(USER, null));
        assertTrue(profile.isDeactivated());
    }

    @Test
    void aPersonWhoNeverPlayedIsNotAnError() {
        when(profiles.findByUserId("inconnu")).thenReturn(Optional.empty());

        // Sans experience, elle n'apparait dans aucun classement : il n'y a
        // rien a masquer, et ce n'est pas une panne.
        assertFalse(service.mask("inconnu", T1));
        verify(profiles, never()).save(any(ProfileEntity.class));
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertFalse(service.mask(null, T1));
        assertFalse(service.unmask("   ", T1));
        assertEquals(0, service.erase(null));
        verify(profiles, never()).findByUserId(anyString());
    }

    @Test
    void erasureRemovesTheSixCarryingTablesButKeepsTheFraudLog() {
        assertEquals(31, service.erase(USER));

        verify(ledger).deleteByUserId(USER);
        verify(badges).deleteByUserId(USER);
        verify(stamps).deleteByUserId(USER);
        verify(counters).deleteByUserId(USER);
        verify(rewards).deleteByUserId(USER);
        verify(profiles).deleteByUserId(USER);
        // fraud_prevention_log n'est pas injecte ici : il est conserve, par
        // coherence avec mission_fraud_alerts. L'effacer offrirait une remise a
        // zero du casier a qui supprime son compte.
    }

    @Test
    void erasureIsAbsorbingBecauseTheProfileRowIsGone() {
        service.erase(USER);
        when(profiles.findByUserId(USER)).thenReturn(Optional.empty());

        // Pas de drapeau `erased` ici : la ligne elle-meme disparait, donc un
        // demasquage arrive ensuite ne trouve plus rien a changer et ne
        // recree pas de profil vide.
        assertFalse(service.unmask(USER, T2));
        verify(profiles, never()).save(any(ProfileEntity.class));
    }

    @Test
    void replayingAnErasureIsHarmless() {
        when(ledger.deleteByUserId(USER)).thenReturn(31, 0);

        assertEquals(31, service.erase(USER));
        assertEquals(0, service.erase(USER));
        assertNotNull(profile);
    }
}
