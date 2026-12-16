package com.yeyamo_mobile.api.discovery_service.application.port;

import java.util.Optional;

import com.yeyamo_mobile.api.discovery_service.application.maps.RouteResult;

/**
 * Le cache des itineraires deja calcules (C6 R1).
 *
 * <p>C'est le garde-fou de cout le plus efficace du dispositif : deux personnes
 * qui ouvrent le trajet vers la meme sortie, ou la meme personne qui revient sur
 * l'ecran, ne declenchent qu'un seul appel facture. La cle est construite par le
 * service, sur des coordonnees arrondies : un deplacement de quelques metres ne
 * cree pas une entree de plus.</p>
 *
 * <p>Une panne du cache doit degrader vers un appel au fournisseur, jamais vers
 * une erreur : les implementations avalent leurs exceptions.</p>
 */
public interface RouteCachePort {
    Optional<RouteResult> get(String key);

    void put(String key, RouteResult route);
}
