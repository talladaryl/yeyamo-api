package com.yeyamo_mobile.api.booking_service.infrastructure.web;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.PublicOfferView;
import com.yeyamo_mobile.api.booking_service.application.OfferService;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

/**
 * La lecture publique des offres réservables.
 *
 * <p>Nouvelle route, à côté de {@code GET /api/v1/activities}, qui rend des
 * <strong>créneaux</strong> et reste le contrat des écrans existants. Ici, ce sont des
 * <strong>offres</strong>, avec leurs conditions et leurs créneaux réservables.</p>
 *
 * <p>Les offres des partenaires non approuvés sont exclues <strong>dans la
 * requête</strong> ({@code BookableOfferRepository.findPublishedWithOpenSlots}), comme
 * pour les créneaux : une offre suspendue ne doit pas apparaître, même le temps d'un
 * filtrage en mémoire.</p>
 */
@RestController
@RequestMapping("/api/v1/offers")
@SecurityRequirement(name = "bearerAuth")
public class PublicOfferController {

    private final OfferService offers;

    public PublicOfferController(OfferService offers) {
        this.offers = offers;
    }

    /**
     * Les offres publiques.
     *
     * <p>T2-B 3.1 : {@code placeId} est AJOUTE, facultatif, pour que la fiche
     * d'un lieu puisse montrer ses offres. Un parametre absent rend exactement la
     * meme liste qu'avant.</p>
     */
    @GetMapping
    public Page<PublicOfferView> list(
            @RequestParam(required = false) OfferKind kind,
            @RequestParam(required = false) java.util.UUID placeId,
            @PageableDefault(size = 20) Pageable pageable) {
        return offers.published(kind, placeId, pageable);
    }

    /** Le détail, avec les créneaux ouverts des 30 prochains jours. */
    @GetMapping("/{id}")
    public PublicOfferView detail(@PathVariable UUID id) {
        return offers.publicDetail(id);
    }
}
