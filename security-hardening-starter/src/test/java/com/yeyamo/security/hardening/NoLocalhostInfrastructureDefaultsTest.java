package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * G0.4 — aucune adresse d'infrastructure locale, et aucune lecture de
 * configuration qui echoue en silence.
 *
 * <p><strong>Pourquoi le garde-fou existant ne l'a pas vu.</strong>
 * {@code NoLocalJwtSecretFallbackTest.noServiceReadsItsConfigurationSilently}
 * cherche deux VALEURS fautives : {@code fail-fast=false} ecrit noir sur blanc,
 * et {@code localhost:8888}. commerce-service n'ecrivait ni l'une ni l'autre : il
 * OMETTAIT simplement {@code spring.cloud.config.fail-fast}, dont le defaut est
 * faux. La regle verifiait la presence d'une mauvaise valeur, jamais l'absence
 * d'une valeur requise — et l'absence est precisement la facon dont ce defaut
 * s'ecrit. Ce test-ci ferme ce trou.</p>
 *
 * <p><strong>Ce que cela a coute.</strong> commerce-service demarrait sans sa
 * configuration, sans le dire. Eureka retombait alors sur son defaut interne,
 * {@code http://localhost:8761/eureka/}, d'ou la trace de la recette du 30/12 :
 * « Connect to http://localhost:8761 failed » en boucle, aucune inscription au
 * registre, et {@code Gateway fallback service=commerce-service
 * reason=UPSTREAM_ERROR} — le 503 de {@code POST /artwork-offers}. Le
 * {@code correlationId} n'apparait nulle part dans ce service parce que la
 * requete ne l'a jamais atteint.</p>
 *
 * <p><strong>Les profils local et test sont hors champ</strong>, comme la
 * consigne le prevoit : {@code application-local.properties} et
 * {@code application-test.properties} ont le droit de viser la machine de
 * developpement.</p>
 */
class NoLocalhostInfrastructureDefaultsTest {

    /** La racine du depot : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    /** Les cles dont la valeur est une adresse d'infrastructure. */
    private static final List<String> INFRASTRUCTURE_KEYS = List.of(
            "eureka.client.service-url.defaultZone",
            "eureka.client.serviceUrl.defaultZone",
            "spring.config.import",
            "spring.cloud.config.uri",
            "spring.kafka.bootstrap-servers",
            "spring.datasource.url",
            "spring.data.redis.host",
            "spring.data.redis.url",
            "spring.neo4j.uri",
            "spring.elasticsearch.uris",
            "opensearch.uris");

    /**
     * Les coquilles vides du reacteur : un {@code application.properties} d'une
     * seule ligne, aucun controleur, absentes de la composition de production.
     *
     * <p>Elles ne sont pas une dette de configuration — il n'y a rien a
     * configurer. Elles sont nommees ici pour que le recensement ne les compte
     * pas comme des services, et pour que leur suppression se voie.</p>
     */
    private static final List<String> EMPTY_SHELLS = List.of("search-service", "social-service");

    /**
     * Les services dont la lecture de configuration est encore muette, chacun
     * avec sa raison. Une dette NOMMEE, qui ne peut que diminuer.
     */
    private static final List<String[]> SILENT_READ_DEBT = List.<String[]>of(
            new String[] { "country-config-service",
                "ses contextes de test ne coupent pas le client de configuration : exiger l'arret en "
                + "cas d'echec les empeche tous de demarrer. A reprendre avec son cablage de test." });

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    /** Un {@code application.properties} de production par module. */
    private static Map<String, Path> productionProperties() throws IOException {
        Map<String, Path> found = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(REPOSITORY, 5)) {
            for (Path path : walk
                    .filter(candidate -> candidate.endsWith(Path.of("src", "main", "resources", "application.properties")))
                    .filter(candidate -> !candidate.toString().contains("target"))
                    .sorted()
                    .toList()) {
                Path module = path.getParent().getParent().getParent().getParent();
                found.put(module.getFileName().toString(), path);
            }
        }
        return found;
    }

    /** Les lignes de configuration effectives, commentaires et vides retires. */
    private static List<String> settings(Path path) {
        List<String> lines = new ArrayList<>();
        for (String line : read(path).split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                lines.add(trimmed);
            }
        }
        return lines;
    }

    private static String valueOf(List<String> settings, String key) {
        return settings.stream()
                .filter(line -> line.startsWith(key + "="))
                .map(line -> line.substring(key.length() + 1).trim())
                .findFirst()
                .orElse(null);
    }

    private static boolean carriesStarter(Path module) {
        Path pom = module.resolve("pom.xml");
        return Files.exists(pom) && read(pom).contains("security-hardening-starter");
    }

    @Test
    @DisplayName("Aucune adresse d'infrastructure ne vise localhost en production")
    void noInfrastructureAddressPointsAtLocalhost() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Map.Entry<String, Path> entry : productionProperties().entrySet()) {
            if (SILENT_READ_DEBT.stream().anyMatch(debt -> debt[0].equals(entry.getKey()))) {
                continue;
            }
            List<String> settings = settings(entry.getValue());
            for (String key : INFRASTRUCTURE_KEYS) {
                String value = valueOf(settings, key);
                if (value != null && (value.contains("localhost") || value.contains("127.0.0.1"))) {
                    offenders.add(entry.getKey() + " → " + key);
                }
            }
        }
        assertEquals(List.of(), offenders,
                "adresse d'infrastructure locale en production :\n  " + String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("Un service qui lit le document partage exige que la lecture reussisse")
    void everyServiceReadingTheSharedDocumentFailsFastOnPurpose() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Map.Entry<String, Path> entry : productionProperties().entrySet()) {
            String module = entry.getKey();
            if (SILENT_READ_DEBT.stream().anyMatch(debt -> debt[0].equals(module))) {
                continue;
            }
            // config-server EST le serveur de configuration : il ne se lit pas lui-meme.
            if ("config-server".equals(module)) {
                continue;
            }
            List<String> settings = settings(entry.getValue());
            boolean reads = settings.stream().anyMatch(line -> line.startsWith("spring.config.import=")
                    || line.startsWith("spring.cloud.config.uri="));
            if (!reads) {
                continue;
            }
            /*
             * C'EST LA REGLE QUI MANQUAIT : l'ABSENCE de la cle, et pas seulement
             * sa presence avec une mauvaise valeur. Sans elle, le defaut de Spring
             * est faux, et le service demarre sans sa configuration en silence.
             */
            String failFast = valueOf(settings, "spring.cloud.config.fail-fast");
            if (failFast == null) {
                offenders.add(module + " → spring.cloud.config.fail-fast ABSENTE (defaut : faux)");
            } else if (!"true".equals(failFast)) {
                offenders.add(module + " → spring.cloud.config.fail-fast=" + failFast);
            }
        }
        assertEquals(List.of(), offenders,
                "lecture de configuration silencieuse :\n  " + String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("commerce-service, le service de la recette, porte bien le bloc complet")
    void commerceServiceCarriesTheHouseBlock() throws IOException {
        Path properties = productionProperties().get("commerce-service");
        assertTrue(properties != null && Files.exists(properties), "commerce-service a bien un fichier");
        List<String> settings = settings(properties);
        assertAll(
                () -> assertEquals("true", valueOf(settings, "spring.cloud.config.fail-fast")),
                () -> assertTrue(valueOf(settings, "spring.cloud.config.retry.max-attempts") != null,
                        "les tentatives sont bornees, sinon le demarrage boucle"),
                () -> assertTrue(valueOf(settings, "spring.cloud.config.request-read-timeout") != null,
                        "un delai de lecture, sinon le demarrage attend sans fin"),
                () -> assertTrue(carriesStarter(properties.getParent().getParent().getParent().getParent()),
                        "commerce-service porte bien le starter, donc la regle s'applique"));
    }

    @Test
    @DisplayName("Chaque dette nommee porte sa raison, et le module existe encore")
    void eachNamedDebtCarriesItsReason() {
        for (String[] entry : SILENT_READ_DEBT) {
            assertTrue(entry[1] != null && entry[1].length() > 40, entry[0] + " : raison trop courte");
            assertTrue(Files.exists(REPOSITORY.resolve(entry[0])), entry[0] + " n'existe plus");
        }
    }

    @Test
    @DisplayName("Les coquilles vides sont bien vides, et restent hors de la production")
    void theEmptyShellsStayEmptyAndUndeployed() throws IOException {
        String compose = read(REPOSITORY.resolve("docker-compose.production.yml"));
        for (String module : EMPTY_SHELLS) {
            Path properties = productionProperties().get(module);
            assertTrue(properties != null, module + " a bien un fichier");
            assertAll(
                    () -> assertEquals(1, settings(properties).size(),
                            module + " : une coquille vide ne declare qu'un nom d'application"),
                    () -> assertTrue(!compose.contains("\n  " + module + ":"),
                            module + " est entre dans la composition de production : la dette change de nature"),
                    () -> assertTrue(!carriesStarter(REPOSITORY.resolve(module)),
                            module + " porte maintenant le starter : il doit alors lire le document partage"));
        }
    }

    @Test
    @DisplayName("Le recensement voit bien tous les modules, sinon il ne prouve rien")
    void theCensusSeesEveryModule() throws IOException {
        Map<String, Path> properties = productionProperties();
        assertTrue(properties.size() >= 35,
                "le recensement doit couvrir les services du reacteur, vu : " + properties.size());
        for (String expected : List.of("commerce-service", "ticket-service", "place-service",
                "event-service", "auth-service", "ads-delivery-service", "graph-service")) {
            assertTrue(properties.containsKey(expected), expected + " manque au recensement");
        }
    }
}
