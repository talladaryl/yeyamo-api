package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;

/**
 * T1 -- {@code PATCH /users/me/language} n'ecrit QUE la langue de l'interface.
 *
 * <p><strong>Pourquoi cette route plutot qu'une autre.</strong> La seule qui
 * ecrivait la colonne {@code language} etait {@code PUT /users/me}, dont le DTO
 * exige {@code displayName} et REMPLACE le profil entier : une ecriture de
 * langue y aurait demande de relire le profil puis de le reecrire, au risque
 * d'effacer la biographie, l'avatar, ou une modification faite au meme moment
 * depuis un autre appareil. Le champ a donc ete ajoute, OPTIONNEL, a la route
 * de preferences de langue.</p>
 *
 * <p>Ce que ce test verrouille : la biographie, l'avatar et les langues de
 * CONTENU ne bougent pas. C'est exactement le risque que l'arbitrage voulait
 * ecarter.</p>
 */
class PatchLanguageUpdatesOnlyInterfaceLanguageTest {

    private static final String AUTH_USER = "5";

    private UserProfileService service;
    private UserProfileRepository repository;

    @BeforeEach
    void setup() {
        repository = mock(UserProfileRepository.class);
        service = new UserProfileService(repository, mock(OutboxPort.class));
    }

    /** Un profil deja garni : c'est ce qui doit survivre intact. */
    private UserProfile garnishedProfile() {
        UserProfile profile = UserProfile.create(AUTH_USER, "Daryl");
        profile.setBio("Guide a Douala depuis 2019");
        profile.setAvatarUrl("https://example.invalid/avatar.png");
        profile.updateLanguagePreferences("fr", Set.of("fr", "bas"), Language.FRENCH);
        when(repository.findByAuthUserId(AUTH_USER)).thenReturn(Optional.of(profile));
        when(repository.save(any(UserProfile.class))).thenAnswer(call -> call.getArgument(0));
        return profile;
    }

    @Test
    void theInterfaceLanguageChangesAndNothingElseDoes() {
        UserProfile before = garnishedProfile();

        UserProfile after = service.updateLanguagePreferences(AUTH_USER, null, null, Language.ENGLISH, "corr-1");

        assertAll(
                () -> assertEquals(Language.ENGLISH, after.getLanguage(), "la langue de l'interface"),
                () -> assertEquals("Guide a Douala depuis 2019", after.getBio(), "la biographie"),
                () -> assertEquals("https://example.invalid/avatar.png", after.getAvatarUrl(), "l'avatar"),
                () -> assertEquals("Daryl", after.getDisplayName(), "le nom affiche"),
                () -> assertEquals("fr", after.getPreferredLanguageCode(), "la langue de CONTENU"),
                () -> assertEquals(Set.of("fr", "bas"), after.getContentLanguages(), "les langues de contenu"),
                () -> assertEquals(before.getId(), after.getId(), "le meme profil"));
    }

    @Test
    void theContentLanguagesCanStillBeUpdatedAloneAsBefore() {
        garnishedProfile();

        UserProfile after = service.updateLanguagePreferences(AUTH_USER, "en", Set.of("en"), null, "corr-2");

        assertAll(
                // Le comportement d'avant T1, mot pour mot.
                () -> assertEquals("en", after.getPreferredLanguageCode()),
                () -> assertEquals(Set.of("en"), after.getContentLanguages()),
                // Et la langue d'INTERFACE n'a pas bouge : le champ etait absent.
                () -> assertEquals(Language.FRENCH, after.getLanguage()));
    }

    @Test
    void bothCanBeUpdatedInTheSameRequest() {
        garnishedProfile();

        UserProfile after = service.updateLanguagePreferences(AUTH_USER, "en", Set.of("en"), Language.ENGLISH, "corr-3");

        assertAll(
                () -> assertEquals(Language.ENGLISH, after.getLanguage()),
                () -> assertEquals("en", after.getPreferredLanguageCode()));
    }

    @Test
    void theEventCarriesTheInterfaceLanguageForNotificationService() {
        garnishedProfile();
        OutboxPort outbox = mock(OutboxPort.class);
        UserProfileService withOutbox = new UserProfileService(repository, outbox);

        withOutbox.updateLanguagePreferences(AUTH_USER, null, null, Language.ENGLISH, "corr-4");

        /*
         * notification-service devra recopier cette valeur dans
         * `notification_preferences.locale` en T4 : aujourd'hui cette colonne
         * reste a 'fr' pour tout le monde, et le modele anglais de V19 n'est
         * donc jamais choisi.
         */
        org.mockito.ArgumentCaptor<java.util.Map<String, Object>> payload =
                org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
        org.mockito.Mockito.verify(outbox, org.mockito.Mockito.atLeastOnce())
                .append(org.mockito.ArgumentMatchers.eq("profile.language_updated"),
                        any(), any(), any(), payload.capture());
        assertEquals("ENGLISH", payload.getValue().get("interfaceLanguage"));
    }
}
