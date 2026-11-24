package com.yeyamo_mobile.api.auth_service.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Résout une adresse e-mail en identifiant de compte, pour qu'un partenaire puisse
 * ajouter un membre d'équipe sans que son application manipule des identifiants.
 *
 * <p>Quatre précautions, et chacune a une raison :</p>
 * <ul>
 *   <li>l'adresse arrive dans le <strong>corps</strong>, jamais dans l'URL : une URL
 *       finit dans les journaux d'accès du serveur et de la Gateway ;</li>
 *   <li><strong>rien n'est journalisé</strong> de l'adresse, pas même tronquée — la
 *       trace ne dit que si la recherche a abouti ;</li>
 *   <li>la réponse ne porte que {@code authUserId} : ni nom, ni téléphone, ni rôle ;</li>
 *   <li>un compte inexistant et un compte inactif rendent le <strong>même</strong> 404,
 *       pour que la réponse ne révèle pas lequel des deux.</li>
 * </ul>
 *
 * <p>Protégée par le filtre partagé
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tête {@code X-Internal-Token} devant tout chemin {@code /internal/**} et
 * refuse tout quand aucun jeton n'est configuré.</p>
 */
@RestController
@RequestMapping("/internal/users")
public class InternalUserLookupController {
    private static final Logger log = LoggerFactory.getLogger(InternalUserLookupController.class);

    private final UserRepository users;

    public InternalUserLookupController(UserRepository users) {
        this.users = users;
    }

    @PostMapping("/lookup-by-email")
    public LookupResponse lookupByEmail(@Valid @RequestBody LookupRequest request) {
        User user = users.findByEmail(request.email().trim().toLowerCase(java.util.Locale.ROOT)).orElse(null);
        boolean usable = user != null && user.getStatus() == UserStatus.ACTIVE;
        log.info("event=INTERNAL_USER_LOOKUP found={}", usable);
        if (!usable) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "STAFF_ACCOUNT_NOT_FOUND");
        }
        return new LookupResponse(String.valueOf(user.getId()));
    }

    public record LookupRequest(@NotBlank @Email String email) {}

    /** Seul l'identifiant sort : aucune autre donnée du compte. */
    public record LookupResponse(String authUserId) {}
}
