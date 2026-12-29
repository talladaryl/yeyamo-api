package com.yeyamo_mobile.api.place_service.dto;

import java.util.UUID;

/**
 * Ce qu'une CARTE de lieu a besoin de savoir en plus de son resume (F1.4).
 *
 * <p><strong>Pourquoi une projection.</strong> La ville et la couverture d'un
 * lieu sont derriere deux relations paresseuses : {@code Place.city} est un
 * {@code @ManyToOne(fetch = LAZY)} et {@code Place.media} une collection
 * {@code @OneToMany}. Avec {@code spring.jpa.open-in-view=false}, y toucher
 * depuis le DTO leverait une {@code LazyInitializationException} ; y toucher
 * dans la transaction declencherait UNE REQUETE PAR LIEU, soit une trentaine
 * pour un seul affichage de « Pres de vous ». C'est exactement le defaut que
 * F0.2 vient de corriger ailleurs, et il n'est pas question de le reintroduire
 * ici.</p>
 *
 * <p>Cette projection est remplie par une seule requete pour toute la liste.</p>
 *
 * @param placeId l'identifiant du lieu
 * @param cityName le nom lisible de sa ville, jamais un code
 * @param coverMediaId le media de position 0, ou {@code null} si le lieu n'en a
 *     aucun ou si sa premiere image n'a pas d'identifiant media-service
 */
public record PlaceCardProjection(UUID placeId, String cityName, UUID coverMediaId) {
}
