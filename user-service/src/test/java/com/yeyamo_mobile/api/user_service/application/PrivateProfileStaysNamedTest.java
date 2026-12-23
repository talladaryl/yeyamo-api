package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.exception.UserProfileException;
import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.AccountState;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.FeedAuthorIdentityResponse;

/**
 * T2-A 1.1 et 1.3. Un compte ACTIF n'est jamais « indisponible ».
 *
 * <p><strong>Le defaut mesure en production.</strong> Le profil
 * {@code 21e30b0e-…} du compte auth 4 est {@code ACTIVE} et
 * {@code FOLLOWERS_ONLY}. Les huit publications de ce compte resolvaient toutes
 * {@code resolvedAuthorId = null} et affichaient « Profil indisponible », sans
 * photo, pour tous les autres comptes -- alors qu'il fonctionnait parfaitement
 * pour son titulaire.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction.</strong>
 * {@code resolveContentAuthorIdentities} filtrait les auteurs avec
 * {@code isVisibleTo}, qui exige {@code visibility == PUBLIC} : un profil non
 * public sortait du lot et recevait l'identite de repli. Le premier test
 * ci-dessous attend l'inverse, et c'est la seule chose qui a change.</p>
 */
class PrivateProfileStaysNamedTest {
    private UserProfileRepository profiles;
    private SpringDataFollowRepository follows;
    private SpringDataBlockRepository blocks;
    private SpringDataMuteRepository mutes;
    private SocialGraphService service;

    @BeforeEach
    void setUp() {
        profiles = mock(UserProfileRepository.class);
        follows = mock(SpringDataFollowRepository.class);
        blocks = mock(SpringDataBlockRepository.class);
        mutes = mock(SpringDataMuteRepository.class);
        service = new SocialGraphService(profiles, follows, blocks, mutes, mock(OutboxPort.class),
                mock(com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService.class));
    }

    private UserProfile viewer() {
        UserProfile viewer = UserProfile.create("5", "Spectateur");
        when(profiles.findByAuthUserId("5")).thenReturn(Optional.of(viewer));
        return viewer;
    }

    private static UserProfile followersOnly(String authUserId, String displayName) {
        UserProfile profile = UserProfile.create(authUserId, displayName);
        profile.updateSocialSettings(ProfileVisibility.FOLLOWERS_ONLY,
                null, null, null, null, null, null, null, null, null);
        return profile;
    }

    @Test
    @DisplayName("un profil actif mais FOLLOWERS_ONLY garde son nom, son avatar et son identifiant de profil")
    void anActiveFollowersOnlyProfileKeepsItsName() {
        viewer();
        UserProfile author = followersOnly("4", "Ancien compte");
        author.setAvatarUrl("https://cdn.example/avatar.jpg");
        when(profiles.findByAuthUserIdIn(List.of("4"))).thenReturn(List.of(author));

        List<FeedAuthorIdentityResponse> identities =
                service.resolveContentAuthorIdentities("5", List.of("4"));

        assertEquals(1, identities.size());
        FeedAuthorIdentityResponse identity = identities.get(0);
        assertEquals(AccountState.ACTIVE, identity.accountState());
        assertEquals(author.getId(), identity.profileId(), "le profil doit etre ouvrable");
        assertEquals("Ancien compte", identity.displayName());
        assertEquals("https://cdn.example/avatar.jpg", identity.avatarUrl());
    }

    @Test
    @DisplayName("un profil efface reste « Compte supprimé », un profil masqué reste indisponible")
    void deletedAndMaskedProfilesKeepTheirExistingTreatment() {
        viewer();
        UserProfile deleted = UserProfile.create("54", "Parti");
        deleted.delete();
        UserProfile masked = UserProfile.create("56", "En attente");
        masked.maskForPendingDeletion(Instant.now());
        when(profiles.findByAuthUserIdIn(List.of("54", "56"))).thenReturn(List.of(deleted, masked));

        List<FeedAuthorIdentityResponse> identities =
                service.resolveContentAuthorIdentities("5", List.of("54", "56"));

        assertEquals(AccountState.DELETED, identities.get(0).accountState());
        assertEquals(UserProfile.DELETED_DISPLAY_NAME, identities.get(0).displayName());
        assertEquals(AccountState.UNAVAILABLE, identities.get(1).accountState());
        assertEquals("Profil indisponible", identities.get(1).displayName());
    }

