package com.yeyamo_mobile.api.user_service.domain.model;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserProfileTests {

    @Test
    void createsSecureDefaults() {
        UserProfile profile = UserProfile.create("42", " Alice ");

        assertThat(profile.getId()).isNotNull();
        assertThat(profile.getDisplayName()).isEqualTo("Alice");
        assertThat(profile.getLanguage()).isEqualTo(Language.FRENCH);
        assertThat(profile.getVisibility()).isEqualTo(ProfileVisibility.PUBLIC);
        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
        assertThat(profile.isNotificationsEnabled()).isTrue();
        assertThat(profile.isLocationSharingEnabled()).isFalse();
    }

    @Test
    void privateProfileIsOnlyVisibleToItsOwner() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.update("Alice", null, null, Language.FRENCH, ProfileVisibility.PRIVATE);

        assertThat(profile.isVisibleTo("42")).isTrue();
        assertThat(profile.isVisibleTo("99")).isFalse();
        assertThat(profile.isVisibleTo(null)).isFalse();
    }

    @Test
    void deleteAnonymizesPublicDataAndDisablesPreferences() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.update("Alice", "https://img.test/alice.jpg", "Bio", Language.ENGLISH, ProfileVisibility.PUBLIC);
        profile.updatePreferences(true, true, 5L);
        profile.updateLocation("CM", null, null, null, null, "Africa/Douala");
        profile.updateInterests(java.util.Set.of("culture", "voyage"), true);

        profile.delete();

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.DELETED);
        // « Compte supprimé » et non plus « Utilisateur supprimé » : c'est ce
        // libellé que le mobile affiche sous un commentaire, un avis ou un
        // message dont l'auteur a supprimé son compte (X5).
        assertThat(profile.getDisplayName()).isEqualTo(UserProfile.DELETED_DISPLAY_NAME);
        assertThat(profile.getDisplayName()).isEqualTo("Compte supprimé");
        assertThat(profile.getAvatarUrl()).isNull();
        assertThat(profile.getBio()).isNull();
        assertThat(profile.isNotificationsEnabled()).isFalse();
        assertThat(profile.isLocationSharingEnabled()).isFalse();
        assertThat(profile.getDeletedAt()).isNotNull();
        // La localisation et les centres d'intérêt partent aussi : ce sont des
        // données personnelles, et plus rien ne les exploite.
        assertThat(profile.getCountryCode()).isNull();
        assertThat(profile.getTimezone()).isNull();
        assertThat(profile.getInterestCodes()).isEmpty();
        assertThat(profile.isInterestsOnboardingCompleted()).isFalse();
    }

    @Test
    void maskingHidesTheProfileWithoutDestroyingAnything() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.update("Alice", "https://img.test/alice.jpg", "Bio", Language.ENGLISH, ProfileVisibility.PUBLIC);

        profile.maskForPendingDeletion(Instant.now());

        // INACTIVE suffit : isVisibleTo refuse tout statut autre qu'ACTIVE, donc
        // le profil quitte d'un coup recherches, suggestions et listes.
        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.INACTIVE);
        assertThat(profile.isVisibleTo("99")).isFalse();
        // Rien n'a été détruit : une réactivation rend l'état précédent.
        assertThat(profile.getDisplayName()).isEqualTo("Alice");
        assertThat(profile.getAvatarUrl()).isEqualTo("https://img.test/alice.jpg");
        assertThat(profile.getBio()).isEqualTo("Bio");
        assertThat(profile.getDeletedAt()).isNull();
    }

    @Test
    void cancellingRestoresVisibilityExactly() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.update("Alice", "https://img.test/alice.jpg", "Bio", Language.ENGLISH, ProfileVisibility.PUBLIC);
        profile.maskForPendingDeletion(Instant.now());

        profile.cancelPendingDeletion(Instant.now());

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
        assertThat(profile.isVisibleTo("99")).isTrue();
        assertThat(profile.getDisplayName()).isEqualTo("Alice");
    }

    @Test
    void anEventOlderThanTheLastAppliedOneIsIgnored() {
        UserProfile profile = UserProfile.create("42", "Alice");
        Instant requested = Instant.parse("2026-11-17T10:00:00Z");
        Instant cancelled = Instant.parse("2026-11-17T10:05:00Z");

        profile.maskForPendingDeletion(requested);
        profile.cancelPendingDeletion(cancelled);

        // Le user.deletion_requested revient, en retard. Il est antérieur au
        // user.deletion_cancelled déjà appliqué : il ne doit plus rien masquer,
        // sinon le compte resterait invisible alors qu'il a été réactivé.
        profile.maskForPendingDeletion(requested);

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
        assertThat(profile.isVisibleTo("99")).isTrue();
        assertThat(profile.getLifecycleEventAt()).isEqualTo(cancelled);
    }

    @Test
    void aNewerEventIsStillApplied() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.maskForPendingDeletion(Instant.parse("2026-11-17T10:00:00Z"));
        profile.cancelPendingDeletion(Instant.parse("2026-11-17T10:05:00Z"));

        // Une seconde demande, postérieure : elle doit bien masquer.
        profile.maskForPendingDeletion(Instant.parse("2026-11-17T11:00:00Z"));

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.INACTIVE);
    }

    @Test
    void erasureIsAbsorbingEvenAgainstALaterEvent() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.delete(Instant.parse("2026-11-17T10:00:00Z"));

        // Même postérieur, aucun événement ne rouvre un profil effacé.
        profile.cancelPendingDeletion(Instant.parse("2026-11-17T12:00:00Z"));
        profile.maskForPendingDeletion(Instant.parse("2026-11-17T13:00:00Z"));

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.DELETED);
        assertThat(profile.getDisplayName()).isEqualTo(UserProfile.DELETED_DISPLAY_NAME);
    }

    @Test
    void anEventWithoutADateKeepsTheOldBehaviour() {
        UserProfile profile = UserProfile.create("42", "Alice");

        // Un producteur qui n'envoie pas occurredAt : le plus récent gagne,
        // comme avant la garde.
        profile.maskForPendingDeletion(null);
        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.INACTIVE);
        profile.cancelPendingDeletion(null);
        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
        assertThat(profile.getLifecycleEventAt()).isNull();
    }

    @Test
    void anErasedProfileIsNeverBroughtBack() {
        UserProfile profile = UserProfile.create("42", "Alice");
        profile.delete();

        // Rejouer l'un ou l'autre événement sur un profil effacé ne doit rien
        // changer : c'est la garde d'idempotence du domaine.
        profile.maskForPendingDeletion(Instant.now());
        profile.cancelPendingDeletion(Instant.now());

        assertThat(profile.getStatus()).isEqualTo(ProfileStatus.DELETED);
        assertThat(profile.getDisplayName()).isEqualTo(UserProfile.DELETED_DISPLAY_NAME);
    }
}
