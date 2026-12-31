package com.yeyamo_mobile.api.user_service.application;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateLanguageRequest;

/**
 * T1 -- une requete SANS le champ {@code language} se comporte comme avant.
 *
 * <p>C'est la garantie de non-regression de l'arbitrage : le champ est ajoute,
 * il n'est pas impose. Tout appelant deja en place -- et le mobile en a un, qui
 * ecrit les langues de CONTENU depuis `country.api.ts:30` -- continue
 * exactement comme avant ce lot.</p>
 */
class PatchLanguageWithoutFieldIsUnchangedTest {

    private static final String AUTH_USER = "4";

    @Test
    void anAbsentFieldLeavesTheInterfaceLanguageAlone() {
        UserProfileRepository repository = mock(UserProfileRepository.class);
        UserProfile profile = UserProfile.create(AUTH_USER, "Explorateur");
        profile.updateLanguagePreferences(null, null, Language.ENGLISH);
        when(repository.findByAuthUserId(AUTH_USER)).thenReturn(Optional.of(profile));
        when(repository.save(any(UserProfile.class))).thenAnswer(call -> call.getArgument(0));
        UserProfileService service = new UserProfileService(repository, mock(OutboxPort.class));

        UserProfile after = service.updateLanguagePreferences(AUTH_USER, "bas", Set.of("bas"), null, "corr-1");

        assertAll(
                () -> assertEquals(Language.ENGLISH, after.getLanguage(),
                        "la langue de l'interface ne bouge pas sans le champ"),
                () -> assertEquals("bas", after.getPreferredLanguageCode()),
                () -> assertEquals(Set.of("bas"), after.getContentLanguages()));
    }

    @Test
    void theRequestRecordAcceptsTheFieldAsOptional() {
        /*
         * Le contrat lui-meme : construit sans langue, le champ vaut nul, et la
         * couche application sait alors ne rien ecrire. C'est ce qui rend une
         * requete JSON sans `language` identique a celle d'avant.
         */
        UpdateLanguageRequest withoutLanguage = new UpdateLanguageRequest("fr", Set.of("fr"), null);
        UpdateLanguageRequest withLanguage = new UpdateLanguageRequest(null, null, Language.ENGLISH);

        assertAll(
                () -> assertNull(withoutLanguage.language()),
                () -> assertEquals(Language.ENGLISH, withLanguage.language()),
                () -> assertNull(withLanguage.preferredLanguageCode(),
                        "une requete de langue d'interface seule ne porte rien d'autre"),
                () -> assertNull(withLanguage.contentLanguages()));
    }

    @Test
    void onlyTheTwoDeclaredValuesExist() {
        // Toute autre valeur est refusee par la desserialisation de l'enumeration,
        // donc en 400, avant meme d'atteindre la couche application.
        assertEquals(2, Language.values().length);
        assertAll(
                () -> assertEquals(Language.FRENCH, Language.valueOf("FRENCH")),
                () -> assertEquals(Language.ENGLISH, Language.valueOf("ENGLISH")));
    }
}
