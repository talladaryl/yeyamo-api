package com.yeyamo_mobile.api.place_service.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T2-B 2.1. Le type d'un lieu est DEDUIT de sa categorie.
 *
 * <p><strong>Le defaut corrige.</strong> Les formulaires demandaient deux fois la
 * meme chose : une « Categorie » prise dans le referentiel, puis un « Type de
 * lieu » pris dans une liste ecrite en dur dans l'ecran. Dans le parcours
 * partenaire, ce second champ etait OBLIGATOIRE et n'etait envoye nulle part --
 * {@code add-place-step4} ne le transmet pas. On bloquait donc la personne sur
 * un choix sans effet.</p>
 *
 * <p><strong>Ce test echouait avant la correction</strong> : la table de
 * correspondance n'existait pas.</p>
 */
class PlaceTypesTest {

    @Test
    @DisplayName("les six catégories de référence ont chacune leur type")
    void theSixReferenceCategoriesEachHaveTheirType() {
        // Les slugs de la migration V9, qui sont la seule source du référentiel.
        assertEquals(PlaceTypes.ACCOMMODATION, PlaceTypes.fromCategory("hotel"));
        assertEquals(PlaceTypes.RESTAURANT, PlaceTypes.fromCategory("restaurant"));
        assertEquals(PlaceTypes.CULTURAL_SITE, PlaceTypes.fromCategory("culture"));
        assertEquals(PlaceTypes.VENUE, PlaceTypes.fromCategory("loisir"));
        assertEquals(PlaceTypes.SHOP, PlaceTypes.fromCategory("commerce"));
        assertEquals(PlaceTypes.NATURAL_SITE, PlaceTypes.fromCategory("nature"));
    }

    @Test
    @DisplayName("le libellé affiché fonctionne aussi, accents et casse compris")
    void theDisplayedLabelAlsoWorks() {
        // Une suggestion porte la catégorie en TEXTE LIBRE : c'est ce que
        // l'auteur a tapé, pas un identifiant.
        assertEquals(PlaceTypes.ACCOMMODATION, PlaceTypes.fromCategory("Hébergement"));
        assertEquals(PlaceTypes.ACCOMMODATION, PlaceTypes.fromCategory("HEBERGEMENT"));
        assertEquals(PlaceTypes.CULTURAL_SITE, PlaceTypes.fromCategory("  Musée  "));
        assertEquals(PlaceTypes.NATURAL_SITE, PlaceTypes.fromCategory("Parc"));
        assertEquals(PlaceTypes.RESTAURANT, PlaceTypes.fromCategory("Restaurant"));
    }

    @Test
    @DisplayName("une catégorie inconnue ne produit jamais un type inventé")
    void anUnknownCategoryNeverProducesAnInventedType() {
        assertNull(PlaceTypes.fromCategory("salon de coiffure"));
        assertNull(PlaceTypes.fromCategory(""));
        assertNull(PlaceTypes.fromCategory("   "));
        assertNull(PlaceTypes.fromCategory(null));
    }

    @Test
    @DisplayName("la catégorie l'emporte sur le type encore envoyé par un ancien client")
    void theCategoryWinsOverALegacyClientType() {
        assertEquals(PlaceTypes.RESTAURANT, PlaceTypes.resolve("restaurant", "Jardin"),
                "c'est la catégorie que la personne a choisie dans le référentiel");
    }

    @Test
    @DisplayName("faute de catégorie connue, le type fourni est conservé")
    void withoutAKnownCategoryTheProvidedTypeIsKept() {
        assertEquals("Jardin partagé", PlaceTypes.resolve("salon de coiffure", "Jardin partagé"));
        assertEquals("Jardin partagé", PlaceTypes.resolve(null, "  Jardin partagé  "));
    }

    @Test
    @DisplayName("ni catégorie ni type : rien, et surtout pas une valeur par défaut")
    void neitherCategoryNorTypeGivesNothing() {
        assertNull(PlaceTypes.resolve(null, null));
        assertNull(PlaceTypes.resolve("", "   "));
    }
}
