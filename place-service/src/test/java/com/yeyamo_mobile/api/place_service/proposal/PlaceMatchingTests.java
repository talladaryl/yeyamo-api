package com.yeyamo_mobile.api.place_service.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Reconnaître qu'un lieu proposé est un lieu déjà connu demande les deux conditions :
 * le même nom <em>et</em> la proximité. Chacune seule se trompe.
 */
class PlaceMatchingTests {

    private static final double DOUALA_LAT = 4.0469;
    private static final double DOUALA_LNG = 9.6966;

    @Test
    @DisplayName("Le nom est comparé sans accents, sans ponctuation et sans casse")
    void namesAreNormalised() {
        assertThat(PlaceMatching.normalise("Hôtel  du Centre !")).isEqualTo("hotel du centre");
        assertThat(PlaceMatching.normalise("HOTEL DU CENTRE")).isEqualTo("hotel du centre");
        assertThat(PlaceMatching.normalise("Café-Théâtre")).isEqualTo("cafe theatre");
        assertThat(PlaceMatching.normalise(null)).isEmpty();
        assertThat(PlaceMatching.normalise("   ")).isEmpty();
    }

    @Test
    @DisplayName("La distance de Haversine est juste à quelques mètres près")
    void distanceIsAccurate() {
        // Un degre de latitude vaut environ 111 km.
        double metres = PlaceMatching.distanceMetres(DOUALA_LAT, DOUALA_LNG, DOUALA_LAT + 0.001, DOUALA_LNG);
        assertThat(metres).isBetween(110.0, 112.0);
        assertThat(PlaceMatching.distanceMetres(DOUALA_LAT, DOUALA_LNG, DOUALA_LAT, DOUALA_LNG)).isZero();
    }

    @Test
    @DisplayName("Même nom à 80 m : c'est le même lieu")
    void sameNameWithinRadiusMatches() {
        double offset = 0.00072; // environ 80 m vers le nord
        assertThat(PlaceMatching.samePlace("Hôtel du Centre", DOUALA_LAT, DOUALA_LNG,
                "hotel du centre", DOUALA_LAT + offset, DOUALA_LNG)).isTrue();
    }

    @Test
    @DisplayName("Même nom à 150 m : deux lieux différents")
    void sameNameBeyondRadiusDoesNotMatch() {
        double offset = 0.00135; // environ 150 m
        assertThat(PlaceMatching.distanceMetres(DOUALA_LAT, DOUALA_LNG, DOUALA_LAT + offset, DOUALA_LNG))
                .isGreaterThan(PlaceMatching.MATCH_RADIUS_METRES);
        assertThat(PlaceMatching.samePlace("Hôtel du Centre", DOUALA_LAT, DOUALA_LNG,
                "Hotel du Centre", DOUALA_LAT + offset, DOUALA_LNG)).isFalse();
    }

    @Test
    @DisplayName("Noms différents au même endroit : deux lieux différents")
    void differentNamesAtTheSameSpotDoNotMatch() {
        assertThat(PlaceMatching.samePlace("Bar des Sports", DOUALA_LAT, DOUALA_LNG,
                "Restaurant du Port", DOUALA_LAT, DOUALA_LNG)).isFalse();
    }

    @Test
    @DisplayName("Un nom vide ne rattache jamais rien")
    void emptyNameNeverMatches() {
        assertThat(PlaceMatching.samePlace("   ", DOUALA_LAT, DOUALA_LNG, "", DOUALA_LAT, DOUALA_LNG)).isFalse();
    }
}
