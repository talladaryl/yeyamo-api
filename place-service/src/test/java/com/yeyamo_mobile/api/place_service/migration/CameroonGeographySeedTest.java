package com.yeyamo_mobile.api.place_service.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * CP 5.1 — le référentiel géographique que l'étape 2 d'« Ajouter un lieu » lit.
 *
 * <p>Constat de Daryl : les listes « Région » et « Ville » étaient vides, et la
 * création d'un lieu bloquée. Cause : les tables {@code regions} et
 * {@code cities} de place-service n'avaient <strong>jamais</strong> été
 * amorcées — {@code V9} amorce les catégories, rien n'amorçait la géographie.
 * {@code GET /api/v1/regions} répondait donc 200 avec une liste vide.</p>
 *
 * <p>Ce test lit la migration {@code V12} elle-même. Il ne l'exécute pas : sa
 * syntaxe est celle de PostgreSQL ({@code ON CONFLICT}, {@code gen_random_uuid},
 * {@code VALUES … AS v(…)}), que H2 ne reproduit pas fidèlement, et ce dépôt n'a
 * ni base PostgreSQL ni Testcontainers utilisables hors ligne. Ce qu'il protège
 * est néanmoins réel, et c'est ce qui casse en pratique : une ville rattachée à
 * une région qui n'existe pas, un slug en double, une coordonnée hors du pays,
 * un code officiel erroné, ou une migration qui cesserait d'être rejouable.</p>
 */
class CameroonGeographySeedTest {

    /** Les dix régions, avec leur code officiel. Source : referentiel pays. */
    private static final List<String> REGION_SLUGS = List.of(
            "adamaoua", "centre", "est", "extreme-nord", "littoral",
            "nord", "nord-ouest", "ouest", "sud", "sud-ouest");

    private static final String SQL = read();

    private static String read() {
        try {
            return new String(new ClassPathResource("db/migration/V12__seed_cameroon_regions_and_cities.sql")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("Migration V12 introuvable", exception);
        }
    }

    /** Une ville du bloc `VALUES` : région, nom, slug, latitude, longitude. */
    private record City(String regionSlug, String name, String slug, double latitude, double longitude) {}

    private static List<City> cities() {
        // Les espaces d'alignement sont tolérés, et `''` est une apostrophe
        // échappée en SQL — « Ma''an » est une vraie commune, pas une faute.
        Pattern row = Pattern.compile(
                "\\('([a-z-]+)'\\s*,\\s*'((?:[^']|'')+)'\\s*,\\s*'([a-z0-9-]+)'\\s*,"
                        + "\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\)");
        Matcher matcher = row.matcher(SQL.substring(SQL.indexOf("INSERT INTO cities")));
        List<City> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(new City(matcher.group(1), matcher.group(2), matcher.group(3),
                    Double.parseDouble(matcher.group(4)), Double.parseDouble(matcher.group(5))));
        }
        return found;
    }

    @Test
    @DisplayName("Les dix régions du Cameroun sont amorcées, avec leur code officiel")
    void theTenRegionsAreSeeded() {
        for (String slug : REGION_SLUGS) {
            assertTrue(SQL.contains("'" + slug + "'"), "région absente : " + slug);
        }
        for (String code : List.of("'01'", "'02'", "'03'", "'04'", "'05'",
                "'06'", "'07'", "'08'", "'09'", "'10'")) {
            assertTrue(SQL.contains(code), "code officiel absent : " + code);
        }
        // `regions.slug` et `regions.code` sont uniques : un doublon ferait
        // echouer la migration entiere sur une base neuve.
        Matcher regions = Pattern.compile(
                "\\('[^']+',\\s*'([a-z-]+)',\\s*'(\\d{2})',\\s*'CM'").matcher(SQL);
        Set<String> slugs = new LinkedHashSet<>();
        Set<String> codes = new LinkedHashSet<>();
        int count = 0;
        while (regions.find()) {
            count++;
            assertTrue(slugs.add(regions.group(1)), "slug de région en double : " + regions.group(1));
            assertTrue(codes.add(regions.group(2)), "code de région en double : " + regions.group(2));
        }
        assertEquals(10, count, "il y a exactement dix régions");
    }

    @Test
    @DisplayName("Chaque ville est rattachée à une région qui existe")
    void everyCityBelongsToASeededRegion() {
        List<City> cities = cities();
        assertFalse(cities.isEmpty(), "aucune ville lue dans la migration");
        for (City city : cities) {
            assertTrue(REGION_SLUGS.contains(city.regionSlug()),
                    "ville rattachée à une région inconnue : " + city.name() + " -> " + city.regionSlug());
        }
    }

