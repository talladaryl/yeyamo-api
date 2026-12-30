package com.yeyamo_mobile.api.ticket_service.infrastructure.crypto;

/*
 * Ce test vit dans le paquet de la classe eprouvee, et non a la racine : il lit
 * `isProduction`, qui est de portee PAQUET. Elargir sa visibilite pour les
 * besoins d'un test reviendrait a relacher la production pour arranger le test.
 */

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketQrCredentialRepository;

/**
 * F3.3 - En production, une cle de signature absente ARRETE le demarrage.
 *
 * <p><strong>Ce que la lecture de F0 a montre.</strong> Les proprietes
 * {@code yeyamo.tickets.qr.private-key-base64} et sa jumelle n'etaient declarees
 * NULLE PART -- aucun {@code ticket-service.properties} n'existe dans
 * {@code cloud-conf-yeyamo} -- et la forme simple {@code ${...:}} ne retombe pas
 * sur une variable d'environnement du meme nom. Les variables
 * {@code TICKET_QR_*}, pourtant transmises au conteneur, ne se liaient donc a
 * rien.</p>
 *
 * <p><strong>La consequence.</strong> Les cles etant vides, le service generait
 * une paire RSA NEUVE a chaque demarrage. Un billet emis avant un redemarrage
 * porte le {@code kid} de l'ancienne cle, qui n'existe plus : son QR devient
 * inverifiable, et la personne se presente a l'entree avec un billet paye que le
 * scan refuse.</p>
 *
 * <p>Ce test fixe les deux moities de la correction : la liaison imbriquee, et
 * l'echec en production. {@code TicketQrSurvivesRestartTest} couvre l'autre
 * moitie -- qu'un QR emis avant un redemarrage reste valide apres.</p>
 */
class TicketQrKeyMissingFailsFastInProdTest {

    private static final SpringTicketQrCredentialRepository NO_REPOSITORY = null;

    /** Le point du test : en production, pas de cle, pas de demarrage. */
    @Test
    @DisplayName("En production, une cle absente arrete le demarrage")
    void amissingKeyStopsStartupInProduction() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", "", "", "prod"));

