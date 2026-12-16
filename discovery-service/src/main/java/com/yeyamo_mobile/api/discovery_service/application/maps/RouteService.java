package com.yeyamo_mobile.api.discovery_service.application.maps;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.discovery_service.application.port.ExternalMapsPort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoRequestLimiterPort;
import com.yeyamo_mobile.api.discovery_service.application.port.RouteCachePort;
import com.yeyamo_mobile.api.discovery_service.application.geo.GeoLimitReachedException;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;

/**
 * Un itineraire entre deux points, calcule par Google et paye par YeYamo (C6 R1).
 *
 * <p>Decision de Daryl : aucun moteur d'itineraire heberge. L'appel part donc
 * chez Google, et tout l'enjeu de cette classe est de rester dans le quota
 * mensuel gratuit. Trois garde-fous, dans cet ordre precis :</p>
 *
 * <ol>
 *   <li><strong>Le meme point</strong> -- origine et destination identiques apres
 *       arrondi : aucun appel, un trajet nul. C'est le cas d'une carte ouverte
 *       sur sa propre position.</li>
 *   <li><strong>Le cache</strong> -- dix minutes, sur des coordonnees arrondies au
 *       dix-millieme de degre, soit une dizaine de metres. Deux personnes qui
 *       ouvrent le trajet vers la meme sortie ne coutent qu'un appel. C'est le
 *       garde-fou qui rapporte le plus, et il passe AVANT le budget du jour :
 *       une reponse deja payee ne doit pas etre refusee parce que le quota du
 *       jour est atteint.</li>
 *   <li><strong>Les deux budgets</strong> -- vingt appels par minute et par
 *       personne contre l'emballement d'un ecran, et un plafond quotidien global
 *       contre la facture. Le plafond par personne passe en premier, avant meme
 *       le cache : une boucle de requetes doit etre arretee meme quand elle
 *       porte sur une reponse en cache.</li>
 * </ol>
 *
 * <p>Discipline de journal : jamais une coordonnee, jamais la cle du
 * fournisseur, jamais une adresse. Le journal ne porte que le mode, l'origine de
 * la reponse (cache ou appel) et, en cas de refus, le code.</p>
 */
@Service
public class RouteService {
    private static final Logger log = LoggerFactory.getLogger(RouteService.class);

    /**
     * Le pas d'arrondi de la cle de cache : quatre decimales, environ onze
     * metres a l'equateur. Plus fin, le cache ne servirait a rien -- le GPS
     * bouge de quelques metres a chaque relevé ; plus grossier, le trajet
     * affiche partirait d'un point visiblement faux.
     */
    static final int KEY_SCALE = 4;

    private final ExternalMapsPort maps;
    private final RouteCachePort cache;
    private final GeoRequestLimiterPort limiter;

    public RouteService(ExternalMapsPort maps, RouteCachePort cache, GeoRequestLimiterPort limiter) {
        this.maps = maps;
        this.cache = cache;
        this.limiter = limiter;
    }

    /**
     * @param userId le demandeur, pour le quota par minute uniquement.
     * @throws IllegalArgumentException coordonnee absente ou hors bornes (400).
     * @throws RouteException {@code ROUTE_LIMIT_REACHED} (429),
     *         {@code ROUTE_NOT_FOUND} (404), {@code ROUTE_UNAVAILABLE} (503).
     */
    public RouteResult route(String userId, Double originLatitude, Double originLongitude,
            Double destinationLatitude, Double destinationLongitude, TravelMode mode) {
        Coordinate origin = coordinate(originLatitude, originLongitude, "de départ");
        Coordinate destination = coordinate(destinationLatitude, destinationLongitude, "d’arrivée");
        TravelMode travelMode = mode == null ? TravelMode.DRIVE : mode;

        // 1. Le meme point : rien a calculer, rien a payer.
        String originKey = keyOf(origin);
        String destinationKey = keyOf(destination);
        if (originKey.equals(destinationKey)) {
            log.info("event=GEO_ROUTE mode={} cached=false provider=false reason=same_point", travelMode);
            return new RouteResult(0L, 0L, "", origin, destination);
        }

        // 2. Le quota par personne, avant tout le reste : il protege aussi le cache.
        limitUser(userId);

        // 3. Le cache, avant le budget du jour : une reponse deja payee se rend.
        String key = "route:v1:" + travelMode + ':' + originKey + ':' + destinationKey;
        Optional<RouteResult> cached = cache.get(key);
        if (cached.isPresent()) {
            log.info("event=GEO_ROUTE mode={} cached=true provider=false", travelMode);
            return cached.get();
        }

        // 4. Le plafond quotidien, juste avant l'appel facture.
        limitDaily();

        RouteResult result = call(origin, destination, travelMode);
        cache.put(key, result);
        log.info("event=GEO_ROUTE mode={} cached=false provider=true", travelMode);
        return result;
    }

