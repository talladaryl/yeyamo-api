package com.yeyamo_mobile.api.payment_service.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** La normalisation du numero Mobile Money, et son masquage en journal. */
class MobileMoneyPhoneNumberTest {

    @Test
    void everyCommonFormGivesTheSameNumber() {
        String[] forms = {
            "691234567",
            "0691234567",
            "237691234567",
            "+237691234567",
            "+237 69 12 34 56 7",
            "237-691-234-567",
            "00237691234567",
            " 691 234 567 ",
        };
        for (String form : forms) {
            assertEquals("237691234567", MobileMoneyPhoneNumber.normalize("CM", form),
                    "forme refusee : " + form);
        }
    }

    @Test
    void aNumberThatDoesNotStartWithSixIsRefused() {
        // Les mobiles camerounais commencent par 6. Un fixe ou une faute de
        // frappe ne doit pas partir chez l'agregateur.
        for (String refused : new String[] { "791234567", "291234567", "591234567" }) {
            PaymentException failure = assertThrows(PaymentException.class,
                    () -> MobileMoneyPhoneNumber.normalize("CM", refused));
            assertEquals("PAYMENT_PHONE_INVALID", failure.getCode());
        }
    }

    @Test
    void theWrongLengthIsRefused() {
        for (String refused : new String[] { "69123456", "6912345678", "6", "" }) {
            assertThrows(PaymentException.class, () -> MobileMoneyPhoneNumber.normalize("CM", refused));
        }
    }

    @Test
    void nothingAtAllIsRefused() {
        PaymentException failure = assertThrows(PaymentException.class,
                () -> MobileMoneyPhoneNumber.normalize("CM", null));
        assertEquals("PAYMENT_PHONE_INVALID", failure.getCode());
    }

    @Test
    void lettersAreRefusedRatherThanStripped() {
        // « 69123456A » perdrait sa lettre et donnerait huit chiffres : refuse
        // par la longueur, pas accepte par accident.
        assertThrows(PaymentException.class, () -> MobileMoneyPhoneNumber.normalize("CM", "69123456A"));
    }

    @Test
    void theOperatorIsNeverGuessedFromThePrefix() {
        // Deux prefixes attribues a des operateurs differents donnent le meme
        // traitement : c'est la personne qui choisit son operateur.
        assertEquals("237651234567", MobileMoneyPhoneNumber.normalize("CM", "651234567"));
        assertEquals("237691234567", MobileMoneyPhoneNumber.normalize("CM", "691234567"));
    }

    @Test
    void anotherCountryKeepsItsOwnShape() {
        // La regle stricte ne vaut que pour le Cameroun. La Cote d'Ivoire est
        // declaree par le deploiement et exercee par HrSkillsPayIntegrationTest :
        // lui imposer « neuf chiffres commencant par 6 » la casserait.
        assertEquals("2250700000000", MobileMoneyPhoneNumber.normalize("CI", "+225 07 00 00 00 00"));
        assertEquals("2250700000000", MobileMoneyPhoneNumber.normalize("CI", "002250700000000"));
    }

    @Test
    void anUnusableLengthIsStillRefusedElsewhere() {
        assertThrows(PaymentException.class, () -> MobileMoneyPhoneNumber.normalize("CI", "123"));
        assertThrows(PaymentException.class,
                () -> MobileMoneyPhoneNumber.normalize("CI", "1234567890123456789"));
    }

    @Test
    void theMaskKeepsOnlyTheLastTwoDigits() {
        String masked = MobileMoneyPhoneNumber.mask("237691234512");
        assertEquals("6XX XX XX 12", masked);
        // Rien du milieu ne doit survivre.
        assertFalse(masked.contains("9123"));
        assertFalse(masked.contains("237"));
    }

    @Test
    void theMaskSurvivesUnusableInput() {
        assertEquals("[ABSENT]", MobileMoneyPhoneNumber.mask(null));
        assertEquals("[ABSENT]", MobileMoneyPhoneNumber.mask("   "));
        assertEquals("[INVALIDE]", MobileMoneyPhoneNumber.mask("12"));
    }
}