        // Le message nomme les VARIABLES, et dit pourquoi.
        assertTrue(refused.getMessage().contains("TICKET_QR_PRIVATE_KEY_BASE64"), refused.getMessage());
        assertTrue(refused.getMessage().contains("TICKET_QR_PUBLIC_KEY_BASE64"), refused.getMessage());
        assertTrue(refused.getMessage().contains("inverifiables"), refused.getMessage());
    }

    /** « production » est accepte aussi : une variante de nom ne relache pas la regle. */
    @Test
    @DisplayName("Le profil « production » est traité comme « prod »")
    void thelongProfileNameCountsToo() {
        assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", "", "", "production"));
        // Et la casse n'y change rien.
        assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", "", "", "PROD"));
        // Un profil de production au milieu d'une liste compte aussi.
        assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", "", "", "metrics,prod,tracing"));
    }

    /**
     * Une seule des deux cles ne suffit pas.
     *
     * <p>Signer demande la privee, verifier demande la publique : il faut les deux,
     * et une configuration a moitie faite est aussi dangereuse qu'une absente.</p>
     */
    @Test
    @DisplayName("Une seule des deux clés ne suffit pas en production")
    void halfAconfigurationIsRefusedToo() {
        KeyPair pair = generate();
        String privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", privateKey, "", "prod"));
        assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", "", publicKey, "prod"));
    }

    /** Hors production, la generation reste permise : un poste de dev n'a pas de cle. */
    @Test
    @DisplayName("Hors production, une clé absente laisse générer")
    void outsideProductionGenerationIsStillAllowed() {
        assertNotNull(new QrTokenService(NO_REPOSITORY, 30, "", "", "", ""));
        assertNotNull(new QrTokenService(NO_REPOSITORY, 30, "", "", "", "test"));
        assertNotNull(new QrTokenService(NO_REPOSITORY, 30, "", "", "", "dev,metrics"));
    }

    /** Une vraie paire de cles demarre, meme en production. */
    @Test
    @DisplayName("Une vraie paire de clés démarre en production")
    void arealKeyPairStartsInProduction() {
        KeyPair pair = generate();

        assertNotNull(new QrTokenService(NO_REPOSITORY, 30, "billetterie-2027",
                Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),
                Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()),
                "prod"));
    }

    /**
     * Une cle PRESENTE mais abimee arrete aussi le demarrage.
     *
     * <p>Et son message ne doit pas contenir la valeur : une cle privee ne se
     * journalise jamais, meme invalide -- une valeur abimee peut encore contenir
     * la vraie, tronquee.</p>
     */
    @Test
    @DisplayName("Une clé invalide arrête le démarrage, sans jamais l'afficher")
    void aninvalidKeyStopsStartupWithoutPrintingIt() {
        String garbage = "Q2VjaSBuJ2VzdCBwYXMgdW5lIGNsZQ==";

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new QrTokenService(NO_REPOSITORY, 30, "", garbage, garbage, "prod"));

        assertTrue(refused.getMessage().contains("TICKET_QR_PRIVATE_KEY_BASE64"), refused.getMessage());
        assertFalse(refused.getMessage().contains(garbage), "le message ne doit jamais porter la cle");
    }

    /**
     * La LIAISON elle-meme, lue dans la source.
     *
     * <p>C'est la moitie de la correction qu'aucun test de comportement ne peut
     * voir : {@code @Value} est resolu par Spring, pas par le constructeur. Sans
     * le substituant imbrique, les variables {@code TICKET_QR_*} resteraient sans
     * effet et la generation repartirait -- en silence, hors production.</p>
     */
    @Test
    @DisplayName("Les variables TICKET_QR_* sont bien liées, par substituant imbriqué")
    void thetickerQrVariablesAreActuallyBound() throws IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "ticket_service",
                "infrastructure", "crypto", "QrTokenService.java");
        String body = Files.readString(source, StandardCharsets.UTF_8);

        assertTrue(body.contains("${yeyamo.tickets.qr.private-key-base64:${TICKET_QR_PRIVATE_KEY_BASE64:}}"),
                "la cle privee ne retombe pas sur sa variable d'environnement");
        assertTrue(body.contains("${yeyamo.tickets.qr.public-key-base64:${TICKET_QR_PUBLIC_KEY_BASE64:}}"),
                "la cle publique non plus");
        assertTrue(body.contains("${yeyamo.tickets.qr.key-id:${TICKET_QR_KEY_ID:}}"),
                "l'identifiant de cle non plus");
        // La forme SIMPLE, qui ne se liait a rien, ne doit pas revenir.
        assertFalse(body.contains("${yeyamo.tickets.qr.private-key-base64:}"),
                "la forme sans repli est revenue");
    }

    /**
     * La pile heritee ne cree plus rien en production.
     *
     * <p>{@code QrSigningKeyManager} generait une paire RSA 2048 a chaque
     * demarrage pour n'etre injecte nulle part : la pile qui l'utilise est
     * entierement derriere {@code @Profile("legacy-ticket-api")}, qui n'est active
     * nulle part.</p>
     */
    @Test
    @DisplayName("La pile héritée est entièrement derrière son profil")
    void thelegacyStackIsFullyProfiled() throws IOException {
        for (String relative : new String[] {
                "infrastructure/security/QrTokenService.java",
                "infrastructure/security/QrSigningKeyManager.java",
        }) {
            Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "ticket_service")
                    .resolve(relative);
            String body = Files.readString(source, StandardCharsets.UTF_8);
            assertTrue(body.contains("Profile(\"legacy-ticket-api\")"),
                    relative + " n'est pas conditionne au profil herite");
        }
    }

    /** Les noms de profil, sans passer par un contexte Spring. */
    @Test
    @DisplayName("isProduction lit la liste de profils comme Spring la rend")
    void isproductionReadsTheProfileList() {
        assertTrue(QrTokenService.isProduction("prod"));
        assertTrue(QrTokenService.isProduction(" prod "));
        assertTrue(QrTokenService.isProduction("a,prod,b"));
        assertFalse(QrTokenService.isProduction(""));
        assertFalse(QrTokenService.isProduction(null));
        assertFalse(QrTokenService.isProduction("test"));
        // « preproduction » n'est PAS la production : la comparaison est exacte.
        assertFalse(QrTokenService.isProduction("preproduction"));
        assertEquals(false, QrTokenService.isProduction("prod-like"));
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
