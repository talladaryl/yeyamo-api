package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UserProfileSummaryResponse;

/**
 * Contrôle de sécurité de la phase 1 : c'est le SERVEUR qui ferme le contenu.
 *
 * <p>L'en-tete d'un profil prive repond desormais 200 avec
 * {@code contentVisible = false}. Si la confidentialite ne tenait qu'a ce
 * drapeau, un appel direct a l'API -- curl, un autre client, un navigateur sur
 * les routes publiques -- rendrait le contenu malgre tout. Ces tests fixent la
 * regle cote serveur, et ce que la reponse « nommee » a le droit de
 * contenir.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction :</strong>
 * {@code canSeeContentOf} n'existait pas, et
 * {@code UserProfileSummaryResponse.from} rendait la biographie et les deux
 * compteurs quel que soit l'etat du profil.</p>
 */
class PrivateProfileContentIsRefusedByServerTest {
    private UserProfileRepository profiles;
    private SpringDataFollowRepository follows;
    private SpringDataBlockRepository blocks;
    private SocialGraphService service;

    private UserProfile viewer;
    private UserProfile owner;

    @BeforeEach
    void setUp() {
        profiles = mock(UserProfileRepository.class);
        follows = mock(SpringDataFollowRepository.class);
        blocks = mock(SpringDataBlockRepository.class);
        service = new SocialGraphService(profiles, follows, blocks, mock(SpringDataMuteRepository.class),
                mock(OutboxPort.class),
                mock(com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService.class));
        viewer = UserProfile.create("5", "Spectateur");
        owner = UserProfile.create("4", "Ancien compte");
        when(profiles.findByAuthUserId("5")).thenReturn(Optional.of(viewer));
        when(profiles.findByAuthUserId("4")).thenReturn(Optional.of(owner));
    }

    private void visibility(ProfileVisibility value) {
        owner.updateSocialSettings(value, null, null, null, null, null, null, null, null, null);
    }

    private void viewerFollowsOwner(boolean follows2) {
        when(follows.existsByIdFollowerIdAndIdFolloweeId(viewer.getId(), owner.getId())).thenReturn(follows2);
    }

    // ─── FOLLOWERS_ONLY ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("FOLLOWERS_ONLY : le non-abonné est refusé, l'abonné est servi, le propriétaire aussi")
    void followersOnlyOpensOnlyToFollowersAndTheOwner() {
        visibility(ProfileVisibility.FOLLOWERS_ONLY);

        viewerFollowsOwner(false);
        assertFalse(service.canSeeContentOf("5", "4"), "un non-abonné ne voit pas le contenu");

        viewerFollowsOwner(true);
        assertTrue(service.canSeeContentOf("5", "4"), "un abonné voit le contenu");

        assertTrue(service.canSeeContentOf("4", "4"), "le propriétaire voit toujours le sien");
    }

    @Test
    @DisplayName("PRIVATE : son titulaire seul, même un abonné est refusé")
    void privateOpensOnlyToItsOwner() {
        visibility(ProfileVisibility.PRIVATE);
        viewerFollowsOwner(true);

        assertFalse(service.canSeeContentOf("5", "4"));
        assertTrue(service.canSeeContentOf("4", "4"));
    }

    @Test
    @DisplayName("PUBLIC : ouvert, y compris à un visiteur anonyme")
    void publicStaysOpen() {
        assertTrue(service.canSeeContentOf("5", "4"));
        assertTrue(service.canSeeContentOf(null, "4"));
    }

    @Test
    @DisplayName("Une lecture anonyme n'ouvre jamais un profil non public")
    void anAnonymousReadNeverOpensANonPublicProfile() {
        visibility(ProfileVisibility.FOLLOWERS_ONLY);
        assertFalse(service.canSeeContentOf(null, "4"));
        visibility(ProfileVisibility.PRIVATE);
        assertFalse(service.canSeeContentOf(null, "4"));
    }

    @Test
    @DisplayName("Un blocage réel ferme le contenu, même d'un profil public")
    void aRealBlockClosesEvenAPublicProfile() {
        when(blocks.existsBlockInEitherDirection(viewer.getId(), owner.getId())).thenReturn(true);
        assertFalse(service.canSeeContentOf("5", "4"));
    }

