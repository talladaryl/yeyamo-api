package com.yeyamo_mobile.api.api_gateway.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Les routes livrées dans {@code cloud-conf-yeyamo}, lues par leur IDENTIFIANT.
 *
 * <p><strong>Pourquoi ce fixture existe.</strong> Les tests de contrat de ce paquet
 * épinglaient les routes par leur INDEX — {@code routes[12].id=feed-service}. Or
 * l'index n'est pas un contrat : c'est une position dans un fichier. L'insertion
 * de {@code country-config-cities} en {@code routes[4]} (correctif C1 du routage
 * des localités) a décalé d'un cran toutes les routes suivantes, et sept
 * assertions se sont mises à échouer alors qu'aucune route n'était fausse. Les
 * tests disaient « cette route a bougé » quand ils voulaient dire « cette route
 * n'existe plus ».</p>
 *
 * <p>Ici la recherche se fait par identifiant, qui EST un contrat. L'index reste
 * accessible par {@link #indexOf}, pour les rares assertions qui portent
 * réellement sur l'ordre de déclaration — la Gateway Server MVC arbitre par
 * l'index, pas par {@code order}, donc cet ordre-là compte vraiment.</p>
 */
final class GatewayRoutesFixture {

    private static final Pattern ROUTE_KEY = Pattern.compile(
            "^spring\\.cloud\\.gateway\\.server\\.webmvc\\.routes\\[(\\d+)]\\.(.+)$");

    private GatewayRoutesFixture() {
    }

    /** Le fichier tel qu'il part en production. */
    static Path file() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int depth = 0; depth < 3 && current != null; depth++, current = current.getParent()) {
            Path candidate = current.resolve("cloud-conf-yeyamo/api-gateway.properties");
            if (Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("cloud-conf-yeyamo/api-gateway.properties not found");
    }

    static String text() throws IOException {
        return Files.readString(file());
    }

    static Properties properties() throws IOException {
        Properties loaded = new Properties();
        try (InputStream in = Files.newInputStream(file())) {
            loaded.load(in);
        }
        return loaded;
    }

    /** Index de déclaration → clés de la route, sans le préfixe. */
    static Map<Integer, Map<String, String>> byIndex() throws IOException {
        Map<Integer, Map<String, String>> routes = new LinkedHashMap<>();
        Properties loaded = properties();
        for (String name : loaded.stringPropertyNames()) {
            Matcher matcher = ROUTE_KEY.matcher(name);
            if (matcher.matches()) {
                routes.computeIfAbsent(Integer.parseInt(matcher.group(1)), index -> new LinkedHashMap<>())
                        .put(matcher.group(2), loaded.getProperty(name).trim());
            }
        }
        return routes;
    }

    /** Les clés de la route portant cet identifiant. */
    static Map<String, String> route(String id) throws IOException {
        return byIndex().values().stream()
                .filter(route -> id.equals(route.get("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("aucune route d'identifiant " + id));
    }

    /** Index de déclaration de la route portant cet identifiant. */
    static int indexOf(String id) throws IOException {
        return byIndex().entrySet().stream()
                .filter(entry -> id.equals(entry.getValue().get("id")))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("aucune route d'identifiant " + id));
    }
}
