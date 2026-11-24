package com.yeyamo_mobile.api.place_service.proposal;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Reconnaître qu'un lieu proposé est en réalité un lieu déjà connu.
 *
 * <p>Deux conditions, toutes deux nécessaires : le <strong>nom normalisé</strong>
 * identique, et une distance de moins de {@link #MATCH_RADIUS_METRES}. Le nom seul
 * rattacherait « Hôtel Central » de Douala à celui de Yaoundé ; la distance seule
 * rattacherait deux commerces voisins mais distincts.</p>
 */
public final class PlaceMatching {
    /** Au-delà, deux lieux de même nom sont considérés comme différents. */
    public static final double MATCH_RADIUS_METRES = 100;

    private static final double EARTH_RADIUS_METRES = 6_371_000;

    private PlaceMatching() {}

    /**
     * Minuscules, sans accents, sans ponctuation, espaces réduits à un seul.
     *
     * <p>« Hôtel  du Centre ! » et « hotel du centre » donnent donc la même valeur.</p>
     */
    public static String normalise(String name) {
        if (name == null) {
            return "";
        }
        String withoutAccents = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return withoutAccents.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /** Distance de Haversine, en mètres. */
    public static double distanceMetres(double latitude1, double longitude1, double latitude2,
            double longitude2) {
        double deltaLatitude = Math.toRadians(latitude2 - latitude1);
        double deltaLongitude = Math.toRadians(longitude2 - longitude1);
        double a = Math.sin(deltaLatitude / 2) * Math.sin(deltaLatitude / 2)
                + Math.cos(Math.toRadians(latitude1)) * Math.cos(Math.toRadians(latitude2))
                * Math.sin(deltaLongitude / 2) * Math.sin(deltaLongitude / 2);
        return 2 * EARTH_RADIUS_METRES * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Vrai si les deux lieux portent le même nom et sont à moins de 100 m. */
    public static boolean samePlace(String name1, double latitude1, double longitude1,
            String name2, double latitude2, double longitude2) {
        if (!normalise(name1).equals(normalise(name2)) || normalise(name1).isEmpty()) {
            return false;
        }
        return distanceMetres(latitude1, longitude1, latitude2, longitude2) < MATCH_RADIUS_METRES;
    }
}