    @Test
    @DisplayName("Un compte masqué ou effacé ne montre rien, mais son titulaire garde l'accès")
    void aMaskedOrDeletedAccountShowsNothing() {
        owner.maskForPendingDeletion(Instant.now());
        assertFalse(service.canSeeContentOf("5", "4"));
        assertTrue(service.canSeeContentOf("4", "4"), "son titulaire doit pouvoir se relire");
    }

    @Test
    @DisplayName("Un compte sans profil social n'a aucun réglage : son contenu reste public")
    void anAccountWithoutAProfileKeepsItsContentPublic() {
        when(profiles.findByAuthUserId("1")).thenReturn(Optional.empty());
        assertTrue(service.canSeeContentOf("5", "1"));
    }

    // ─── Le lot anonyme ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("Le fil public ne retient que les auteurs publics")
    void thePublicFeedKeepsOnlyPublicAuthors() {
        UserProfile publicAuthor = UserProfile.create("55", "Public");
        UserProfile followersOnly = UserProfile.create("57", "Abonnés seulement");
        followersOnly.updateSocialSettings(ProfileVisibility.FOLLOWERS_ONLY,
                null, null, null, null, null, null, null, null, null);
        UserProfile privateAuthor = UserProfile.create("58", "Privé");
        privateAuthor.updateSocialSettings(ProfileVisibility.PRIVATE,
                null, null, null, null, null, null, null, null, null);
        UserProfile masked = UserProfile.create("56", "Masqué");
        masked.maskForPendingDeletion(Instant.now());
        when(profiles.findByAuthUserIdIn(List.of("55", "57", "58", "56", "1")))
                .thenReturn(List.of(publicAuthor, followersOnly, privateAuthor, masked));

        List<String> allowed = service.publicContentAuthors(List.of("55", "57", "58", "56", "1"));

        assertEquals(List.of("55", "1"), allowed,
                "seuls un auteur public et un compte sans profil restent");
    }

    // ─── Ce que la réponse « nommée » a le droit de contenir ────────────────────

    @Test
    @DisplayName("Contenu fermé : ni biographie, ni compteurs, ni identifiant de compte")
    void aNamedResponseCarriesNothingBeyondWhatIsAllowed() {
        visibility(ProfileVisibility.FOLLOWERS_ONLY);
        owner.setAvatarUrl("https://cdn.example/a.jpg");
        owner.update("Ancien compte", "https://cdn.example/a.jpg", "Ma biographie privée", null,
                ProfileVisibility.FOLLOWERS_ONLY);

        UserProfileSummaryResponse closed =
                UserProfileSummaryResponse.from(owner, false, 42, 13, true, false);

        assertEquals(owner.getId(), closed.id(), "l'identifiant de profil reste");
        assertEquals("Ancien compte", closed.displayName(), "le nom reste");
        assertEquals("https://cdn.example/a.jpg", closed.avatarUrl(), "l'avatar reste");
        assertTrue(closed.certified(), "le badge reste");
        assertFalse(closed.contentVisible(), "et le drapeau dit que le contenu est fermé");
        assertNull(closed.bio(), "la biographie ne sort pas");
        assertNull(closed.authUserId(), "la clé de contenu ne sort pas");
        assertEquals(0, closed.followersCount(), "les abonnés ne sortent pas");
        assertEquals(0, closed.followingCount(), "les abonnements ne sortent pas");
    }

    @Test
    @DisplayName("Contenu ouvert : la réponse est inchangée")
    void anOpenProfileIsServedExactlyAsBefore() {
        owner.update("Ancien compte", "https://cdn.example/a.jpg", "Ma biographie", null, ProfileVisibility.PUBLIC);

        UserProfileSummaryResponse open =
                UserProfileSummaryResponse.from(owner, true, 42, 13, true, true);

        assertEquals("4", open.authUserId());
        assertEquals("Ma biographie", open.bio());
        assertEquals(42, open.followersCount());
        assertEquals(13, open.followingCount());
        assertTrue(open.contentVisible());
    }
}
