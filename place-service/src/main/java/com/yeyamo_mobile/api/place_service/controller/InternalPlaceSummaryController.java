package com.yeyamo_mobile.api.place_service.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.place_service.dto.InternalPlaceSummary;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Ce qu'event-service doit savoir d'un lieu pour s'y rattacher : son nom, son adresse,
 * ses coordonnées et son statut.
 *
 * <p>Le statut est rendu tel quel, sans filtrage : c'est à l'appelant de décider ce
 * qu'il accepte. event-service n'accepte qu'un lieu {@code PUBLISHED}.</p>
 *
 * <p>Protégée par le filtre partagé
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tête {@code X-Internal-Token} devant tout chemin {@code /internal/**}.</p>
 *
 * <p><strong>Le même défaut que catalog, corrigé ici aussi (27/12).</strong> Cette
 * route chargeait un {@code Place} puis lisait {@code place.getCity().getName()}.
 * {@code Place.city} est {@code @ManyToOne(fetch = FetchType.LAZY)}
 * ({@code Place:66}), le contrôleur n'est pas transactionnel et place-service
 * tourne avec {@code spring.jpa.open-in-view=false} : la lecture portait donc sur
 * un mandataire sans session. Un {@code place.getCity() == null} était par-dessus
 * trompeur -- un mandataire n'est jamais nul, la garde ne protégeait rien.</p>
 *
 * <p>La route lit désormais une PROJECTION, {@code findInternalSummaryById} :
 * aucune entité ne sort de la session, donc rien ne peut être chargé trop tard.
 * Le contrat JSON est inchangé.</p>
 */
@RestController
@RequestMapping("/internal/places")
public class InternalPlaceSummaryController {
    private final PlaceRepository places;

    public InternalPlaceSummaryController(PlaceRepository places) {
        this.places = places;
    }

    @GetMapping("/{id}/summary")
    public InternalPlaceSummary summary(@PathVariable UUID id) {
        return places.findInternalSummaryById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PLACE_NOT_FOUND"));
    }
}
