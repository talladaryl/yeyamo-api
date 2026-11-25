package com.yeyamo_mobile.api.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.mock.env.MockEnvironment;

import com.yeyamo_mobile.api.api_gateway.config.GatewayTimeoutOrderingValidator;

/**
 * R1 : le délai de lecture du client HTTP doit rester strictement sous celui du
 * TimeLimiter, et la configuration livrée doit respecter cette règle.
 *
 * <p>Trois niveaux, du plus abstrait au plus concret :</p>
 * <ol>
 *   <li>la règle elle-même, sur des valeurs choisies ;</li>
 *   <li>l'énumération des instances depuis un environnement Spring ;</li>
 *   <li><strong>le fichier réellement livré</strong>,
 *       {@code cloud-conf-yeyamo/api-gateway.properties} — c'est celui-là qui part en
 *       production, et un test qui ne le lirait pas ne garderait rien.</li>
 * </ol>
 */
class GatewayTimeoutOrderingTest {

    /** Le fichier de configuration de la Gateway, relatif au module. */
    private static final Path GATEWAY_PROPERTIES =
            Path.of("..", "cloud-conf-yeyamo", "api-gateway.properties");

    // ---- 1. La règle ------------------------------------------------------

    @Test
    @DisplayName("18 s de lecture sous 20 s de TimeLimiter : accepté")
    void readTimeoutBelowEveryBudgetIsAccepted() {
        assertThatCode(() -> GatewayTimeoutOrderingValidator.verify(
                Duration.ofSeconds(18),
                Map.of("configs.default", Duration.ofSeconds(20))))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un délai de lecture supérieur au TimeLimiter est refusé, en nommant le budget")
    void readTimeoutAboveABudgetIsRefused() {
        assertThatThrownBy(() -> GatewayTimeoutOrderingValidator.verify(
                Duration.ofSeconds(18),
                budgets("configs.default", Duration.ofSeconds(20), "instances.authService", Duration.ofSeconds(5))))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("instances.authService")
            .hasMessageContaining("read-timeout");
    }

    @Test
    @DisplayName("Égalité refusée : la course doit avoir un gagnant certain")
    void equalValuesAreRefused() {
        assertThatThrownBy(() -> GatewayTimeoutOrderingValidator.verify(
                Duration.ofSeconds(20),
                Map.of("configs.default", Duration.ofSeconds(20))))
            .isInstanceOf(IllegalStateException.class);
    }

    // ---- 2. La lecture de l'environnement ---------------------------------

    @Test
    @DisplayName("Sans valeur déclarée, le défaut d'une seconde de Resilience4j est pris en compte")
    void anAbsentDefaultIsTreatedAsOneSecond() {
        ConfigurableEnvironment environment = new MockEnvironment();

        Map<String, Duration> budgets = GatewayTimeoutOrderingValidator.timeLimiterBudgets(environment);

        assertThat(budgets).containsEntry("configs.default", Duration.ofSeconds(1));
    }

    @Test
    @DisplayName("Chaque instance déclarée est énumérée, avec sa valeur résolue")
    void declaredInstancesAreEnumerated() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("resilience4j.timelimiter.configs.default.timeout-duration", "20s");
        environment.setProperty("resilience4j.timelimiter.instances.mediaUpload.timeout-duration", "25s");
        environment.setProperty("resilience4j.timelimiter.instances.authService.timeout-duration", "PT30S");

        Map<String, Duration> budgets = GatewayTimeoutOrderingValidator.timeLimiterBudgets(environment);

        assertThat(budgets)
            .containsEntry("configs.default", Duration.ofSeconds(20))
            .containsEntry("instances.mediaUpload", Duration.ofSeconds(25))
            .containsEntry("instances.authService", Duration.ofSeconds(30));
    }

    // ---- 3. La configuration livrée ---------------------------------------

