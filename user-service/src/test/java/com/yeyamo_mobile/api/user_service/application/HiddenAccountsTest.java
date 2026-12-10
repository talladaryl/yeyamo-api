package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;

/**
 * C5 K4 — les comptes qu'un service tiers doit masquer dans une liste.
 *
 * <p>Le blocage compte dans les deux sens : celui que j'ai bloque n'apparait pas
 * dans mes listes, et celui qui m'a bloque non plus. La reponse est en
 * identifiants d'authentification, les seuls que les autres services
 * connaissent.</p>
 */
class HiddenAccountsTest {

    private UserProfileRepository profiles;
    private SpringDataBlockRepository blocks;
    private SocialGraphService service;
    private UserProfile owner;

    @BeforeEach
    void setUp() {
        profiles = mock(UserProfileRepository.class);
        blocks = mock(SpringDataBlockRepository.class);
        service = new SocialGraphService(profiles, mock(SpringDataFollowRepository.class), blocks,
                mock(SpringDataMuteRepository.class), mock(OutboxPort.class),
                mock(com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService.class));
        owner = UserProfile.create("author-123", "Auteur");
        when(profiles.findByAuthUserId("author-123")).thenReturn(Optional.of(owner));
    }

    @Test
    @DisplayName("Les deux sens du blocage sont masqués")
    void bothDirectionsAreHidden() {
        UserProfile blocked = UserProfile.create("blocked-1", "Bloque");
        UserProfile blocker = UserProfile.create("blocker-2", "Bloqueur");
        when(blocks.findBlockedIds(owner.getId())).thenReturn(List.of(blocked.getId()));
        when(blocks.findBlockerIds(owner.getId())).thenReturn(List.of(blocker.getId()));
        when(profiles.findByIdIn(any())).thenReturn(List.of(blocked, blocker));

        List<String> hidden = service.hiddenAuthUserIds("author-123");

        assertTrue(hidden.containsAll(List.of("blocked-1", "blocker-2")), String.valueOf(hidden));
        assertEquals(2, hidden.size());
    }

    @Test
    @DisplayName("Sans blocage, aucune lecture de profil n'est faite")
    void noBlockMeansNoProfileRead() {
        when(blocks.findBlockedIds(owner.getId())).thenReturn(List.of());
        when(blocks.findBlockerIds(owner.getId())).thenReturn(List.of());

        assertEquals(List.of(), service.hiddenAuthUserIds("author-123"));
        verify(profiles, never()).findByIdIn(any());
    }

    @Test
    @DisplayName("Un même compte bloqué des deux côtés n'est rendu qu'une fois")
    void aMutualBlockIsReturnedOnce() {
        UserProfile mutual = UserProfile.create("mutual-9", "Mutuel");
        UUID id = mutual.getId();
        when(blocks.findBlockedIds(owner.getId())).thenReturn(List.of(id));
        when(blocks.findBlockerIds(owner.getId())).thenReturn(List.of(id));
        when(profiles.findByIdIn(List.of(id))).thenReturn(List.of(mutual));

        assertEquals(List.of("mutual-9"), service.hiddenAuthUserIds("author-123"));
    }
}
