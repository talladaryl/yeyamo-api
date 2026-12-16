package com.yeyamo_mobile.api.discovery_service.application.maps;

/**
 * Le refus d'un itineraire, avec le code et le statut que l'application lira.
 *
 * <p>C6 R1. L'adaptateur Google parle en {@code MAPS_UNAVAILABLE} et
 * {@code ADDRESS_NOT_FOUND} -- des codes partages avec le geocodage. L'ecran
 * d'itineraire du mobile, lui, doit distinguer trois situations et une seule
 * fois : budget epuise, aucun trajet, fournisseur muet. C'est ici que la
 * traduction se fait, une fois pour toutes, et c'est pourquoi cette classe porte
 * son statut : l'ecran choisit son repli sur le CODE, pas sur un message.</p>
 *
 * <p>Le statut est un entier et non un {@code HttpStatus} : la couche
 * applicative n'a pas a connaitre Spring Web.</p>
 */
public class RouteException extends RuntimeException {
    /** Le budget du jour ou de la minute est epuise. 429. */
    public static final String LIMIT_REACHED = "ROUTE_LIMIT_REACHED";
    /** Aucun trajet entre ces deux points. 404. */
    public static final String NOT_FOUND = "ROUTE_NOT_FOUND";
    /** Le fournisseur n'a pas repondu, ou a refuse. 503. */
    public static final String UNAVAILABLE = "ROUTE_UNAVAILABLE";

    private final String code;
    private final int status;

    private RouteException(String code, int status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public static RouteException limitReached(String message) {
        return new RouteException(LIMIT_REACHED, 429, message);
    }

    public static RouteException notFound() {
        return new RouteException(NOT_FOUND, 404, "Aucun itinéraire entre ces deux points");
    }

    public static RouteException unavailable() {
        return new RouteException(UNAVAILABLE, 503, "Service d'itinéraire momentanément indisponible");
    }

    public String code() { return code; }

    public int status() { return status; }
}
