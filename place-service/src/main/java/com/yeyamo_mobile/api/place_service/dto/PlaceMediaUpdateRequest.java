package com.yeyamo_mobile.api.place_service.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/**
 * La nouvelle galerie d'un lieu (P2 e).
 *
 * <p>La liste entiere, dans l'ordre d'affichage : la PREMIERE est la couverture.
 * Ce n'est pas un ajout mais un remplacement, parce que reordonner et supprimer
 * doivent passer par le meme geste -- un ajout seul ne permettrait pas de changer
 * la couverture.</p>
 *
 * <p>{@code @NotEmpty} dit la regle de P2 a : un lieu publie par un partenaire a
 * une couverture. Vider la galerie n'est donc pas possible par cette route ; c'est
 * voulu.</p>
 */
public class PlaceMediaUpdateRequest {

    @NotEmpty(message = "Ajoutez une photo de couverture")
    @Valid
    private List<PlaceRequest.PlaceMediaRequest> media;

    public List<PlaceRequest.PlaceMediaRequest> getMedia() {
        return media;
    }

    public void setMedia(List<PlaceRequest.PlaceMediaRequest> media) {
        this.media = media;
    }
}
