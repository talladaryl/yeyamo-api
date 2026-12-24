package com.yeyamo_mobile.api.place_service.domain;

import java.util.Locale;
import java.util.Map;

/**
 * Le type d'un lieu, DEDUIT de sa categorie (T2-B 2.1).
 *
 * <p><strong>Le defaut corrige.</strong> Les formulaires demandaient DEUX fois la
 * meme chose : une « Categorie » prise dans le referentiel, puis un « Type de
 * lieu » pris dans une liste ecrite en dur dans l'ecran -- Hebergement,
 * Restaurant, Site culturel, Espace evenementiel, Commerce, Site naturel. Le
 * second etait meme OBLIGATOIRE dans le parcours partenaire, et n'etait envoye
 * nulle part : l'etape 4 ne le transmet pas. On faisait donc choisir deux fois,
 * dont une pour rien.</p>
 *
 * <p>Une seule table de correspondance, ici, et un seul endroit a corriger quand
 * une categorie est ajoutee. Les categories de reference sont celles de la
 * migration V9 : {@code hotel}, {@code restaurant}, {@code culture},
 * {@code loisir}, {@code commerce}, {@code nature}.</p>
 *
 * <p>La correspondance accepte le {@code slug} comme le libelle, en ignorant la
 * casse et les accents, parce qu'une suggestion porte la categorie en TEXTE
 * LIBRE : c'est ce que l'auteur a tape, pas un identifiant.</p>
 *
 * <p>Une categorie inconnue rend {@code null}, et non une valeur inventee :
 * {@code place_type} est nullable, et mieux vaut rien qu'un type faux.</p>
 */
public final class PlaceTypes {
    private PlaceTypes() {}

    /** Les types affiches, tels que l'application les montrait. */
    public static final String ACCOMMODATION = "Hébergement";
    public static final String RESTAURANT = "Restaurant";
    public static final String CULTURAL_SITE = "Site culturel";
    public static final String VENUE = "Espace événementiel";
    public static final String SHOP = "Commerce";
    public static final String NATURAL_SITE = "Site naturel";

    private static final Map<String, String> BY_CATEGORY = Map.ofEntries(
            // Les six categories de reference (V9), par slug.
            Map.entry("hotel", ACCOMMODATION),
            Map.entry("restaurant", RESTAURANT),
            Map.entry("culture", CULTURAL_SITE),
            Map.entry("loisir", VENUE),
            Map.entry("commerce", SHOP),
            Map.entry("nature", NATURAL_SITE),
            // Les memes, par libelle normalise : une suggestion porte du texte libre.
            Map.entry("hebergement", ACCOMMODATION),
            Map.entry("auberge", ACCOMMODATION),
            Map.entry("site culturel", CULTURAL_SITE),
            Map.entry("musee", CULTURAL_SITE),
            Map.entry("loisirs", VENUE),
            Map.entry("espace evenementiel", VENUE),
            Map.entry("boutique", SHOP),
            Map.entry("site naturel", NATURAL_SITE),
            Map.entry("parc", NATURAL_SITE));

    /**
     * Le type correspondant a cette categorie, ou {@code null} si elle est
     * inconnue.
     */
    public static String fromCategory(String category) {
        String key = normalize(category);
        if (key == null) return null;
        return BY_CATEGORY.get(key);
    }

    /**
     * Le type a enregistrer : celui qui est deduit de la categorie, et a defaut
     * celui que l'appelant a fourni.
     *
     * <p>La categorie l'emporte : c'est elle que la personne a reellement
     * choisie dans le referentiel. Le type fourni n'est conserve que pour les
     * clients anciens, qui l'envoient encore.</p>
     */
    public static String resolve(String category, String providedType) {
        String deduced = fromCategory(category);
        if (deduced != null) return deduced;
        String provided = providedType == null ? null : providedType.trim();
        return provided == null || provided.isEmpty() ? null : provided;
    }

    /** Minuscules, sans accent, espaces reduits. */
    private static String normalize(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        String folded = java.text.Normalizer.normalize(trimmed, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        return folded;
    }
}
