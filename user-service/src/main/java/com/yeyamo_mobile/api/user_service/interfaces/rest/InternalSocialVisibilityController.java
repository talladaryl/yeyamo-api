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

    /**
     * Si ce spectateur peut voir le CONTENU de cet auteur (T2-A, contrôle 1).
     *
     * <p>Depuis que l'en-tete d'un profil prive repond 200, c'est le SERVEUR qui
     * doit fermer son contenu, et non l'application. content-service interroge
     * cette route avant de rendre les publications d'un auteur.</p>
     *
     * <p>{@code viewerAuthUserId} est facultatif : absent, la lecture est
     * anonyme et seul un profil {@code PUBLIC} est ouvert.</p>
     */
    @GetMapping("/content-access")
    public ContentAccessResponse contentAccess(
            @RequestParam(required = false) String viewerAuthUserId,
            @RequestParam String authorAuthUserId) {
        return new ContentAccessResponse(
                socialGraphService.canSeeContentOf(viewerAuthUserId, authorAuthUserId));
    }

    /**
     * Parmi ces comptes, ceux dont le contenu est PUBLIC.
     *
     * <p>Pour les surfaces ANONYMES : le fil public et les publications d'un
     * auteur servies sans jeton, que feed-service expose en {@code permitAll}.
     * Un seul appel par page.</p>
     */
    @GetMapping("/public-authors")
    public List<String> publicAuthors(@RequestParam List<String> authUserIds) {
        return socialGraphService.publicContentAuthors(authUserIds);
    }

    /** Une seule reponse, et aucune raison : la confidentialite ne s'explique pas. */
    public record ContentAccessResponse(boolean allowed) {}
}
