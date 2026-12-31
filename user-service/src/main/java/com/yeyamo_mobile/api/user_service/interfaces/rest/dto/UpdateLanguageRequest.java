package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import java.util.Set;

import com.yeyamo_mobile.api.user_service.domain.model.Language;

import jakarta.validation.constraints.Size;

/**
 * Request to update user language preferences.
 *
 * <p><strong>T1.</strong> {@code language} est la langue de l'INTERFACE, celle
 * que le mobile affiche. Elle est OPTIONNELLE : une requete qui ne la porte pas
 * se comporte exactement comme avant ce lot.</p>
 *
 * <p>Ne pas confondre avec {@code preferredLanguageCode} et
 * {@code contentLanguages}, qui sont les langues du CONTENU culturel. Les trois
 * champs vivent dans la meme requete mais ne decrivent pas la meme chose, et
 * aucun des deux anciens ne change de comportement.</p>
 *
 * <p>Cette route a ete choisie plutot que {@code PUT /me}, qui exige
 * {@code displayName} et remplace le profil entier : une ecriture de langue y
 * aurait risque d'effacer la biographie, l'avatar ou une modification faite au
 * meme moment ailleurs.</p>
 */
public record UpdateLanguageRequest(
        @Size(max = 10) String preferredLanguageCode,
        Set<String> contentLanguages,
        Language language
) {
}
