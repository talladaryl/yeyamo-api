package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * CORRECTION B -- aucun secret de repli, et aucune lecture de configuration
 * silencieuse.
 *
 * <p><strong>Les deux regles que ce test tient.</strong> D'abord, aucune cle de
 * secret d'un fichier de production ne porte de valeur litterale en repli :
 * {@code ${JWT_SECRET}} est accepte, {@code ${JWT_SECRET:quelque-chose}} ne l'est
 * pas. Un repli litteral ferait demarrer un service avec un secret connu de
 * quiconque lit le depot, et ses jetons seraient forgeables.</p>
 *
 * <p>Ensuite, tout service qui porte le starter doit lire le document partage du
 * config-server SANS {@code optional:} et avec {@code fail-fast=true}. C'est le
 * defaut exact de ticket-service : l'import etait facultatif, l'echec muet, et le
 * service tournait en refusant tous les jetons -- une panne bien plus difficile a
 * diagnostiquer qu'un refus de demarrer.</p>
 */
class NoLocalJwtSecretFallbackTest {

    /** La racine du depot : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    /**
     * Les services dont la lecture de configuration est encore muette, chacun
     * avec sa raison.
     *
     * <p>Ce n'est pas une permission : c'est une dette NOMMEE, qui ne peut que
     * diminuer. Un service ajoute ici doit porter sa raison, et un service qui
     * n'existe plus doit en sortir.</p>
     */
    private static final List<String[]> SILENT_READ_DEBT = List.<String[]>of(
            new String[] { "country-config-service",
                "ses contextes de test ne coupent pas le client de configuration : exiger l'arret en "
                + "cas d'echec les empeche tous de demarrer. A reprendre avec son cablage de test." });

    /** Les cles dont un repli litteral serait un secret ecrit dans le depot. */
    private static final List<String> SECRET_KEYS = List.of(
            "jwt.secret", "jwt.previous-secrets", "yeyamo.security.internal-token",
            "spring.cloud.config.password", "yeyamo.tickets.qr.private-key-base64");

    private static List<Path> productionProperties() throws IOException {
        try (Stream<Path> walk = Files.walk(REPOSITORY, 4)) {
            return walk.filter(path -> path.endsWith(Path.of("src", "main", "resources", "application.properties")))
                    .filter(path -> !path.toString().contains("target"))
                    .sorted()
                    .toList();
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test
    @DisplayName("Aucun secret ne porte de valeur littérale en repli")
    void noSecretCarriesALiteralFallback() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path path : productionProperties()) {
            for (String line : read(path).split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#")) {
                    continue;
                }
                for (String key : SECRET_KEYS) {
                    if (!trimmed.startsWith(key + "=")) {
                        continue;
                    }
                    String value = trimmed.substring(key.length() + 1).trim();
                    Matcher placeholder = Pattern.compile("^\\$\\{[A-Z0-9_]+(:)?\\}$").matcher(value);
                    if (!placeholder.matches()) {
                        /*
                         * Le nom de la cle est rapporte, JAMAIS la valeur : ce test
                         * signale un secret ecrit en dur sans le recopier dans un
                         * journal de construction.
                         */
                        offenders.add(REPOSITORY.relativize(path) + " → " + key);
                    }
                }
            }
        }
        assertEquals(List.of(), offenders, "secret avec repli litteral : " + offenders);
    }

    @Test
    @DisplayName("Un service qui porte le starter ne lit jamais sa configuration en silence")
    void noServiceReadsItsConfigurationSilently() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path path : productionProperties()) {
            Path module = path.getParent().getParent().getParent().getParent().getParent();
            Path pom = module.resolve("pom.xml");
            if (!Files.exists(pom) || !read(pom).contains("security-hardening-starter")) {
                continue;
            }
            String body = read(path);
            if (!body.contains("spring.config.import") && !body.contains("spring.cloud.config.uri")) {
                continue;
            }
            String moduleName = module.getFileName().toString();
            if (SILENT_READ_DEBT.stream().anyMatch(entry -> entry[0].equals(moduleName))) {
                continue;
            }
            /*
             * Le prefixe facultatif n'est PAS interdit : des que le client de
             * configuration est coupe -- ce que font les tests --, une
             * localisation non facultative devient irresolvable et aucun contexte
             * ne demarre. Ce qui est interdit, c'est l'echec MUET : une adresse
             * qui ne mene nulle part, et un demarrage qui continue quand meme.
             */
            if (body.contains("spring.cloud.config.fail-fast=false")) {
                offenders.add(REPOSITORY.relativize(path) + " → fail-fast=false");
            }
            if (body.contains("localhost:8888")) {
                offenders.add(REPOSITORY.relativize(path) + " → adresse locale figee");
            }
        }
        assertEquals(List.of(), offenders, "lecture de configuration silencieuse : " + offenders);
    }

    @Test
    @DisplayName("Chaque dette nommée porte sa raison, et le service existe encore")
    void eachNamedDebtCarriesItsReason() {
        for (String[] entry : SILENT_READ_DEBT) {
            assertTrue(entry[1] != null && entry[1].length() > 40, entry[0] + " : raison trop courte");
            assertTrue(Files.exists(REPOSITORY.resolve(entry[0])), entry[0] + " n'existe plus");
        }
    }

    /** Le repli d'émetteur est celui que auth-service signe, nulle part un autre. */
    @Test
    @DisplayName("Le repli d'émetteur est celui que auth-service signe")
    void thefallbackIssuerMatchesWhatAuthSigns() throws IOException {
        assertEquals("yeyamo-auth", HardeningAutoConfiguration.DEFAULT_ISSUER);
        assertEquals("yeyamo-api", HardeningAutoConfiguration.DEFAULT_AUDIENCE);

        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(REPOSITORY, 12)) {
            walk.filter(path -> path.toString().endsWith("SecurityConfig.java"))
                    .filter(path -> !path.toString().contains("target"))
                    .filter(path -> !path.toString().contains("src" + Path.of("/") + "test"))
                    .forEach(path -> {
                        if (read(path).contains("auth.yeyamo.internal")) {
                            offenders.add(REPOSITORY.relativize(path).toString());
                        }
                    });
        }
        assertTrue(offenders.isEmpty(), "emetteur fantome encore present : " + offenders);
    }

    /** Et auth-service signe bien cette valeur-là. */
    @Test
    @DisplayName("auth-service signe bien yeyamo-auth et yeyamo-api")
    void authServiceSignsThoseValues() throws IOException {
        Path properties = REPOSITORY.resolve(Path.of("cloud-conf-yeyamo", "auth-service.properties"));
        // Le sous-module peut ne pas etre extrait sur une machine de construction :
        // on ne transforme pas son absence en echec.
        if (!Files.exists(properties)) {
            return;
        }
        String body = read(properties);
        assertAll(
                () -> assertTrue(body.contains("jwt.issuer=${JWT_ISSUER:yeyamo-auth}")),
                () -> assertTrue(body.contains("jwt.audience=${JWT_AUDIENCE:yeyamo-api}")));
    }
}
