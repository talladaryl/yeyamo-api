package com.yeyamo_mobile.api.api_gateway.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.stereotype.Component;

/**
 * Refuse de démarrer si le délai du client HTTP n'est pas strictement sous celui du
 * TimeLimiter.
 *
 * <p>C'est l'invariant décrit par {@link GatewayHttpClientProperties} : HttpClient5 doit
 * perdre la course contre Resilience4j. S'il la gagne, il avorte l'échange lui-même et
 * rend la connexion au pool. Si c'est le TimeLimiter qui la gagne, il annule le fil
 * ouvrier et laisse une connexion louée que {@code RestClientProxyExchange.exchange(fn,
 * false)} ne referme jamais : les connexions fuitent jusqu'à épuisement du pool, et la
 * Gateway répond alors {@code CONNECTION_POOL_EXHAUSTED} sur <strong>toutes</strong> les
 * routes.</p>
 *
 * <p>Ce défaut est insidieux : il ne se voit pas à la lecture d'un fichier de
 * configuration, il n'apparaît qu'en charge, et il se manifeste loin de sa cause. D'où
 * ce contrôle au démarrage, et non une simple consigne en commentaire — une consigne ne
 * survit pas à la première surcharge par variable d'environnement.</p>
 *
 * <p>Désactivable par {@code yeyamo.gateway.timeouts.validate=false}, et c'est ce que
 * fait le classpath de test : plusieurs tests inversent volontairement l'ordre pour
 * exercer le chemin du TimeLimiter et du repli.</p>
 */
@Component
@ConditionalOnProperty(prefix = "yeyamo.gateway.timeouts", name = "validate",
        havingValue = "true", matchIfMissing = true)
public class GatewayTimeoutOrderingValidator implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(GatewayTimeoutOrderingValidator.class);

    private static final String DEFAULT_CONFIG_KEY =
            "resilience4j.timelimiter.configs.default.timeout-duration";
    private static final String INSTANCE_PREFIX = "resilience4j.timelimiter.instances.";
    private static final String INSTANCE_SUFFIX = ".timeout-duration";

    /**
     * Le défaut de Resilience4j quand aucune valeur n'est déclarée
     * ({@code TimeLimiterConfig.Builder}). Il est pris en compte explicitement : une
     * configuration qui oublie la clé n'est pas une configuration sans contrainte,
     * c'est une contrainte d'une seconde — bien plus courte que le délai de lecture.
     */
    private static final Duration RESILIENCE4J_DEFAULT = Duration.ofSeconds(1);

    private final ConfigurableEnvironment environment;
    private final GatewayHttpClientProperties httpClient;

    public GatewayTimeoutOrderingValidator(ConfigurableEnvironment environment,
            GatewayHttpClientProperties httpClient) {
        this.environment = environment;
        this.httpClient = httpClient;
    }

    @Override
    public void afterPropertiesSet() {
        verify(httpClient.getReadTimeout(), timeLimiterBudgets(environment));
    }

    /**
     * Applique la règle, et explique précisément ce qui la rompt.
     *
     * @throws IllegalStateException si un budget est inférieur ou égal au délai de lecture
     */
    public static void verify(Duration readTimeout, Map<String, Duration> budgets) {
        for (Map.Entry<String, Duration> budget : budgets.entrySet()) {
            if (readTimeout.compareTo(budget.getValue()) < 0) {
                continue;
            }
            throw new IllegalStateException(
                    "Gateway timeout ordering violated: yeyamo.gateway.httpclient.read-timeout="
                            + readTimeout + " must be strictly below the Resilience4j TimeLimiter "
                            + budget.getKey() + "=" + budget.getValue()
                            + ". Raise the TimeLimiter or lower read-timeout; see "
                            + "GatewayTimeoutOrderingValidator for why this leaks connections.");
        }
        log.info("gateway_timeout_ordering_verified readTimeout={} budgets={}", readTimeout, budgets);
    }

    /**
     * Tous les budgets de TimeLimiter que l'environnement résolu déclare : celui par
     * défaut, et un par instance nommée.
     *
     * <p>Les clés sont énumérées depuis les sources de propriétés plutôt que lues une
     * par une, parce que le nom d'une instance est libre : il n'existe aucune liste à
     * interroger. Une instance déclarée par une source non énumérable échapperait à ce
     * contrôle ; aucune des sources de ce déploiement n'est dans ce cas.</p>
     */
    public static Map<String, Duration> timeLimiterBudgets(ConfigurableEnvironment environment) {
        Map<String, Duration> budgets = new LinkedHashMap<>();
        String declaredDefault = environment.getProperty(DEFAULT_CONFIG_KEY);
        budgets.put("configs.default",
                declaredDefault == null ? RESILIENCE4J_DEFAULT : duration(declaredDefault));

        for (PropertySource<?> source : environment.getPropertySources()) {
            if (!(source instanceof EnumerablePropertySource<?> enumerable)) {
                continue;
            }
            for (String name : enumerable.getPropertyNames()) {
                if (!name.startsWith(INSTANCE_PREFIX) || !name.endsWith(INSTANCE_SUFFIX)) {
                    continue;
                }
                String instance = name.substring(INSTANCE_PREFIX.length(),
                        name.length() - INSTANCE_SUFFIX.length());
                // Relu par l'environnement, et non pris sur la source : une source de
                // priorité supérieure peut remplacer la valeur, et c'est celle-là qui
                // s'appliquera.
                String value = environment.getProperty(name);
                if (value != null) {
                    budgets.putIfAbsent("instances." + instance, duration(value));
                }
            }
        }
        return budgets;
    }

    /** Accepte les deux écritures de Spring Boot : {@code 20s} et {@code PT20S}. */
    private static Duration duration(String value) {
        String trimmed = value.trim();
        if (trimmed.startsWith("P") || trimmed.startsWith("-P")) {
            return Duration.parse(trimmed);
        }
        if (trimmed.endsWith("ms")) {
            return Duration.ofMillis(Long.parseLong(trimmed.substring(0, trimmed.length() - 2).trim()));
        }
        if (trimmed.endsWith("s")) {
            return Duration.ofSeconds(Long.parseLong(trimmed.substring(0, trimmed.length() - 1).trim()));
        }
        if (trimmed.endsWith("m")) {
            return Duration.ofMinutes(Long.parseLong(trimmed.substring(0, trimmed.length() - 1).trim()));
        }
        return Duration.ofMillis(Long.parseLong(trimmed));
    }
}