    @Test
    @DisplayName("api-gateway.properties respecte l'ordre, et aucune instance ne descend sous le défaut")
    void theShippedConfigurationSatisfiesTheRule() throws IOException {
        Properties properties = shippedProperties();

        Duration readTimeout = defaulted(properties, "yeyamo.gateway.httpclient.read-timeout", "18s");
        Duration budget = defaulted(properties,
                "resilience4j.timelimiter.configs.default.timeout-duration", "20s");

        assertThat(readTimeout)
            .as("le delai de lecture doit rester strictement sous le TimeLimiter")
            .isLessThan(budget);

        Map<String, Duration> budgets = new LinkedHashMap<>();
        budgets.put("configs.default", budget);
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith("resilience4j.timelimiter.instances.")
                    && name.endsWith(".timeout-duration")) {
                budgets.put(name, parse(stripPlaceholder(properties.getProperty(name), "0s")));
            }
        }

        // Nomme chaque offenseur plutot que de rendre un booleen : un echec doit dire
        // laquelle des 70 routes a ete declaree trop courte.
        assertThatCode(() -> GatewayTimeoutOrderingValidator.verify(readTimeout, budgets))
            .as("budgets lus dans la configuration livree : %s", budgets)
            .doesNotThrowAnyException();
    }

    /**
     * Le contexte complet démarre : le garde-fou est un bean, et il doit laisser passer
     * la configuration du classpath de test.
     *
     * <p>{@code yeyamo.gateway.timeouts.validate=true} est posé explicitement ici, parce
     * que {@code src/test/resources/application.properties} le coupe pour les tests qui
     * inversent volontairement l'ordre.</p>
     */
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = {
                "yeyamo.gateway.timeouts.validate=true",
                "yeyamo.gateway.httpclient.read-timeout=18s",
                "resilience4j.timelimiter.configs.default.timeout-duration=20s",
            })
    @org.junit.jupiter.api.Nested
    class WhenTheOrderingHolds {
        @Test
        @DisplayName("La Gateway démarre quand l'ordre est respecté")
        void theGatewayStarts() {
            // Le démarrage du contexte EST l'assertion : afterPropertiesSet() lève
            // sinon, et le contexte échoue.
            assertThat(true).isTrue();
        }
    }

    // ---- outils -----------------------------------------------------------

    private static Properties shippedProperties() throws IOException {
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

    private static Map<String, Duration> budgets(String firstKey, Duration first,
            String secondKey, Duration second) {
        Map<String, Duration> budgets = new LinkedHashMap<>();
        budgets.put(firstKey, first);
        budgets.put(secondKey, second);
        return budgets;
    }

    private static Duration defaulted(Properties properties, String key, String fallback) {
        String raw = properties.getProperty(key);
        assertThat(raw).as("%s doit etre declare dans api-gateway.properties", key).isNotNull();
        return parse(stripPlaceholder(raw, fallback));
    }

    /** {@code ${GATEWAY_READ_TIMEOUT:18s}} → {@code 18s}. */
    private static String stripPlaceholder(String raw, String fallback) {
        String value = raw.trim();
        if (!value.startsWith("${")) {
            return value;
        }
        int colon = value.indexOf(':');
        if (colon < 0 || !value.endsWith("}")) {
            return fallback;
        }
        return value.substring(colon + 1, value.length() - 1).trim();
    }

    private static Duration parse(String value) {
        String trimmed = value.trim();
        if (trimmed.startsWith("P")) {
            return Duration.parse(trimmed);
        }
        if (trimmed.endsWith("ms")) {
            return Duration.ofMillis(Long.parseLong(trimmed.substring(0, trimmed.length() - 2)));
        }
        if (trimmed.endsWith("s")) {
            return Duration.ofSeconds(Long.parseLong(trimmed.substring(0, trimmed.length() - 1)));
        }
        if (trimmed.endsWith("m")) {
            return Duration.ofMinutes(Long.parseLong(trimmed.substring(0, trimmed.length() - 1)));
        }
        return Duration.ofMillis(Long.parseLong(trimmed));
    }
}
