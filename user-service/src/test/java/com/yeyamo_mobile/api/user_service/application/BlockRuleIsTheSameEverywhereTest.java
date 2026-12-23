package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.exception.UserProfileException;
import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.FollowEntity;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;

/**
 * T2-A 2.1 et 2.2. UNE regle de blocage, la meme partout.
 *
 * <p>Le blocage de production -- auth 55 bloque auth 5 depuis le 8 decembre --
 * refusait bien l'abonnement, et c'etait juste. Ce qui ne l'etait pas, c'est que
 * chaque surface posait sa propre question a la table : la recherche et les
 * suggestions filtraient a la main, le resolveur d'identites ne regardait pas la
 * table du tout, et l'en-tete d'un profil non plus. La regle vit desormais dans
 * {@link BlockPolicy}, et nulle part ailleurs.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> pour le profil,
 * pour le lot d'identites et pour le code distinct rendu a l'auteur du
 * blocage.</p>
 */
class BlockRuleIsTheSameEverywhereTest {
    private UserProfileRepository profiles;
    private SpringDataFollowRepository follows;
    private SpringDataBlockRepository blocks;
    private SpringDataMuteRepository mutes;
    private SocialGraphService service;

    private UserProfile five;
    private UserProfile fiftyFive;

    @BeforeEach
    void setUp() {
        profiles = mock(UserProfileRepository.class);
        follows = mock(SpringDataFollowRepository.class);
        blocks = mock(SpringDataBlockRepository.class);
        mutes = mock(SpringDataMuteRepository.class);
        service = new SocialGraphService(profiles, follows, blocks, mutes, mock(OutboxPort.class),
                mock(com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService.class));
        five = UserProfile.create("5", "Partenaire");
        fiftyFive = UserProfile.create("55", "Explorateur");
        when(profiles.findByAuthUserId("5")).thenReturn(Optional.of(five));
        when(profiles.findByAuthUserId("55")).thenReturn(Optional.of(fiftyFive));
        when(profiles.findById(five.getId())).thenReturn(Optional.of(five));
        when(profiles.findById(fiftyFive.getId())).thenReturn(Optional.of(fiftyFive));
    }

    /** Le blocage reel de production : 55 bloque 5. */
    private void fiftyFiveBlocksFive() {
        when(blocks.existsBlockInEitherDirection(five.getId(), fiftyFive.getId())).thenReturn(true);
        when(blocks.existsBlockInEitherDirection(fiftyFive.getId(), five.getId())).thenReturn(true);
        when(blocks.existsByIdBlockerIdAndIdBlockedId(fiftyFive.getId(), five.getId())).thenReturn(true);
        when(blocks.existsByIdBlockerIdAndIdBlockedId(five.getId(), fiftyFive.getId())).thenReturn(false);
        when(blocks.findBlockerIds(five.getId())).thenReturn(List.of(fiftyFive.getId()));
        when(blocks.findBlockedIds(five.getId())).thenReturn(List.of());
        when(blocks.findBlockedIds(fiftyFive.getId())).thenReturn(List.of(five.getId()));
        when(blocks.findBlockerIds(fiftyFive.getId())).thenReturn(List.of());
    }

    @Test
    @DisplayName("celui qui SUBIT le blocage : abonnement refusé, message neutre, profil indisponible")
    void theBlockedSideIsRefusedWithoutLearningAnything() {
        fiftyFiveBlocksFive();

        UserProfileException follow = assertThrows(UserProfileException.class,
                () -> service.follow("5", fiftyFive.getId(), "c"));
        assertEquals("CANNOT_FOLLOW_BLOCKED_USER", follow.getCode(), "le code existant, inchangé");
        verify(follows, never()).save(any(FollowEntity.class));

        UserProfileException profile = assertThrows(UserProfileException.class,
                () -> service.publicSocialProfile("5", fiftyFive.getId()));
        assertEquals("PROFILE_NOT_ACCESSIBLE", profile.getCode(),
                "rien ne révèle que c'est l'autre qui a bloqué");
    }

