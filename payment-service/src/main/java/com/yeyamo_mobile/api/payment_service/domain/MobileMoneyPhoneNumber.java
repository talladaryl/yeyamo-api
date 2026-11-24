package com.yeyamo_mobile.api.payment_service.domain;

import java.util.regex.Pattern;

/**
 * Le numero Mobile Money, normalise au format attendu par l'agregateur.
 *
 * <p>Sortie : l'indicatif pays sans {@code +}, suivi du numero national. Pour
 * le Cameroun, cela donne {@code 2376XXXXXXXX} — la forme que
 * {@code HrSkillsPayClient} envoie dans {@code phone_number}.</p>
 *
 * <p><strong>La regle stricte ne vaut que pour le Cameroun</strong>, seul pays
 * ouvert en V1 : neuf chiffres commencant par 6. Les autres pays passent par
 * une verification de forme generale (E.164 sans le {@code +}), parce que le
 * deploiement en declare d'autres — {@code payment.aggregator.cash-in-capabilities}
 * est une carte par pays, et {@code HrSkillsPayIntegrationTest} exerce la Cote
 * d'Ivoire. Imposer la forme camerounaise partout les casserait.</p>
 *
 * <p><strong>Aucune deduction de l'operateur par le prefixe.</strong> Les
 * plages changent, les portabilites existent, et se tromper d'operateur fait
 * echouer le paiement chez l'agregateur sans explication utile. C'est la
 * personne qui choisit son operateur a l'ecran ; ce code ne valide que la
 * forme du numero.</p>
 */
public final class MobileMoneyPhoneNumber {

    /** Le Cameroun, seul pays a regle stricte en V1. */
    public static final String CAMEROON_CODE = "CM";
    private static final String CAMEROON_DIALLING = "237";

    /** Neuf chiffres commencant par 6 : la forme des mobiles camerounais. */
    private static final Pattern CAMEROON_NATIONAL = Pattern.compile("6\\d{8}");

    /** Forme generale acceptee ailleurs : 8 a 15 chiffres, indicatif compris. */
    private static final Pattern INTERNATIONAL = Pattern.compile("\\d{8,15}");

    private MobileMoneyPhoneNumber() {
    }

    /**
     * Normalise un numero saisi, sous n'importe quelle forme courante.
     *
     * <p>Pour le Cameroun, accepte {@code 691234567}, {@code 0691234567},
     * {@code 237691234567}, {@code +237 69 12 34 56 7}, avec espaces, points ou
     * tirets, et rejette tout le reste.</p>
     *
     * @param countryCode le code pays a deux lettres de la commande de paiement
     * @param raw le numero tel qu'il a ete saisi ou transmis
     * @return le numero sans separateur ni {@code +}
     * @throws PaymentException {@code PAYMENT_PHONE_INVALID} si la forme ne
     *         correspond pas
     */
    public static String normalize(String countryCode, String raw) {
        if (raw == null || raw.isBlank()) throw invalid();

        // Tout ce qui n'est pas un chiffre disparait : espaces, points, tirets,
        // parentheses, et le `+` de l'indicatif international.
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) throw invalid();

        if (isCameroon(countryCode)) return normalizeCameroon(digits);

        // Le prefixe international compose, que certains telephones ajoutent.
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (!INTERNATIONAL.matcher(digits).matches()) throw invalid();
        return digits;
    }

    /** Le Cameroun en V1 : l'indicatif puis neuf chiffres commencant par 6. */
    private static String normalizeCameroon(String digits) {
        String national = digits;
        if (national.startsWith("00" + CAMEROON_DIALLING)) {
            national = national.substring(2 + CAMEROON_DIALLING.length());
        } else if (national.startsWith(CAMEROON_DIALLING)) {
            national = national.substring(CAMEROON_DIALLING.length());
        }
        // Le zero national, que certains composent par habitude.
        if (national.length() == 10 && national.startsWith("0")) {
            national = national.substring(1);
        }
        if (!CAMEROON_NATIONAL.matcher(national).matches()) throw invalid();
        return CAMEROON_DIALLING + national;
    }

    private static boolean isCameroon(String countryCode) {
        return countryCode != null && CAMEROON_CODE.equalsIgnoreCase(countryCode.trim());
    }

    /**
     * Le numero tel qu'on peut l'ecrire dans un journal : {@code 6XX XX XX 12}.
     *
     * <p>Les deux derniers chiffres suffisent a reconcilier avec un ticket de
     * support ; le reste est masque. <strong>Jamais de numero en clair dans les
     * journaux</strong>, quel que soit le pays.</p>
     */
    public static String mask(String raw) {
        if (raw == null || raw.isBlank()) return "[ABSENT]";
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() < 4) return "[INVALIDE]";
        // Le premier chiffre du numero national, puis les deux derniers. Le
        // reste -- indicatif compris -- ne sort pas.
        int nationalStart = Math.max(0, digits.length() - 9);
        return digits.charAt(nationalStart) + "XX XX XX " + digits.substring(digits.length() - 2);
    }

    private static PaymentException invalid() {
        return new PaymentException("PAYMENT_PHONE_INVALID",
                "Le numero Mobile Money n'est pas dans un format valide pour ce pays");
    }
}
