package com.yeyamo_mobile.api.user_service.interfaces.rest;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.user_service.application.SocialGraphService;

/**
 * Ce que les autres services doivent savoir du graphe social pour ne pas afficher
 * un compte bloque dans une liste qu'ils composent eux-memes (C5 K4 : les vues
 * d'une story).
 *
 * <p>Protege par le filtre partage
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tete {@code X-Internal-Token} devant tout chemin {@code /internal/**}, et
 * absent des routes de la passerelle : cette route ne sort pas du reseau interne.</p>
 */
@RestController
@RequestMapping("/internal/users/social")
public class InternalSocialVisibilityController {
    private final SocialGraphService socialGraphService;

    public InternalSocialVisibilityController(SocialGraphService socialGraphService) {
        this.socialGraphService = socialGraphService;
    }

    /** Les comptes a masquer dans les listes de cet utilisateur, dans les deux sens du blocage. */
    @GetMapping("/hidden")
    public List<String> hidden(@RequestParam String authUserId) {
        return socialGraphService.hiddenAuthUserIds(authUserId);
    }
}
