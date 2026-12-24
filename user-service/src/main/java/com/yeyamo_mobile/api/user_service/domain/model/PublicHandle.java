package com.yeyamo_mobile.api.user_service.domain.model;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/**
 * L'identifiant public d'un compte : « @nom-du-partenaire » (T2-D 1.2).
 *
 * <p><strong>Ce qui n'existait pas.</strong> Aucun identifiant public ne vivait
 * cote serveur : ni {@code user-service} ni {@code auth-service} n'en portaient
 * de colonne. Le « @… » affiche etait calcule SUR LE TELEPHONE --
 * {@code auth.service.ts:22-25} abaissait le nom d'affichage et remplacait les
 * caracteres non alphanumeriques par des tirets bas, avec le repli litteral
 * {@code 'Explorateur'}. D'ou « @explorateur ». Un identifiant calcule localement
 * ne peut etre ni unique, ni stable, ni servir de lien : deux comptes du meme nom
 * obtenaient le meme, et un changement de nom en changeait silencieusement.</p>
 *
 * <p>Cette classe ne fait QUE transformer un nom en identifiant candidat. Elle ne
 * connait ni la base, ni les collisions : c'est
 * {@code PublicHandleService} qui ajoute un suffixe numerique quand le candidat
 * est deja pris. Separation voulue -- la regle d'ecriture se teste sans base.</p>
 */
public final class PublicHandle {

    /** Les bornes, identiques cote serveur et cote application. */
    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 30;

    /**
     * Les mots qu'aucun compte ne peut porter.
     *
     * <p>Deux familles : ceux qui feraient passer un compte pour un service de
     * YeYamo ({@code admin}, {@code support}, {@code yeyamo}…), et ceux qui
     * designent un TYPE de compte ({@code partenaire}, {@code explorateur}) --
     * c'est precisement « @explorateur » que T2-D retire, il ne doit pas pouvoir
     * revenir par la saisie de quelqu'un.</p>
     */
    private static final Set<String> RESERVED = Set.of(
            "admin", "administrateur", "administrator", "root", "support", "aide", "help",
            "yeyamo", "yeyamoapp", "officiel", "official", "staff", "equipe", "team",
            "partenaire", "partner", "explorateur", "explorer", "moderateur", "moderator",
            "api", "www", "null", "undefined", "me", "moi", "compte", "account");

    private PublicHandle() {}

    /**
     * L'identifiant candidat derive d'un nom, ou {@code null} s'il n'en sort rien.
     *
     * <p>Minuscules, sans accent, apostrophes SUPPRIMEES -- « Chez Mama N'Go »
     * donne « chez-mama-ngo » --, lettres et chiffres conserves, tout le reste
     * devenu tiret ; les tirets en double sont reduits, ceux des extremites
     * retires. Au-dela de {@link #MAX_LENGTH} le nom est coupe, puis un tiret
     * final eventuel est retire -- couper « cafe-du-port-de-douala » ne doit pas
     * laisser « cafe-du-port-de-doual- ».</p>
     *
     * <p>Rend {@code null}, et non une valeur de repli, dans trois cas : nom vide,
     * resultat trop court, mot reserve. L'appelant decide alors quoi faire --
     * {@code PublicHandleService} y repond par un identifiant neutre fonde sur
     * l'identifiant interne, jamais par « explorateur ».</p>
     */
    public static String from(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String withoutAccents = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        String slug = withoutAccents.toLowerCase(Locale.ROOT)
                // L'apostrophe DISPARAIT au lieu de separer : « Chez Mama N'Go »
                // donne « chez-mama-ngo » et non « chez-mama-n-go », « L'Oasis »
                // donne « loasis » et non « l-oasis ». Les noms commerciaux
                // camerounais en contiennent souvent, et couper dessus produit des
                // identifiants qu'on ne reconnait plus.
                .replaceAll("['\u2019`]", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() > MAX_LENGTH) {
            slug = slug.substring(0, MAX_LENGTH).replaceAll("-+$", "");
        }
        if (slug.length() < MIN_LENGTH || RESERVED.contains(slug)) {
            return null;
        }
        return slug;
    }

    /**
     * Le candidat avec son suffixe de desambiguisation : {@code cafe-du-port-2}.
     *
     * <p>Le suffixe est ajoute APRES avoir fait de la place, pour que le resultat
     * tienne dans {@link #MAX_LENGTH} : un identifiant tronque puis suffixe reste
     * un identifiant valide, un identifiant suffixe puis tronque perdrait son
     * suffixe et retomberait en collision.</p>
     */
    public static String withSuffix(String base, int attempt) {
        String suffix = "-" + attempt;
        int room = MAX_LENGTH - suffix.length();
        String trimmed = base.length() > room ? base.substring(0, room).replaceAll("-+$", "") : base;
        return trimmed + suffix;
    }

    /** Vrai si la chaine est un identifiant public acceptable, telle quelle. */
    public static boolean isValid(String handle) {
        return handle != null
                && handle.length() >= MIN_LENGTH
                && handle.length() <= MAX_LENGTH
                && handle.matches("[a-z0-9]+(-[a-z0-9]+)*")
                && !RESERVED.contains(handle);
    }

    /** Vrai si ce mot est reserve : expose pour que les tests le verifient. */
    public static boolean isReserved(String candidate) {
        return candidate != null && RESERVED.contains(candidate.toLowerCase(Locale.ROOT));
    }
}
