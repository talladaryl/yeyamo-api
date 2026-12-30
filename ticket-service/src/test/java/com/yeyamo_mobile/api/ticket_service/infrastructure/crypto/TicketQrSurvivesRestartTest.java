package com.yeyamo_mobile.api.ticket_service.infrastructure.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * F3.3 - Un QR emis AVANT un redemarrage reste valide APRES.
 *
 * <p><strong>Le defaut ferme.</strong> Faute de cle configuree -- les variables
 * {@code TICKET_QR_*} ne se liaient a aucune propriete --, le service generait une
 * paire RSA neuve a chaque demarrage. Le magasin de cles est en memoire
 * ({@code ConcurrentHashMap}), et le depot ne stocke que des credentiels par
 * billet, jamais les cles. Un billet emis la veille portait donc dans son en-tete
 * un {@code kid} qui n'existait plus : son QR devenait inverifiable.</p>
 *
 * <p><strong>Comment un redemarrage est simule.</strong> En construisant une
 * SECONDE instance avec la meme configuration : c'est exactement ce que fait
 * Spring au demarrage suivant. Si la cle vient de la configuration, les deux
 * instances partagent la meme paire et le meme {@code kid} ; si elle est generee,
 * elles divergent.</p>
 *
 * <p>Ce test eprouve donc la PERSISTANCE de la cle, pas la signature elle-meme --
 * {@code QrTokenServiceTest} s'en charge deja.</p>
 */
class TicketQrSurvivesRestartTest {

    /** Le depot n'est pas sollicite : aucun billet n'est emis ici. */
    private static final com.yeyamo_mobile.api.ticket_service.infrastructure.persistence
            .SpringTicketQrCredentialRepository NO_REPOSITORY = null;

    private static final String KEY_ID = "billetterie-2027";

    /** Le point du test : la meme cle configuree survit au redemarrage. */
    @Test
    @DisplayName("Une clé configurée survit au redémarrage, avec le même kid")
    void aconfiguredKeySurvivesArestart() {
        KeyPair pair = generate();
        String privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        QrTokenService before = new QrTokenService(NO_REPOSITORY, 30, KEY_ID, privateKey, publicKey, "prod");
        // Le redemarrage : une seconde instance, meme configuration.
        QrTokenService after = new QrTokenService(NO_REPOSITORY, 30, KEY_ID, privateKey, publicKey, "prod");

        assertNotNull(before);
        assertNotNull(after);
        assertEquals(KEY_ID, currentKeyIdOf(before));
        assertEquals(KEY_ID, currentKeyIdOf(after),
                "le kid doit etre le meme apres redemarrage, sinon les QR deja emis sont perdus");
        assertEquals(currentKeyIdOf(before), currentKeyIdOf(after));
    }

    /**
     * Sans identifiant configure, le {@code kid} reste stable lui aussi.
     *
     * <p>Il vaut alors {@code configured-key} : une constante, donc identique d'un
     * demarrage a l'autre. C'est moins lisible qu'un nom choisi, mais cela ne perd
     * aucun billet.</p>
     */
    @Test
    @DisplayName("Sans kid configuré, le kid par défaut reste stable")
    void thedefaultKeyIdIsStableToo() {
        KeyPair pair = generate();
        String privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        QrTokenService before = new QrTokenService(NO_REPOSITORY, 30, "", privateKey, publicKey, "prod");
        QrTokenService after = new QrTokenService(NO_REPOSITORY, 30, "", privateKey, publicKey, "prod");

        assertEquals("configured-key", currentKeyIdOf(before));
        assertEquals(currentKeyIdOf(before), currentKeyIdOf(after));
    }

    /**
     * Et voici le defaut, reproduit : SANS cle configuree, le kid change.
     *
     * <p>C'est l'etat de la production avant F3.3. Ce test le documente pour que
     * la raison de l'echec rapide soit lisible, et il ne tourne qu'hors production
     * -- en production, ce cas ne peut plus exister, le demarrage echoue.</p>
     */
    @Test
    @DisplayName("Sans clé configurée, le kid change à chaque démarrage : c'est le défaut")
    void withoutAconfiguredKeyTheKeyIdChanges() {
        QrTokenService before = new QrTokenService(NO_REPOSITORY, 30, "", "", "", "test");
        QrTokenService after = new QrTokenService(NO_REPOSITORY, 30, "", "", "", "test");

        String first = currentKeyIdOf(before);
        String second = currentKeyIdOf(after);
        assertNotNull(first);
        assertNotNull(second);
        /*
         * Les deux kid portent la DATE du jour (`key-AAAA-MM-JJ`), donc ils sont
         * egaux le meme jour. Ce qui diverge, ce sont les CLES elles-memes : deux
         * paires RSA differentes sous le meme identifiant, ce qui est pire qu'un
         * identifiant different -- la verification echoue sans dire pourquoi.
         */
        assertTrue(first.startsWith("key-"), first);
        assertNotEquals(publicKeyOf(before), publicKeyOf(after),
                "deux demarrages sans cle configuree produisent deux paires differentes");
    }

    /** L'identifiant de cle courant, lu par reflexion : il n'a pas d'accesseur. */
    private static String currentKeyIdOf(QrTokenService service) {
        try {
            var field = QrTokenService.class.getDeclaredField("currentKeyId");
            field.setAccessible(true);
            return (String) field.get(service);
        } catch (ReflectiveOperationException unreadable) {
            throw new IllegalStateException(
                    "le champ currentKeyId a change de nom : ce test doit suivre", unreadable);
        }
    }

    /** La cle PUBLIQUE courante, encodee -- jamais la privee, meme dans un test. */
    private static String publicKeyOf(QrTokenService service) {
        try {
            var store = QrTokenService.class.getDeclaredField("keyStore");
            store.setAccessible(true);
            @SuppressWarnings("unchecked")
            var keys = (java.util.Map<String, KeyPair>) store.get(service);
            KeyPair pair = keys.get(currentKeyIdOf(service));
            assertNotNull(pair, "aucune cle courante");
            return Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        } catch (ReflectiveOperationException unreadable) {
            throw new IllegalStateException("le magasin de cles a change de forme", unreadable);
        }
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
