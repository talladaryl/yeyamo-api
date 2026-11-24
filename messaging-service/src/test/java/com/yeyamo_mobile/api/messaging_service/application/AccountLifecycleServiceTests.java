package com.yeyamo_mobile.api.messaging_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationMemberRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.DeactivatedAuthorEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.DeactivatedAuthorRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.MessageIdempotencyRepository;

/**
 * Les trois transitions de la suppression de compte, côté messagerie.
 *
 * <p>Comme dans interaction-service, le point le moins évident est qu'à
 * l'effacement {@code masked} repasse à <strong>faux</strong> : les messages
 * sont conservés et doivent réapparaître signés « Compte supprimé », alors que
 * pendant le délai de grâce ils étaient cachés.</p>
 */
class AccountLifecycleServiceTests {

    private static final String USER = "user-42";
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    private static Instant later(int minutes) {
        return NOW.plusSeconds(minutes * 60L);
    }

    private final Map<String, DeactivatedAuthorEntity> rows = new HashMap<>();

    private DeactivatedAuthorRepository lifecycles;
    private ConversationMemberRepository members;
    private MessageIdempotencyRepository idempotency;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        rows.clear();
        lifecycles = mock(DeactivatedAuthorRepository.class);
        members = mock(ConversationMemberRepository.class);
        idempotency = mock(MessageIdempotencyRepository.class);

        when(lifecycles.findById(anyString()))
                .thenAnswer(call -> Optional.ofNullable(rows.get(call.<String>getArgument(0))));
        when(lifecycles.save(org.mockito.ArgumentMatchers.any(DeactivatedAuthorEntity.class)))
                .thenAnswer(call -> {
                    DeactivatedAuthorEntity row = call.getArgument(0);
                    rows.put(row.getAuthorId(), row);
                    return row;
                });
        when(members.deleteByUserId(anyString())).thenReturn(3);
        when(idempotency.deleteBySenderId(anyString())).thenReturn(5);

        service = new AccountLifecycleService(lifecycles, members, idempotency);
    }

    // ---- masquage ---------------------------------------------------------

    @Test
    void maskingHidesWithoutDestroyingAnything() {
        assertTrue(service.mask(USER, NOW));

        assertTrue(rows.get(USER).isMasked());
        assertFalse(rows.get(USER).isErased());
        // L'appartenance est masquée, pas supprimée : une réactivation doit
        // rendre exactement l'état précédent.
        verify(members, never()).deleteByUserId(anyString());
        verify(idempotency, never()).deleteBySenderId(anyString());
    }

    @Test
    void cancellingRestoresEverything() {
        service.mask(USER, NOW);

        assertTrue(service.unmask(USER, later(5)));

        assertFalse(rows.get(USER).isMasked());
        verify(members, never()).deleteByUserId(anyString());
    }

    @Test
    void aBlankIdentifierIsRefusedWithoutTouchingAnything() {
        assertFalse(service.mask(null, NOW));
        assertFalse(service.mask("   ", NOW));
        assertEquals(0, service.erase(null, NOW));
        assertTrue(rows.isEmpty());
    }

    // ---- ordre des événements ---------------------------------------------

    @Test
    void aLateDeletionRequestNeverRehidesAReactivatedAccount() {
        service.mask(USER, NOW);
        service.unmask(USER, later(5));

        assertFalse(service.mask(USER, NOW));

        assertFalse(rows.get(USER).isMasked());
    }

    @Test
    void aLateCancellationNeverUnhidesAFreshlyMaskedAccount() {
        service.mask(USER, later(5));

        assertFalse(service.unmask(USER, NOW));

        assertTrue(rows.get(USER).isMasked());
    }

    @Test
    void aNewerEventIsStillApplied() {
        service.mask(USER, NOW);
        service.unmask(USER, later(5));

        assertTrue(service.mask(USER, later(10)));
        assertTrue(rows.get(USER).isMasked());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void erasureRemovesTheMembershipsAndTheIdempotencyKeys() {
        assertEquals(3, service.erase(USER, later(2)));

        verify(members).deleteByUserId(USER);
        verify(idempotency).deleteBySenderId(USER);
    }

    @Test
    void erasureUnmasksSoMessagesComeBackSignedAsADeletedAccount() {
        service.mask(USER, NOW);
        assertTrue(rows.get(USER).isMasked());

        service.erase(USER, later(2));

        // Les messages sont conservés : ils doivent redevenir visibles une fois
        // le compte effacé. C'est user-service qui fournit « Compte supprimé ».
        assertFalse(rows.get(USER).isMasked());
        assertTrue(rows.get(USER).isErased());
    }

    @Test
    void erasureIsAbsorbing() {
        service.erase(USER, later(2));

        assertFalse(service.mask(USER, later(99)));
        assertFalse(service.unmask(USER, later(99)));
        assertTrue(rows.get(USER).isErased());
    }

    @Test
    void replayingTheErasureRemovesNothingMore() {
        service.erase(USER, later(2));

        assertEquals(0, service.erase(USER, later(2)));

        // Un seul passage : la garde absorbante arrête le second.
        verify(members, org.mockito.Mockito.times(1)).deleteByUserId(USER);
    }
}
