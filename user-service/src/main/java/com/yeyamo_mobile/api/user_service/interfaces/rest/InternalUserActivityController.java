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
}
