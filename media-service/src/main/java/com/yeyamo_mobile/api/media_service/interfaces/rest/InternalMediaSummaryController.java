package com.yeyamo_mobile.api.media_service.interfaces.rest;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;

/**
 * Ce qu'un autre service doit savoir d'un média avant de s'y référer : à qui il
 * appartient, s'il est prêt, et de quelle nature il est.
 *
 * <p>Protégée par le filtre partagé
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tête {@code X-Internal-Token} devant tout chemin {@code /internal/**}.</p>
 *
 * <p><strong>Sur {@code visibility}</strong> : media-service n'a <em>aucune</em>
 * colonne de visibilité. Le champ est donc <strong>dérivé</strong>, pas lu :
 * {@code PUBLIC} quand le média est {@code READY} et non supprimé, {@code UNAVAILABLE}
 * sinon. Un appelant qui a besoin d'une vraie distinction public/privé devra
 * d'abord l'ajouter au modèle.</p>
 */
@RestController
@RequestMapping("/internal/media")
public class InternalMediaSummaryController {
    private final MediaRepository repository;

    public InternalMediaSummaryController(MediaRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{id}/summary")
    public MediaSummary summary(@PathVariable UUID id) {
        MediaAsset media = repository.findById(id)
                .filter(asset -> asset.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND"));
        boolean usable = media.getStatus() == MediaStatus.READY;
        return new MediaSummary(media.getId(), media.getOwnerId(), media.getStatus().name(),
                usable ? "PUBLIC" : "UNAVAILABLE", media.getType().name(),
                media.getThumbnailStatus() == null ? null : media.getThumbnailStatus().name());
    }

    /**
     * <p>{@code thumbnailStatus} est un AJOUT de champ, en fin de record (T2-D 4.2) :
     * un appelant qui ne lit que les cinq premiers ne change pas. Il existe parce
     * qu'une VIDEO sert desormais de couverture d'evenement, et qu'une couverture
     * sans miniature n'est pas affichable -- la vignette d'une video est produite
     * APRES la reponse d'envoi, donc son etat se demande.</p>
     */
    public record MediaSummary(UUID id, String ownerId, String status, String visibility, String mediaType,
            String thumbnailStatus) {}
}
