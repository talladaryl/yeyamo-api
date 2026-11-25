package com.yeyamo_mobile.api.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Garde la définition des routes livrée dans {@code cloud-conf-yeyamo}.
 *
 * <p>Ces routes sont déclarées par un fichier de propriétés indexé — soixante-dix
 * entrées de la forme {@code routes[19].filters[0].args.id}. Deux fautes y sont
 * silencieuses et coûteuses : réutiliser un index, ce qui écrase une route sans aucun
 * avertissement, et déclarer une route plus spécifique après une plus générale, ce qui
 * la rend inatteignable. Le fichier est donc lu tel qu'il part en production.</p>
 */
class GatewayRouteDefinitionsTest {

    private static final Path GATEWAY_PROPERTIES =
            Path.of("..", "cloud-conf-yeyamo", "api-gateway.properties");

    private static final Pattern ROUTE_KEY = Pattern.compile("^spring\\.cloud\\.gateway\\.server\\.webmvc\\.routes\\[(\\d+)]\\.(.+)$");

    @Test
    @DisplayName("Aucune clé n'est déclarée deux fois")
    void noKeyIsDeclaredTwice() throws IOException {
        List<String> duplicates = duplicateKeys();

        // Une cle en double se resout silencieusement a la derniere valeur lue :
        // la route declaree en premier disparait sans trace dans les journaux.
        assertThat(duplicates).as("cles dupliquees dans api-gateway.properties").isEmpty();
    }

    @Test
    @DisplayName("Chaque route déclare un identifiant, une destination et un prédicat")
    void everyRouteIsComplete() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        assertThat(routes).isNotEmpty();
        for (Map.Entry<Integer, Map<String, String>> route : routes.entrySet()) {
            assertThat(route.getValue())
                .as("routes[%d] doit etre complete", route.getKey())
                .containsKeys("id", "uri", "predicates[0]");
        }
    }

    @Test
    @DisplayName("L'envoi de média a son propre disjoncteur, distinct de celui des lectures")
    void mediaUploadHasItsOwnCircuitBreaker() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        Map<String, String> upload = routeWithId(routes, "media-service-upload");
        Map<String, String> reads = routeWithId(routes, "media-service");

        assertThat(upload.get("filters[0].args.id")).isEqualTo("mediaUpload");
        assertThat(reads.get("filters[0].args.id")).isEqualTo("mediaService");
        // Le point de la scission : un envoi lent ne doit plus ouvrir le
        // disjoncteur qui sert GET /api/v1/media/{id}/content.
        assertThat(upload.get("filters[0].args.id")).isNotEqualTo(reads.get("filters[0].args.id"));
    }

    @Test
    @DisplayName("La route d'envoi est évaluée avant la route générale de média")
    void theUploadRouteIsEvaluatedFirst() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        Map<String, String> upload = routeWithId(routes, "media-service-upload");
        Map<String, String> reads = routeWithId(routes, "media-service");

        // La route d'envoi se distingue par son seul predicat de methode : sans un
        // ordre plus bas, la route generale -- qui porte le meme chemin -- gagnerait
        // et tous les envois repasseraient sur le disjoncteur des lectures.
        assertThat(upload).containsEntry("predicates[1]", "Method=POST");
        int uploadOrder = Integer.parseInt(upload.getOrDefault("order", "0"));
        int readsOrder = Integer.parseInt(reads.getOrDefault("order", "0"));
        assertThat(uploadOrder)
            .as("un ordre plus bas est evalue en premier")
            .isLessThan(readsOrder);
    }

    @Test
    @DisplayName("Aucune route ne déclare de statut comme échec du disjoncteur")
    void noRouteCountsAStatusCodeAsAFailure() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        List<String> withStatusCodes = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, String>> route : routes.entrySet()) {
            route.getValue().keySet().stream()
                .filter(key -> key.contains("args.statusCodes"))
                .forEach(key -> withStatusCodes.add(route.getValue().get("id") + '.' + key));
        }

        // Le filtre CircuitBreaker de spring-cloud-gateway-server-webmvc ne compte un
        // code de statut comme echec que s'il figure dans `statusCodes`. Cet ensemble
        // vide est ce qui garantit qu'un 4xx -- une requete fautive, un media trop
        // gros -- ne peut pas couper un service. Le laisser vide est une decision,
        // pas un oubli : ce test la rend explicite.
        assertThat(withStatusCodes).isEmpty();
    }

    // ---- lecture du fichier ------------------------------------------------

    private static Map<String, String> routeWithId(Map<Integer, Map<String, String>> routes, String id) {
        return routes.values().stream()
            .filter(route -> id.equals(route.get("id")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("aucune route d'identifiant " + id));
    }

    private static Map<Integer, Map<String, String>> routes() throws IOException {
        Properties properties = shipped();
        Map<Integer, Map<String, String>> routes = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            Matcher matcher = ROUTE_KEY.matcher(name);
            if (matcher.matches()) {
                routes.computeIfAbsent(Integer.parseInt(matcher.group(1)), index -> new LinkedHashMap<>())
                    .put(matcher.group(2), properties.getProperty(name).trim());
            }
        }
        return routes;
    }

    /**
     * Les clés déclarées deux fois.
     *
     * <p>{@link Properties} écrase sans rien dire, donc le fichier est relu ligne à
     * ligne : c'est la seule façon de voir le doublon.</p>
     */
    private static List<String> duplicateKeys() throws IOException {
        Set<String> seen = new LinkedHashSet<>();
        List<String> duplicates = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(GATEWAY_PROPERTIES)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                    continue;
                }
                int separator = trimmed.indexOf('=');
                if (separator <= 0) {
                    continue;
                }
                String key = trimmed.substring(0, separator).trim();
                if (!seen.add(key)) {
                    duplicates.add(key);
                }
            }
        }
        return duplicates;
    }

    private static Properties shipped() throws IOException {
        assertThat(Files.exists(GATEWAY_PROPERTIES))
            .as("cloud-conf-yeyamo est un sous-module git : il doit etre initialise (%s)",
                    GATEWAY_PROPERTIES.toAbsolutePath())
            .isTrue();
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(GATEWAY_PROPERTIES)) {
            properties.load(reader);
        }
        return properties;
    }
}
