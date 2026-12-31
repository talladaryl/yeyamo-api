package com.yeyamo_mobile.api.place_service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;

import tools.jackson.databind.json.JsonMapper;

/**
 * Les coordonnees d'un lieu sortent bien de l'API (C6 R3).
 *
 * <p>Pourquoi ce test existe. L'ecran de trajet de C6 R2 ne peut rien afficher
 * sans {@code latitude} et {@code longitude} : un renommage de champ, ou leur
 * disparition d'une des deux formes de reponse, ferait disparaitre le bouton
 * « Voir le trajet » en silence -- l'application masque le bouton quand la
 * position est inconnue, exactement comme quand le lieu n'en a pas. Le defaut
 * serait donc invisible.</p>
 *
 * <p>Ce qui est verifie est le NOM des champs dans le JSON, pas la valeur
 * stockee : c'est le nom que l'application lit. La serialisation passe par
 * Jackson 3, celui du convertisseur HTTP de Spring Boot 4.1.</p>
 */
class PlaceCoordinatesContractTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Le detail d'un lieu porte latitude et longitude")
    void theDetailCarriesTheCoordinates() {
        PlaceResponse response = new PlaceResponse(
                UUID.randomUUID(), UUID.randomUUID(), 1L, "Restaurant", 1L, "Littoral",
                UUID.randomUUID(), "Douala", null, null, "Chez Nkolo", "chez-nkolo", "Cuisine camerounaise",
                4.0511, 9.7679, "s0dnh", "Bonanjo", "CM", null, null, PlaceStatus.PUBLISHED,
                List.of(), List.of(), Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));

        String json = mapper.writeValueAsString(response);

        assertTrue(json.contains("\"latitude\":4.0511"), () -> "latitude absente : " + json);
        assertTrue(json.contains("\"longitude\":9.7679"), () -> "longitude absente : " + json);
        assertEquals(4.0511, mapper.readTree(json).path("latitude").asDouble());
    }

    @Test
    @DisplayName("Le resume d'un lieu -- celui de la carte -- aussi")
    void theSummaryCarriesThemToo() {
        // C'est cette forme que rend GET /places/nearby, donc celle que lit la
        // carte des lieux, d'ou part « Voir le trajet ».
        // F1.4 : deux champs ajoutes en fin de record -- la ville lisible et la
        // couverture. Renseignes ici, pour que ce test couvre aussi la forme
        // complete que rend desormais la carte.
        // T2b.1 : un troisieme, le SLUG de la categorie, d'ou part la traduction.
        PlaceSummaryResponse response = new PlaceSummaryResponse(UUID.randomUUID(), "Chez Nkolo", "chez-nkolo",
                4.0511, 9.7679, "Bonanjo", PlaceStatus.PUBLISHED, "Restaurant", 2.4,
                "Douala 1", UUID.randomUUID(), "restaurant");

        var json = mapper.readTree(mapper.writeValueAsString(response));

        assertEquals(4.0511, json.path("latitude").asDouble());
        assertEquals(9.7679, json.path("longitude").asDouble());
        // T2b.1 : le mobile traduit la categorie par son slug, jamais par son
        // nom francais. Le resume doit donc porter LES DEUX -- le slug pour la
        // traduction, le nom comme repli d'un code inconnu du mobile.
        assertEquals("restaurant", json.path("categorySlug").asText(), "le slug doit voyager");
        assertEquals("Restaurant", json.path("categoryName").asText(), "et le nom reste, comme repli");
    }

    @Test
    @DisplayName("Un lieu sans position rend null, et non zero")
    void anUnlocatedPlaceIsNullNotZero() {
        // Zero, zero est un point reel -- au large du golfe de Guinee. Un lieu
        // sans position doit se lire comme inconnu, pour que l'application masque
        // le bouton au lieu d'ouvrir un trajet vers l'ocean.
        // Ville et couverture nulles : un lieu sans media et sans ville reste un
        // resume valable, et la carte retombe sur son repli plat.
        PlaceSummaryResponse response = new PlaceSummaryResponse(UUID.randomUUID(), "Sans position", "sans-position",
                null, null, null, PlaceStatus.DRAFT, null, null, null, null, null);

        var json = mapper.readTree(mapper.writeValueAsString(response));

        assertTrue(json.path("latitude").isNull(), "latitude doit être nulle, pas zéro");
        assertTrue(json.path("longitude").isNull(), "longitude doit être nulle, pas zéro");
        // Un lieu sans categorie : le slug est nul, et le mobile se replie sur
        // rien du tout plutot que d'afficher un code.
        assertTrue(json.path("categorySlug").isNull(), "un lieu sans catégorie n'a pas de slug");
    }
}
