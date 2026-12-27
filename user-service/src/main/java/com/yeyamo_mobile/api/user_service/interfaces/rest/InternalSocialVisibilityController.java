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

    /**
     * Tous les blocages, par pages, pour rejouer une projection (AP 1.4).
     *
     * <p><strong>Pourquoi cette route existe.</strong> feed-service tient sa propre
     * copie des blocages ({@code feed_blocked_authors}, migration V12), alimentee
     * par l'evenement {@code social.blocked}. Les blocages poses AVANT H1 n'ont
     * jamais produit cet evenement -- 55 bloque 5 depuis le 08/12, et le fil ne le
     * sait pas. Un evenement passe ne revient pas : il faut pouvoir relire l'etat
     * chez son proprietaire.</p>
     *
     * <p><strong>Ce que la reponse porte, et rien d'autre.</strong> Des couples
     * d'identifiants d'authentification. Ni nom, ni adresse, ni motif de blocage --
     * un motif n'existe d'ailleurs pas, et il ne devrait jamais sortir d'ici s'il
     * existait.</p>
     *
     * <p>Le curseur porte sur le COUPLE, parce que {@code blocks} n'a pas de clef
     * technique a parcourir : {@code afterBlocker} et {@code afterBlocked} sont le
     * dernier couple deja vu, et {@code null} demarre au debut.</p>
     *
     * <p>Protegee par {@code InternalServiceTokenFilter}, comme les trois routes
     * ci-dessus, et absente des routes de la passerelle.</p>
     */
    @GetMapping("/blocks")
    public BlockPage blocks(
            @RequestParam(required = false) String afterBlocker,
            @RequestParam(required = false) String afterBlocked,
            @RequestParam(defaultValue = "200") int size) {
        return socialGraphService.blockPairsAfter(afterBlocker, afterBlocked, size);
    }

    /** Un couple de blocage, tel que feed-service le rejoue. */
    public record BlockPair(String blockerAuthUserId, String blockedAuthUserId) {}

    /** Une page, et de quoi demander la suivante. {@code null} quand c'est la derniere. */
    public record BlockPage(List<BlockPair> items, String nextBlocker, String nextBlocked) {}

    /** Une seule reponse, et aucune raison : la confidentialite ne s'explique pas. */
    public record ContentAccessResponse(boolean allowed) {}
}