    @Test
    @DisplayName("un compte sans profil social rend « Compte YeYamo », jamais null ni un identifiant")
    void anAccountWithoutAProfileGetsAReadableFallback() {
        viewer();
        when(profiles.findByAuthUserIdIn(List.of("1"))).thenReturn(List.of());

        FeedAuthorIdentityResponse identity =
                service.resolveContentAuthorIdentities("5", List.of("1")).get(0);

        assertEquals("Compte YeYamo", identity.displayName());
        assertNotNull(identity.displayName());
        assertFalse(identity.displayName().contains("1"), "aucun identifiant ne doit apparaitre");
        assertEquals(AccountState.UNAVAILABLE, identity.accountState());
    }

    @Test
    @DisplayName("un blocage, dans un sens comme dans l'autre, masque l'identité")
    void aRealBlockHidesTheIdentityInBothDirections() {
        UserProfile viewer = viewer();
        UserProfile other = UserProfile.create("55", "Bloqueur");
        when(profiles.findByAuthUserIdIn(List.of("55"))).thenReturn(List.of(other));
        // Le blocage de production : 55 a bloque 5. Le spectateur est 5.
        when(blocks.findBlockedIds(viewer.getId())).thenReturn(List.of());
        when(blocks.findBlockerIds(viewer.getId())).thenReturn(List.of(other.getId()));

        FeedAuthorIdentityResponse identity =
                service.resolveContentAuthorIdentities("5", List.of("55")).get(0);

        assertEquals(AccountState.UNAVAILABLE, identity.accountState());
        assertEquals("Profil indisponible", identity.displayName());
    }

    @Test
    @DisplayName("la mise en sourdine ne masque jamais une identité")
    void muteNeverHidesAnIdentity() {
        viewer();
        UserProfile muted = followersOnly("57", "Mis en sourdine");
        when(profiles.findByAuthUserIdIn(List.of("57"))).thenReturn(List.of(muted));

        FeedAuthorIdentityResponse identity =
                service.resolveContentAuthorIdentities("5", List.of("57")).get(0);

        assertEquals(AccountState.ACTIVE, identity.accountState());
        // La regle de blocage ne lit JAMAIS la table des sourdines.
        verifyNoInteractions(mutes);
    }

    @Test
    @DisplayName("l'en-tête d'un profil privé répond 200, nommé, avec le contenu fermé")
    void aPrivateProfileHeaderIsServedWithItsContentClosed() {
        viewer();
        UserProfile author = followersOnly("4", "Ancien compte");
        when(profiles.findById(author.getId())).thenReturn(Optional.of(author));

        UserProfile served = service.publicSocialProfile("5", author.getId());

        assertEquals("Ancien compte", served.getDisplayName());
        assertFalse(service.isContentVisible("5", served), "le contenu reste ferme");
        assertTrue(service.isContentVisible("4", served), "son titulaire voit son propre contenu");
    }

    @Test
    @DisplayName("l'en-tête d'un profil est refusé quand un blocage réel s'applique")
    void aBlockedProfileHeaderIsStillRefused() {
        UserProfile viewer = viewer();
        UserProfile blocker = UserProfile.create("55", "Bloqueur");
        when(profiles.findById(blocker.getId())).thenReturn(Optional.of(blocker));
        when(blocks.existsByIdBlockerIdAndIdBlockedId(viewer.getId(), blocker.getId())).thenReturn(false);
        when(blocks.existsBlockInEitherDirection(viewer.getId(), blocker.getId())).thenReturn(true);

        UserProfileException refused = assertThrows(UserProfileException.class,
                () -> service.publicSocialProfile("5", blocker.getId()));

        assertEquals("PROFILE_NOT_ACCESSIBLE", refused.getCode());
    }

    @Test
    @DisplayName("celui qui a posé le blocage reçoit un code distinct, pour pouvoir le retirer")
    void theViewerWhoBlockedGetsADistinctCode() {
        UserProfile viewer = viewer();
        UserProfile blocked = UserProfile.create("55", "Bloqué");
        when(profiles.findById(blocked.getId())).thenReturn(Optional.of(blocked));
        when(blocks.existsByIdBlockerIdAndIdBlockedId(viewer.getId(), blocked.getId())).thenReturn(true);

        UserProfileException refused = assertThrows(UserProfileException.class,
                () -> service.publicSocialProfile("5", blocked.getId()));

        assertEquals("PROFILE_BLOCKED_BY_VIEWER", refused.getCode());
    }
}