    /**
     * L'appel au fournisseur, dont toute panne devient un code d'itineraire.
     *
     * <p>Rien ne doit sortir d'ici en 500 : une exception inattendue -- un corps
     * illisible, une classe de transport nouvelle -- devient
     * {@code ROUTE_UNAVAILABLE}, parce que l'ecran du mobile sait quoi en faire
     * et qu'un 500 ne lui apprendrait rien.</p>
     */
    private RouteResult call(Coordinate origin, Coordinate destination, TravelMode mode) {
        RouteResult result;
        try {
            result = maps.route(origin, destination, mode);
        } catch (RuntimeException failure) {
            throw translate(failure);
        }
        if (result == null || result.distanceMeters() <= 0 || result.encodedPolyline() == null
                || result.encodedPolyline().isBlank()) {
            // Un trajet sans trace ni distance n'est pas affichable : le mobile
            // doit passer a son repli plutot que dessiner une ligne vide.
            log.info("event=GEO_ROUTE_EMPTY mode={}", mode);
            throw RouteException.notFound();
        }
        return result;
    }

    /**
     * Traduit les refus de l'adaptateur en codes d'itineraire.
     *
     * <p>Un seul cas devient un 404 : le fournisseur a repondu, et il n'y a pas
     * de trajet. Tout le reste -- cle refusee, quota Google, delai depasse, corps
     * illisible -- est une indisponibilite. L'ecran du mobile n'a pas a
     * distinguer plus finement : il affiche la meme chose et bascule sur son
     * repli a vol d'oiseau.</p>
     */
    private RouteException translate(RuntimeException failure) {
        if (failure instanceof RouteException already) {
            return already;
        }
        String code = failure instanceof ExternalMapsException refusal ? refusal.code() : null;
        if ("ADDRESS_NOT_FOUND".equals(code) || "LOCATION_NOT_FOUND".equals(code)) {
            return RouteException.notFound();
        }
        log.warn("event=GEO_ROUTE_REFUSED providerCode={}", code == null ? "UNKNOWN" : code);
        return RouteException.unavailable();
    }

    private void limitUser(String userId) {
        try {
            limiter.checkRouteUser(userId);
        } catch (GeoLimitReachedException exhausted) {
            throw RouteException.limitReached("Trop d’itinéraires demandés. Patientez une minute.");
        }
    }

    private void limitDaily() {
        try {
            limiter.checkRouteDailyBudget();
        } catch (GeoLimitReachedException exhausted) {
            throw RouteException.limitReached("Les itinéraires sont momentanément indisponibles. Réessayez demain.");
        }
    }

    private Coordinate coordinate(Double latitude, Double longitude, String role) {
        if (latitude == null || longitude == null) {
            throw new IllegalArgumentException("Les coordonnées " + role + " sont requises");
        }
        if (!Double.isFinite(latitude) || latitude < -90d || latitude > 90d
                || !Double.isFinite(longitude) || longitude < -180d || longitude > 180d) {
            throw new IllegalArgumentException("Les coordonnées " + role + " sont hors limites");
        }
        return new Coordinate(latitude, longitude);
    }

    /** Une coordonnee arrondie, rendue stable pour servir de cle. */
    static String keyOf(Coordinate point) {
        return round(point.latitude()) + "," + round(point.longitude());
    }

    private static String round(double value) {
        return BigDecimal.valueOf(value).setScale(KEY_SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
