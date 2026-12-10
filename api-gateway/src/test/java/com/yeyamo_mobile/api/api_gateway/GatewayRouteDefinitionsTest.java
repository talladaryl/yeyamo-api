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

    // ---- C5 K3 : la recherche d'adresse ------------------------------------

    /**
     * {@code /api/v1/geo/**} atteint discovery-service, qui detient la cle du
     * fournisseur de cartes.
     *
     * <p>La passerelle MVC ignore {@code order} : c'est le premier index dont le
     * predicat correspond qui gagne. Une route ajoutee derriere une route plus
     * generale serait donc inatteignable, sans aucune trace dans les journaux. La
     * resolution est rejouee ici, chemin par chemin.</p>
     */
    @Test
    @DisplayName("Les routes de recherche d'adresse atteignent discovery-service")
    void addressSearchReachesDiscoveryService() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/geo/autocomplete")).isEqualTo("discoveryService");
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/geo/place/ChIJ1")).isEqualTo("discoveryService");
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/geo/reverse")).isEqualTo("discoveryService");

        // Les routes de cartes deja en place ne bougent pas.
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/maps/geocode")).isEqualTo("discoveryService");
        assertThat(circuitBreakerFor(routes, "POST", "/api/v1/maps/route")).isEqualTo("discoveryService");
    }

    // ---- C3b : le budget dedie a l'envoi de medias --------------------------

    /**
     * {@code POST /api/v1/media} resout vers l'instance {@code mediaUpload}, et
     * tout le reste vers le defaut.
     *
     * <p>C'est la verification qui compte vraiment : un budget de 310 s declare
     * pour une instance que le filtre n'utilise pas ne sert a rien. La resolution
     * est donc rejouee ici, methode et chemin par methode et chemin.</p>
     */
    @Test
    @DisplayName("POST /api/v1/media resout vers mediaUpload ; toute autre route vers le defaut")
    void theUploadBudgetAppliesToUploadsOnly() throws IOException {
        Map<Integer, Map<String, String>> routes = routes();

        assertThat(circuitBreakerFor(routes, "POST", "/api/v1/media")).isEqualTo("mediaUpload");
        assertThat(circuitBreakerFor(routes, "POST", "/api/v1/media/culture")).isEqualTo("mediaUpload");

        // Les lectures gardent le disjoncteur -- et le budget -- des lectures.
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/media/abc/content")).isEqualTo("mediaService");
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/media/abc/thumbnail")).isEqualTo("mediaService");
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/media/batch")).isEqualTo("mediaService");
        assertThat(circuitBreakerFor(routes, "DELETE", "/api/v1/media/abc")).isEqualTo("mediaService");

        // Et une route d'un autre service n'est pas touchee.
        assertThat(circuitBreakerFor(routes, "GET", "/api/v1/posts/me")).isEqualTo("contentService");
    }

    /**
     * Une seule instance de TimeLimiter est declaree, et c'est celle de l'envoi.
     *
     * <p>Le but de ce test est de rendre couteux l'ajout d'une seconde : chaque
     * instance est une exception a l'invariant de
     * {@code GatewayTimeoutOrderingValidator}, et doit etre justifiee.</p>
     */
    @Test
    @DisplayName("Le seul budget nomme est mediaUpload, et il respecte l'invariant du read-timeout")
    void theOnlyNamedBudgetIsTheUploadOne() throws IOException {
        Properties properties = shipped();

        Set<String> instances = new LinkedHashSet<>();
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith("resilience4j.timelimiter.instances.")
                    && name.endsWith(".timeout-duration")) {
                instances.add(name.substring("resilience4j.timelimiter.instances.".length(),
                        name.length() - ".timeout-duration".length()));
            }
        }
        assertThat(instances).containsExactly("mediaUpload");

        long readTimeout = seconds(properties.getProperty("yeyamo.gateway.httpclient.read-timeout"));
        long defaultBudget = seconds(properties.getProperty("resilience4j.timelimiter.configs.default.timeout-duration"));
        long uploadBudget = seconds(properties.getProperty("resilience4j.timelimiter.instances.mediaUpload.timeout-duration"));

        // L'invariant que le validateur applique au demarrage : le read-timeout
        // strictement sous CHAQUE budget. Verifie ici sur le fichier livre, pour
        // que la faute se voie avant le deploiement et non au demarrage.
        assertThat(readTimeout).isLessThan(defaultBudget);
        assertThat(readTimeout).isLessThan(uploadBudget);
        // Et le budget de l'envoi doit depasser le plafond du client mobile (300 s),
        // sinon la gateway coupe avant que le telephone ait renonce.
        assertThat(uploadBudget).isGreaterThan(300L);
    }

    @Test
    @DisplayName("Le disjoncteur de l'envoi herite du defaut, et ne s'ouvre pas sur la lenteur")
    void theUploadBreakerDoesNotOpenOnSlowCalls() throws IOException {
        Properties properties = shipped();

        // Sans `base-config`, une instance nommee repart des defauts de
        // Resilience4j et non des seuils declares plus haut.
        assertThat(properties.getProperty("resilience4j.circuitbreaker.instances.mediaUpload.base-config"))
            .isEqualTo("default");

        long slowCall = seconds(properties.getProperty(
                "resilience4j.circuitbreaker.instances.mediaUpload.slow-call-duration-threshold"));
        long uploadBudget = seconds(properties.getProperty(
                "resilience4j.timelimiter.instances.mediaUpload.timeout-duration"));

        // Au-dela du budget : aucun appel ne peut etre compte comme lent, donc des
        // envois longs qui REUSSISSENT ne ferment pas l'envoi pour tout le monde.
        assertThat(slowCall).isGreaterThan(uploadBudget);
        assertThat(slowCall).isGreaterThan(300L);
    }

    /**
     * Le disjoncteur qu'une requete traverserait, sous LES DEUX regles de
     * resolution possibles.
     *
     * <p>Pourquoi les deux. {@code spring-cloud-gateway-server-webmvc} enregistre
     * les routes comme des fonctions de routage et les evalue dans l'ordre ou
     * elles sont construites : la cle {@code order} n'y joue pas le role qu'elle
     * joue dans la gateway reactive. Je ne veux pas que ce test depende de ce
     * detail -- s'il changeait, il mentirait sans echouer.</p>
     *
     * <p>Alors il calcule la reponse selon chacune des deux regles et exige
     * qu'elles CONCORDENT. Tant qu'elles concordent, la route gagnante est la
     * meme quelle que soit la semantique ; le jour ou une route les fera
     * divergeer, ce test echouera et dira laquelle.</p>
     */
    private static String circuitBreakerFor(Map<Integer, Map<String, String>> routes,
            String method, String path) {
        List<Map.Entry<Integer, Map<String, String>>> matching = routes.entrySet().stream()
            .filter(entry -> matches(entry.getValue(), method, path))
            .toList();
        assertThat(matching).as("aucune route pour %s %s", method, path).isNotEmpty();

        String byOrder = matching.stream()
            .min(java.util.Comparator
                .<Map.Entry<Integer, Map<String, String>>>comparingInt(
                    entry -> Integer.parseInt(entry.getValue().getOrDefault("order", "0")))
                .thenComparingInt(Map.Entry::getKey))
            .orElseThrow().getValue().get("filters[0].args.id");

        String byDeclaration = matching.stream()
            .min(java.util.Comparator.comparingInt(Map.Entry::getKey))
            .orElseThrow().getValue().get("filters[0].args.id");

        assertThat(byOrder)
            .as("%s %s : la route gagnante doit etre la meme que `order` soit pris en "
                + "compte ou non, sinon le comportement depend d'un detail de la gateway",
                method, path)
            .isEqualTo(byDeclaration);
        return byOrder;
    }

    /** Tous les predicats d'une route correspondent-ils ? Seuls Path et Method sont utilises. */
    private static boolean matches(Map<String, String> route, String method, String path) {
        boolean pathMatched = false;
        for (Map.Entry<String, String> entry : route.entrySet()) {
            if (!entry.getKey().startsWith("predicates[")) {
                continue;
            }
            String predicate = entry.getValue();
            if (predicate.startsWith("Path=")) {
                pathMatched = java.util.Arrays.stream(predicate.substring("Path=".length()).split(","))
                    .anyMatch(pattern -> PATTERNS.match(pattern.trim(), path));
            } else if (predicate.startsWith("Method=")) {
                boolean methodMatched = java.util.Arrays.stream(predicate.substring("Method=".length()).split(","))
                    .anyMatch(allowed -> allowed.trim().equalsIgnoreCase(method));
                if (!methodMatched) {
                    return false;
                }
            } else {
                // Un predicat d'un autre type rend cette route inexploitable ici :
                // mieux vaut echouer que conclure a tort.
                throw new AssertionError("predicat non gere par ce test : " + predicate);
            }
        }
        return pathMatched;
    }

    /** Le MEME moteur de motifs que Spring MVC, et non une approximation. */
    private static final org.springframework.web.util.pattern.PathPatternParser PARSER =
            new org.springframework.web.util.pattern.PathPatternParser();

    private static final PatternMatcher PATTERNS = (pattern, path) ->
        PARSER.parse(pattern).matches(org.springframework.http.server.PathContainer
            .parsePath(path));

    @FunctionalInterface
    private interface PatternMatcher {
        boolean match(String pattern, String path);
    }

    /** Les secondes d'une duree ecrite `310s`, `PT310S` ou avec une valeur par defaut `${VAR:310s}`. */
    private static long seconds(String raw) {
        assertThat(raw).as("propriete absente").isNotNull();
        String value = raw.trim();
        if (value.startsWith("${")) {
            int separator = value.indexOf(':');
            value = separator < 0 ? value : value.substring(separator + 1, value.lastIndexOf('}'));
        }
        value = value.trim();
        if (value.startsWith("P")) {
            return java.time.Duration.parse(value).toSeconds();
        }
        if (value.endsWith("ms")) {
            return java.time.Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2))).toSeconds();
        }
        if (value.endsWith("s")) {
            return Long.parseLong(value.substring(0, value.length() - 1));
        }
        if (value.endsWith("m")) {
            return Long.parseLong(value.substring(0, value.length() - 1)) * 60L;
        }
        return Long.parseLong(value);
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
