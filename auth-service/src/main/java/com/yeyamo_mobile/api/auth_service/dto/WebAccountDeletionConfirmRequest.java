package com.yeyamo_mobile.api.auth_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corps de la confirmation depuis la page web publique (AP 4.2).
 *
 * <p>L'adresse est ici parce qu'il n'y a pas de session : c'est elle qui
 * identifie le compte, et le code qui prouve qu'on en dispose. Aucune raison de
 * depart n'est demandee -- la page web n'est pas l'endroit pour un formulaire de
 * satisfaction, et un champ libre y serait une surface de plus.</p>
 */
public record WebAccountDeletionConfirmRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "\\d{6}", message = "Le code comporte six chiffres") String code) {
}
