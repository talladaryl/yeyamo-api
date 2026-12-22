package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

import tools.jackson.databind.json.JsonMapper;

/**
 * CP 3.1 — le badge sur SON PROPRE profil.
 *
 * <p>Constat de Daryl : avec un compte partenaire approuve, le badge certifie ne
 * s'affichait pas. La chaine se rompait ici : les identites des TIERS portaient
 * {@code certified} depuis C5 K2 ({@link PublicProfileResponse},
 * {@link FeedAuthorIdentityResponse}), mais {@code GET /users/me} ne le portait
 * pas -- alors meme que son controleur injectait deja le service de
 * certification pour ses autres routes. La personne ne pouvait donc jamais voir
 * son propre badge.</p>
 *
 * <p>Le champ est AJOUTE, jamais renomme ni retire : un client plus ancien
 * continue de lire la reponse sans rien changer.</p>
 */
class MyProfileCertificationTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    private static UserProfile profile() {
        return UserProfile.create("42", "La Falaise Resort");
    }

    @Test
    @DisplayName("Un partenaire approuve voit certified a true dans son propre profil")
    void anApprovedPartnerIsCertifiedInItsOwnProfile() {
        String json = mapper.writeValueAsString(MyProfileResponse.from(profile(), true));

        assertTrue(json.contains("\"certified\":true"), json);
    }

    @Test
    @DisplayName("Un explorateur voit certified a false, jamais un champ absent")
    void anExplorerIsNotCertified() {
        String json = mapper.writeValueAsString(MyProfileResponse.from(profile(), false));

        // Present et faux, et non absent : l'application distingue « pas de badge »
        // d'« un serveur qui ne sait pas encore repondre ».
        assertTrue(json.contains("\"certified\":false"), json);
    }

    @Test
    @DisplayName("La forme d'avant CP 3.1 compile encore, et ne certifie personne")
    void theOlderShapeStillWorks() {
        String json = mapper.writeValueAsString(MyProfileResponse.from(profile()));

        assertTrue(json.contains("\"certified\":false"), json);
        assertFalse(MyProfileResponse.from(profile()).certified());
    }

    @Test
    @DisplayName("Aucun champ existant n'a disparu de la reponse")
    void noExistingFieldWasRemoved() {
        String json = mapper.writeValueAsString(MyProfileResponse.from(profile(), true));

        for (String field : new String[] { "id", "displayName", "avatarUrl", "bio", "language",
                "visibility", "status", "notificationsEnabled", "locationSharingEnabled",
                "countryCode", "cityId", "timezone", "interestCodes", "createdAt" }) {
            assertTrue(json.contains("\"" + field + "\""), "champ disparu : " + field);
        }
    }
}