    @Test
    @DisplayName("Chaque région a au moins une ville : aucune liste ne reste vide")
    void noRegionIsLeftWithoutACity() {
        Set<String> withCities = new LinkedHashSet<>();
        for (City city : cities()) {
            withCities.add(city.regionSlug());
        }
        for (String slug : REGION_SLUGS) {
            assertTrue(withCities.contains(slug),
                    "région sans aucune ville, la liste resterait vide : " + slug);
        }
    }

    @Test
    @DisplayName("Aucun couple (région, slug) en double : la contrainte d'unicité tient")
    void cityKeysAreUnique() {
        Set<String> keys = new LinkedHashSet<>();
        for (City city : cities()) {
            assertTrue(keys.add(city.regionSlug() + '/' + city.slug()),
                    "ville en double dans sa région : " + city.slug());
        }
    }

    @Test
    @DisplayName("Toutes les coordonnées tombent au Cameroun")
    void everyCoordinateIsInsideCameroon() {
        // Boîte englobante du pays, volontairement large : ce test attrape une
        // inversion latitude/longitude ou un chiffre oublié, pas une imprécision.
        for (City city : cities()) {
            assertTrue(city.latitude() >= 1.6 && city.latitude() <= 13.1,
                    "latitude hors du Cameroun : " + city.name() + " = " + city.latitude());
            assertTrue(city.longitude() >= 8.4 && city.longitude() <= 16.2,
                    "longitude hors du Cameroun : " + city.name() + " = " + city.longitude());
        }
    }

    @Test
    @DisplayName("Les deux grandes villes sont couvertes par leurs arrondissements")
    void theTwoMainCitiesAreCovered() {
        // Le référentiel est celui des ARRONDISSEMENTS : « Douala » et
        // « Yaoundé » n'y figurent pas comme entrées uniques, mais comme
        // Douala 1 à 6 et Yaoundé 1 à 7. C'est le découpage administratif réel,
        // et c'est lui que le préremplissage par proximité (CP 5.2) retrouve.
        List<City> douala = cities().stream().filter(c -> c.slug().startsWith("douala-")).toList();
        assertEquals(6, douala.size(), "les six arrondissements de Douala");
        for (City arrondissement : douala) {
            assertEquals("littoral", arrondissement.regionSlug());
            assertEquals(4.05, arrondissement.latitude(), 0.12);
            assertEquals(9.73, arrondissement.longitude(), 0.12);
        }

        List<City> yaounde = cities().stream().filter(c -> c.slug().startsWith("yaounde-")).toList();
        assertEquals(7, yaounde.size(), "les sept arrondissements de Yaoundé");
        for (City arrondissement : yaounde) {
            assertEquals("centre", arrondissement.regionSlug());
            assertEquals(3.86, arrondissement.latitude(), 0.12);
            assertEquals(11.50, arrondissement.longitude(), 0.12);
        }
    }

    @Test
    @DisplayName("Le découpage est complet : les 360 arrondissements du pays, à peu près")
    void theSeedCoversTheWholeCountry() {
        List<City> all = cities();
        // Le Cameroun compte 360 arrondissements. On ne fige pas le compte exact
        // — un découpage évolue — mais une liste tronquée doit se voir.
        assertTrue(all.size() >= 300, "référentiel incomplet : " + all.size() + " communes");
        assertTrue(all.size() <= 400, "référentiel suspect : " + all.size() + " communes");
    }

    @Test
    @DisplayName("La migration est rejouable : rien n'est écrasé sur une base déjà amorcée")
    void theMigrationIsIdempotent() {
        assertTrue(SQL.contains("ON CONFLICT (slug) DO NOTHING"),
                "les régions doivent ignorer un slug déjà présent");
        assertTrue(SQL.contains("ON CONFLICT (region_id, slug) DO NOTHING"),
                "les villes doivent ignorer un couple déjà présent");
        // Aucune suppression, aucune réécriture de nom : une base en production
        // garde ses propres lignes.
        assertFalse(SQL.toUpperCase().contains("DELETE FROM"), "aucune suppression");
        assertFalse(SQL.toUpperCase().contains("TRUNCATE"), "aucune troncature");
    }

    @Test
    @DisplayName("Les régions sont actives : sinon le mobile les filtre et la liste reste vide")
    void seededRowsAreActive() {
        // `(regions.data ?? []).filter((region) => region.active)` cote mobile.
        assertTrue(SQL.contains("active) VALUES"), "la colonne active est renseignée");
        assertFalse(SQL.contains("FALSE"), "aucune ligne amorcée inactive");
        assertTrue(SQL.contains("'CM', TRUE"), "les régions sont actives et camerounaises");
    }
}
