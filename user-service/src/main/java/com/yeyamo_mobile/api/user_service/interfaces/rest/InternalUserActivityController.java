package com.yeyamo_mobile.api.user_service.interfaces.rest;

import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.user_service.application.UserProfileService;

@RestController
@RequestMapping("/internal/users")
public class InternalUserActivityController {
    private final UserProfileService service;
    public InternalUserActivityController(UserProfileService service) { this.service = service; }
    @GetMapping(value = "/interface-language", produces = "text/plain")
    public org.springframework.http.ResponseEntity<String> interfaceLanguage(
            @org.springframework.web.bind.annotation.RequestHeader("X-Recipient-Id") String id) {
        return org.springframework.http.ResponseEntity.of(service.interfaceLanguage(id));
    }

    @GetMapping("/inactive")
    public List<String> inactive(@RequestParam Instant before, @RequestParam(defaultValue = "500") int limit) {
        return service.inactiveBefore(before, limit);
    }

    /**
     * CP 8.2. Les noms affiches d'un lot de comptes.
     *
     * <p>Protege par {@code InternalServiceTokenFilter}, qui exige
     * {@code X-Internal-Token} devant tout chemin {@code /internal/**}, et absente
     * des routes de la passerelle : elle ne sort pas du reseau interne.</p>
     *
     * <p>Une route existait deja pour les identites de contenu
     * ({@code GET /users/social/identities}), mais elle exige un VISITEUR pour
     * filtrer la visibilite des profils. notification-service n'en a pas : il
     * compose un message, il ne regarde pas un fil. D'ou cette route-ci, qui ne
     * rend que le nom.</p>
     */
    @GetMapping("/display-names")
    public List<UserProfileService.DisplayNameView> displayNames(@RequestParam List<String> authUserIds) {
        return service.displayNames(authUserIds);
    }

    /**
     * H2 1.4. Le compte que designe un « @identifiant ».
     *
     * <p><strong>Pourquoi elle existe.</strong> L'etape « Equipe » du parcours de
     * creation invite par @identifiant, et une affectation d'equipe se fait sur
     * un IDENTIFIANT DE COMPTE ({@code authUserId}), pas sur un identifiant de
     * profil. Or la route publique {@code GET /users/handle/{handle}} rend un
     * {@code PublicProfileResponse}, qui ne porte volontairement pas
     * l'{@code authUserId} -- l'exposer publiquement relierait un profil social
     * a un compte, ce que T2-A a precisement separe.</p>
     *
     * <p><strong>Ce qu'elle ne rend pas.</strong> Rien d'autre que
     * l'{@code authUserId} : ni nom, ni avatar, ni visibilite. L'appelant qui a
     * besoin du nom affiche passe par {@code /internal/users/display-names}.</p>
     *
     * <p>404 quand l'identifiant ne designe personne. Un @identifiant est PUBLIC
     * -- il figure dans les liens et sur le profil -- donc dire qu'il n'existe
     * pas ne revele rien, contrairement a une adresse e-mail (T2-D 5.1).</p>
     *
     * <p>Protegee par {@code InternalServiceTokenFilter}, qui exige
     * {@code X-Internal-Token} devant tout chemin {@code /internal/**}, et absente
     * des routes de la passerelle : elle ne sort pas du reseau interne.</p>
     */
    @GetMapping("/by-handle")
    public HandleOwner byHandle(@RequestParam String handle) {
        if (handles == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Profil introuvable");
        }
        return handles.resolve(handle)
                .map(profile -> new HandleOwner(profile.getAuthUserId()))
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Profil introuvable"));
    }

    /** L'identifiant de compte, et rien d'autre. */
    public record HandleOwner(String authUserId) {}

    /**
     * Injecte par mutateur et {@code required = false} : absent, la route rend 404
     * et le reste du controleur ne change pas.
     */
    private com.yeyamo_mobile.api.user_service.handle.PublicHandleService handles;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHandles(com.yeyamo_mobile.api.user_service.handle.PublicHandleService value) {
        this.handles = value;
    }
}