    @Test
    @DisplayName("celui qui A POSÉ le blocage reçoit un code distinct, sur l'abonnement et sur le profil")
    void theBlockingSideCanLearnItAndUndoIt() {
        fiftyFiveBlocksFive();

        UserProfileException follow = assertThrows(UserProfileException.class,
                () -> service.follow("55", five.getId(), "c"));
        assertEquals("FOLLOW_BLOCKED_BY_VIEWER", follow.getCode());

        UserProfileException profile = assertThrows(UserProfileException.class,
                () -> service.publicSocialProfile("55", five.getId()));
        assertEquals("PROFILE_BLOCKED_BY_VIEWER", profile.getCode());
    }

    @Test
    @DisplayName("le blocage masque l'identité dans le fil, les commentaires et la messagerie")
    void theBlockHidesTheIdentityOnEverySurface() {
        fiftyFiveBlocksFive();
        when(profiles.findByAuthUserIdIn(List.of("55"))).thenReturn(List.of(fiftyFive));

        var fromFeed = service.resolveContentAuthorIdentities("5", List.of("55")).get(0);
        assertEquals("Profil indisponible", fromFeed.displayName());

        var fromMessaging = service.resolveMessagingIdentities("5", List.of("55")).get(0);
        assertEquals("Profil indisponible", fromMessaging.displayName(),
                "la messagerie rendait encore le nom réel d'un compte bloqué");
    }

    @Test
    @DisplayName("le blocage retire le compte de la recherche et des suggestions")
    void theBlockRemovesTheAccountFromSearchAndSuggestions() {
        fiftyFiveBlocksFive();
        when(profiles.searchPublic(any(), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(fiftyFive)));
        when(follows.findSecondDegreeSuggestions(any(), any())).thenReturn(List.of(fiftyFive.getId()));
        when(profiles.findByIdIn(List.of(fiftyFive.getId()))).thenReturn(List.of(fiftyFive));
        when(follows.findFollowingIds(five.getId())).thenReturn(List.of());

        var found = service.searchUsers("Explorateur",
                org.springframework.data.domain.PageRequest.of(0, 10), "5").getContent();
        assertTrue(found.stream().allMatch(java.util.Objects::isNull), "aucun résultat visible");

        assertFalse(service.getSuggestions("5", 5).contains(fiftyFive), "aucune suggestion");
    }

    @Test
    @DisplayName("sans aucune relation, l'abonnement passe")
    void withoutAnyRelationFollowSucceeds() {
        when(blocks.existsBlockInEitherDirection(five.getId(), fiftyFive.getId())).thenReturn(false);
        when(blocks.existsByIdBlockerIdAndIdBlockedId(five.getId(), fiftyFive.getId())).thenReturn(false);
        when(follows.existsByIdFollowerIdAndIdFolloweeId(five.getId(), fiftyFive.getId())).thenReturn(false);

        service.follow("5", fiftyFive.getId(), "c");

        verify(follows).save(any(FollowEntity.class));
    }

    @Test
    @DisplayName("une sourdine n'empêche jamais un abonnement, et n'est jamais lue par la règle")
    void aMuteNeverBlocksAFollow() {
        when(blocks.existsBlockInEitherDirection(five.getId(), fiftyFive.getId())).thenReturn(false);
        when(blocks.existsByIdBlockerIdAndIdBlockedId(five.getId(), fiftyFive.getId())).thenReturn(false);
        when(follows.existsByIdFollowerIdAndIdFolloweeId(five.getId(), fiftyFive.getId())).thenReturn(false);

        service.follow("5", fiftyFive.getId(), "c");

        verify(follows).save(any(FollowEntity.class));
        verifyNoInteractions(mutes);
    }

    @Test
    @DisplayName("les comptes masqués rendus aux autres services sont les deux sens du blocage")
    void hiddenAccountsCoverBothDirections() {
        fiftyFiveBlocksFive();
        when(profiles.findByIdIn(List.of(fiftyFive.getId()))).thenReturn(List.of(fiftyFive));

        assertEquals(List.of("55"), service.hiddenAuthUserIds("5"),
                "c'est cette liste que la messagerie interroge");
    }
}
