package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * En {@code live}, un deploiement sans cle ne doit pas demarrer.
 *
 * <p>Avant X7, {@code payment.aggregator.*} valait la chaine vide par defaut et
 * rien ne le verifiait : le service demarrait, et chaque paiement echouait une
 * fois la personne engagee dans le parcours.</p>
 */
class AggregatorModeGuardTest {

    /** Une configuration complete, que chaque test degrade a sa facon. */
    private HrSkillsPayProperties complete() {
        HrSkillsPayProperties properties = new HrSkillsPayProperties();
        properties.setMode("live");
        properties.setBaseUrl("https://agregateur.example.com");
        properties.setKeyA("hrsk_pk_live_valeur-de-test-a");
        properties.setKeyB("hrsk_sk_live_valeur-de-test-b");
        properties.setWebhookSecret("valeur-de-test-secret");
        return properties;
    }

    private void start(HrSkillsPayProperties properties) {
        new AggregatorModeGuard(properties).afterSingletonsInstantiated();
    }

    @Test
    void sandboxIsTheDefaultAndAsksForNothing() {
        HrSkillsPayProperties bare = new HrSkillsPayProperties();

        assertEquals("sandbox", bare.getMode());
        assertFalse(bare.isLive());
        // Aucune cle, et le demarrage passe : c'est tout l'interet du bac a
        // sable, et c'est la configuration de base du depot.
        assertDoesNotThrow(() -> start(bare));
    }

    @Test
    void liveWithEverythingStarts() {
        assertDoesNotThrow(() -> start(complete()));
    }

    @Test
    void liveNamesEveryMissingVariableAtOnce() {
        HrSkillsPayProperties properties = new HrSkillsPayProperties();
        properties.setMode("live");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));

        // Les quatre d'un coup : corriger une variable pour decouvrir la
        // suivante au redemarrage suivant serait intenable.
        String message = failure.getMessage();
        assertTrue(message.contains("PAYMENT_AGGREGATOR_BASE_URL"), message);
        assertTrue(message.contains("PAYMENT_AGGREGATOR_KEY_A"), message);
        assertTrue(message.contains("PAYMENT_AGGREGATOR_KEY_B"), message);
        assertTrue(message.contains("PAYMENT_AGGREGATOR_WEBHOOK_SECRET"), message);
    }

    @Test
    void liveRefusesAnAddressInClear() {
        HrSkillsPayProperties properties = complete();
        properties.setBaseUrl("http://agregateur.example.com");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));

        // Les cles voyagent dans l'en-tete Authorization de chaque appel.
        assertTrue(failure.getMessage().contains("PAYMENT_AGGREGATOR_BASE_URL_INSECURE"),
                failure.getMessage());
    }

    @Test
    void liveRefusesAnAddressWithoutHost() {
        HrSkillsPayProperties properties = complete();
        properties.setBaseUrl("https://");

        assertThrows(IllegalStateException.class, () -> start(properties));
    }

    @Test
    void noMessageEverCarriesAKey() {
        HrSkillsPayProperties properties = complete();
        properties.setBaseUrl("http://agregateur.example.com");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));

        String message = failure.getMessage();
        assertFalse(message.contains("valeur-de-test-a"), message);
        assertFalse(message.contains("hrsk_pk_live_valeur-de-test-a"), message);
        assertFalse(message.contains("valeur-de-test-b"), message);
        assertFalse(message.contains("hrsk_sk_live_valeur-de-test-b"), message);
        assertFalse(message.contains("valeur-de-test-secret"), message);
    }

    @Test
    void liveRefusesTestKeys() {
        // Le bac a sable et la production partagent la meme URL (documentation
        // §2) : rien dans l'adresse ne trahit l'erreur. Un deploiement de
        // production avec des cles de test encaisserait des paiements fictifs
        // tout en delivrant de vrais billets.
        HrSkillsPayProperties properties = complete();
        properties.setKeyA("hrsk_pk_test_valeur-de-test-a");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));
        assertTrue(failure.getMessage().contains("PAYMENT_AGGREGATOR_TEST_KEYS_IN_LIVE"),
                failure.getMessage());
        assertTrue(failure.getMessage().contains("PAYMENT_AGGREGATOR_KEY_A"), failure.getMessage());
    }

    @Test
    void liveRefusesATestSecret() {
        HrSkillsPayProperties properties = complete();
        properties.setKeyB("hrsk_sk_test_valeur-de-test-b");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));
        assertTrue(failure.getMessage().contains("PAYMENT_AGGREGATOR_KEY_B"), failure.getMessage());
    }

    @Test
    void theRefusalNamesNoKeyValue() {
        HrSkillsPayProperties properties = complete();
        properties.setKeyA("hrsk_pk_test_un-secret-qui-ne-doit-pas-fuiter");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> start(properties));
        // Le prefixe attendu peut apparaitre -- c'est une constante publique --
        // mais jamais la valeur configuree.
        assertFalse(failure.getMessage().contains("un-secret-qui-ne-doit-pas-fuiter"),
                failure.getMessage());
    }

    @Test
    void sandboxAcceptsLiveKeysButDoesNotRefuseToStart() {
        // Une recette peut legitimement viser la production : on avertit, on ne
        // bloque pas.
        HrSkillsPayProperties properties = complete();
        properties.setMode("sandbox");

        assertDoesNotThrow(() -> start(properties));
    }

    @Test
    void anyOtherModeIsTreatedAsASandbox() {
        // Une faute de frappe ne doit jamais ouvrir le mode reel par accident.
        for (String mode : new String[] { "LIVE ", "production", "prod", "", "sandbox" }) {
            HrSkillsPayProperties properties = new HrSkillsPayProperties();
            properties.setMode(mode);
            if ("LIVE ".equals(mode)) {
                // `live` insensible a la casse et aux espaces : celui-la compte.
                assertTrue(properties.isLive(), mode);
            } else {
                assertFalse(properties.isLive(), mode);
                assertDoesNotThrow(() -> start(properties));
            }
        }
    }
}
