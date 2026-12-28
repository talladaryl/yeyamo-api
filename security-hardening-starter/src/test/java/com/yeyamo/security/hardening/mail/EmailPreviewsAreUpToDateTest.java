package com.yeyamo.security.hardening.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AP 3.3 - l'apercu HTML statique de {@code deploy/design/emails/}.
 *
 * <p><strong>Pourquoi un test, et pas un fichier ecrit a la main.</strong> Un
 * apercu recopie a la main ment des le premier changement du gabarit, et il ment
 * en silence : personne ne rouvre un fichier d'apercu. Celui-ci est GENERE a
 * partir de {@link YeyamoEmail}, et ce test echoue si le fichier sur disque ne
 * correspond plus. L'apercu est donc toujours ce que la production envoie
 * vraiment.</p>
 *
 * <p><strong>Pour le regenerer</strong> apres un changement volontaire du
 * gabarit :</p>
 * <pre>mvn -pl security-hardening-starter test -Dtest=EmailPreviewsAreUpToDateTest -Dyeyamo.email.previews=write</pre>
 *
 * <p>Les trois aperçus couvrent les trois formes : un code a usage unique, un
 * courriel transactionnel, et le resume hebdomadaire. Les donnees sont
 * FICTIVES -- aucune adresse, aucun nom, aucun code reel n'entre dans un fichier
 * du depot.</p>
 */
class EmailPreviewsAreUpToDateTest {

    /** Le depot, vu depuis le repertoire du module. */
    private static final Path PREVIEWS = Path.of("..", "deploy", "design", "emails");

    private static Map<String, YeyamoEmail.Content> previews() {
        Map<String, YeyamoEmail.Content> previews = new LinkedHashMap<>();

        previews.put("otp-verification.html", YeyamoEmail.Content.code(
                "Votre code de vérification",
                "Voici votre code de vérification YeYamo :",
                "483915",
                "Ce code expire dans 10 minutes. Ne le partagez avec personne.",
                "Si vous n’êtes pas à l’origine de cette demande, ignorez ce message."));

        previews.put("booking-confirmed.html", YeyamoEmail.Content.of(
                "Réservation confirmée",
                "C’est confirmé. Votre réservation est bien enregistrée, bon séjour !"));

        previews.put("weekly-digest.html", new YeyamoEmail.Content(
                "Pendant votre absence sur YeYamo",
                List.of("Pendant votre absence : 3 mentions J’aime, 2 nouveaux messages. "
                        + "Revenez découvrir ce qui vous attend."),
                null, List.of(), null,
                "Vous recevez ce résumé au plus une fois par semaine."));

        return previews;
    }

    @Test
    @DisplayName("les apercus sur disque sont exactement ce que le gabarit produit")
    void thePreviewsOnDiskMatchTheTemplate() throws IOException {
        boolean write = "write".equals(System.getProperty("yeyamo.email.previews"));
        Files.createDirectories(PREVIEWS);

        for (Map.Entry<String, YeyamoEmail.Content> preview : previews().entrySet()) {
            Path html = PREVIEWS.resolve(preview.getKey());
            Path text = PREVIEWS.resolve(preview.getKey().replace(".html", ".txt"));
            String expectedHtml = YeyamoEmail.html(preview.getValue());
            String expectedText = YeyamoEmail.text(preview.getValue());

            if (write) {
                Files.writeString(html, expectedHtml, StandardCharsets.UTF_8);
                Files.writeString(text, expectedText, StandardCharsets.UTF_8);
                continue;
            }

            assertTrue(Files.exists(html), html + " est absent. Regenerer : "
                    + "mvn -pl security-hardening-starter test "
                    + "-Dtest=EmailPreviewsAreUpToDateTest -Dyeyamo.email.previews=write");
            assertEquals(expectedHtml, Files.readString(html, StandardCharsets.UTF_8),
                    html + " ne correspond plus au gabarit");
            assertEquals(expectedText, Files.readString(text, StandardCharsets.UTF_8),
                    text + " ne correspond plus au gabarit");
        }
    }

    /**
     * Aucune donnee reelle dans un fichier du depot.
     *
     * <p>Un apercu d'e-mail est exactement le genre de fichier ou une vraie adresse
     * finit par se glisser, parce qu'on l'a copiee d'un message de test.</p>
     */
    @Test
    @DisplayName("les apercus ne contiennent aucune donnee personnelle")
    void thePreviewsCarryNoPersonalData() throws IOException {
        if (!Files.exists(PREVIEWS)) return;
        try (var files = Files.list(PREVIEWS)) {
            // Seulement les apercus GENERES. Le README du dossier est de la prose,
            // et il cite forcement des noms de module -- « auth-service » a d'ailleurs
            // fait tomber une premiere version de ce test, ce qui etait un faux positif
            // de ma part, pas une fuite.
            for (Path file : files.filter(EmailPreviewsAreUpToDateTest::isPreview).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                assertTrue(content.indexOf('@') < 0,
                        file.getFileName() + " contient une adresse de courriel");
                assertTrue(!content.matches("(?s).*auth-\\d.*"),
                        file.getFileName() + " contient un identifiant de compte");
            }
        }
    }

    private static boolean isPreview(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".html") || name.endsWith(".txt");
    }
}
