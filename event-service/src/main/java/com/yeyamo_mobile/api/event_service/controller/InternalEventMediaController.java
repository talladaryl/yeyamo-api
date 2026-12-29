package com.yeyamo_mobile.api.event_service.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.event_service.models.EventMedia;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;

/**
 * La galerie d'un evenement, pour les autres services (F1.6).
 *
 * <p><strong>A quoi elle sert.</strong> Au rattrapage des publications
 * automatiques deja creees : content-service en connait le post, mais pas les
 * medias de l'evenement, et le message qui les porte desormais n'a jamais ete
 * emis pour les evenements publies AVANT F1.6. Cette route lui permet de les
 * lire, une fois, sans rejouer la publication.</p>
 *
 * <p><strong>Elle ne rend que des identifiants.</strong> Ni URL, ni nom de
 * fichier, ni proprietaire : un identifiant de media ne dit rien de la personne,
 * et c'est tout ce dont l'appelant a besoin pour demander une vignette a
 * media-service.</p>
 *
 * <p>Protegee par le filtre partage
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tete {@code X-Internal-Token} devant tout chemin {@code /internal/**}.
 * Cette route n'est PAS exposee par la passerelle.</p>
 *
 * <p>Un evenement inconnu rend une galerie VIDE et non une erreur : pour un
 * rattrapage, « cet evenement n'a rien a ajouter » et « cet evenement n'existe
 * plus » appellent la meme conduite, et un 404 obligerait l'appelant a traiter un
 * cas qui ne change rien.</p>
 */
@RestController
@RequestMapping("/internal/events")
public class InternalEventMediaController {

    private final EventMediaRepository media;

    public InternalEventMediaController(EventMediaRepository media) {
        this.media = media;
    }

    @GetMapping("/{id}/media")
    public EventGallery gallery(@PathVariable UUID id) {
        List<UUID> mediaIds = media.findByEventIdOrderByPositionAsc(id).stream()
                .map(EventMedia::getMediaId)
                .filter(java.util.Objects::nonNull)
                .toList();
        return new EventGallery(id, mediaIds);
    }

    /** La galerie, dans l'ordre d'affichage, couverture en position 0. */
    public record EventGallery(UUID eventId, List<UUID> mediaIds) {
    }
}
