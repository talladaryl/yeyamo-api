package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Refuse de demarrer en {@code live} si la configuration de l'agregateur est
 * incomplete.
 *
 * <p>Jusqu'ici, {@code payment.aggregator.*} valait la chaine vide par defaut
 * ({@link HrSkillsPayProperties}) et rien ne le verifiait : un deploiement sans
 * cle demarrait normalement, et chaque paiement echouait ensuite une fois
 * l'argent engage dans le parcours. Il vaut mieux ne pas demarrer.</p>
 *
 * <p>{@code ProductionPaymentProviderGuard} verifie une autre chose — que le
 * fournisseur simule n'est pas actif sous le profil {@code prod}. Les deux sont
 * complementaires : celui-ci porte sur les <strong>cles</strong> et sur
 * l'<strong>adresse</strong>, et s'applique des que le mode vaut {@code live},
 * independamment du profil Spring.</p>
 *
 * <p><strong>Aucune valeur n'est journalisee</strong> : seuls les noms des
 * variables manquantes apparaissent.</p>
 */
@Component
public class AggregatorModeGuard implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(AggregatorModeGuard.class);

    /**
     * Les prefixes documentes (§2) : le bac a sable et la production partagent
     * la meme URL, ce sont les cles qui changent.
     */
    private static final String LIVE_PUBLIC_PREFIX = "hrsk_pk_live_";
    private static final String LIVE_SECRET_PREFIX = "hrsk_sk_live_";

    private final HrSkillsPayProperties properties;

    /**
     * R2 lot B : les paiements sont-ils ouverts ? Faux en V1.
     *
     * <p>Quand ils sont fermes, exiger les cles de l'agregateur n'a aucun sens : rien ne
     * sera encaisse. Or {@code PAYMENT_AGGREGATOR_MODE=live} peut tres bien rester pose
     * dans l'environnement de production -- c'est une variable qu'on oublie, pas qu'on
     * retire. Sans ce controle, payment-service refuserait de demarrer pour reclamer des
     * cles dont il n'a pas l'usage, et la pile entiere resterait rouge.</p>
     */
    private final boolean paymentsEnabled;

    /**
      * Forme a un argument, conservee pour les tests existants.
      *
      * <p>Elle choisit <strong>explicitement</strong> {@code paymentsEnabled = true}, pour
      * leur garder le sens qu'ils avaient avant R2 : ils decrivent le controle du mode
      * {@code live}, et c'est bien ce controle qu'ils doivent continuer a verifier. Spring
      * n'appelle que le constructeur annote, qui recoit le drapeau reel.</p>
      */
    public AggregatorModeGuard(HrSkillsPayProperties properties) {
        this(properties, true);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AggregatorModeGuard(HrSkillsPayProperties properties,
            @org.springframework.beans.factory.annotation.Value("${yeyamo.payments.enabled:false}")
            boolean paymentsEnabled) {
        this.properties = Objects.requireNonNull(properties, "HrSkillsPayProperties est requis");
        this.paymentsEnabled = paymentsEnabled;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!paymentsEnabled) {
            // Ni exigence de cles, ni avertissement sur des cles `live` en bac a sable :
            // aucun appel ne partira vers l'agregateur.
            log.info("event=PAYMENT_AGGREGATOR_MODE mode={} payments=disabled "
                    + "(aucune cle exigee, aucun appel ne partira)", properties.getMode());
            return;
        }
        if (!properties.isLive()) {
            log.info("event=PAYMENT_AGGREGATOR_MODE mode={} (les cles ne sont pas exigees)",
                    properties.getMode());
            warnIfLiveKeysInSandbox();
            return;
        }

        List<String> missing = new ArrayList<>();
        if (blank(properties.getBaseUrl())) missing.add("PAYMENT_AGGREGATOR_BASE_URL");
        if (blank(properties.getKeyA())) missing.add("PAYMENT_AGGREGATOR_KEY_A");
        if (blank(properties.getKeyB())) missing.add("PAYMENT_AGGREGATOR_KEY_B");
        if (blank(properties.getWebhookSecret())) missing.add("PAYMENT_AGGREGATOR_WEBHOOK_SECRET");

        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "PAYMENT_AGGREGATOR_CONFIGURATION_INCOMPLETE: mode=live mais ces variables sont absentes : "
                            + String.join(", ", missing));
        }

        assertSecureBaseUrl(properties.getBaseUrl());
        assertLiveKeyPrefixes();

        log.info("event=PAYMENT_AGGREGATOR_MODE mode=live host={} (cles presentes et de type live)",
                hostOf(properties.getBaseUrl()));
    }

    /**
     * En {@code live}, les cles doivent etre des cles {@code live}.
     *
     * <p>Le bac a sable et la production d'HR-Skills Pay partagent **la meme
     * adresse** : seules les cles distinguent les deux. Rien dans l'URL ne
     * trahit donc une erreur, et un deploiement de production avec des cles de
     * test encaisserait des paiements fictifs tout en delivrant de vrais
     * billets. C'est le prefixe qui doit etre verifie.</p>
     *
     * <p>Seul le <strong>resultat</strong> de la verification est journalise :
     * ni la valeur, ni aucune partie de la valeur, pas meme le prefixe
     * constate.</p>
     */
    private void assertLiveKeyPrefixes() {
        List<String> wrong = new ArrayList<>();
        if (!properties.getKeyA().trim().startsWith(LIVE_PUBLIC_PREFIX)) {
            wrong.add("PAYMENT_AGGREGATOR_KEY_A (attendu : prefixe " + LIVE_PUBLIC_PREFIX + ")");
        }
        if (!properties.getKeyB().trim().startsWith(LIVE_SECRET_PREFIX)) {
            wrong.add("PAYMENT_AGGREGATOR_KEY_B (attendu : prefixe " + LIVE_SECRET_PREFIX + ")");
        }
        if (!wrong.isEmpty()) {
            throw new IllegalStateException(
                    "PAYMENT_AGGREGATOR_TEST_KEYS_IN_LIVE: mode=live mais ces cles ne sont pas des cles live : "
                            + String.join(", ", wrong));
        }
    }

    /**
     * En {@code sandbox}, une cle {@code live} est un avertissement.
     *
     * <p>On ne refuse pas le demarrage : un environnement de recette peut
     * legitimement viser la production en lecture. Mais c'est assez surprenant
     * pour etre dit.</p>
     */
    private void warnIfLiveKeysInSandbox() {
        boolean publicLive = properties.getKeyA().trim().startsWith(LIVE_PUBLIC_PREFIX);
        boolean secretLive = properties.getKeyB().trim().startsWith(LIVE_SECRET_PREFIX);
        if (publicLive || secretLive) {
            log.warn("event=PAYMENT_AGGREGATOR_LIVE_KEYS_IN_SANDBOX mode={} keyALive={} keyBLive={} "
                    + "(des cles de production sont configurees en bac a sable)",
                    properties.getMode(), publicLive, secretLive);
        }
    }

    /**
     * En {@code live}, l'adresse de l'agregateur doit etre en {@code https://}.
     *
     * <p>Les cles de production voyagent dans l'en-tete {@code Authorization} de
     * chaque appel : en clair, elles seraient lisibles sur le reseau.</p>
     */
    private void assertSecureBaseUrl(String baseUrl) {
        URI uri;
        try {
            uri = URI.create(baseUrl.trim());
        } catch (IllegalArgumentException malformed) {
            throw new IllegalStateException(
                    "PAYMENT_AGGREGATOR_BASE_URL_INVALID: PAYMENT_AGGREGATOR_BASE_URL n'est pas une URL valide");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalStateException(
                    "PAYMENT_AGGREGATOR_BASE_URL_INSECURE: en mode live, PAYMENT_AGGREGATOR_BASE_URL doit "
                            + "commencer par https://");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalStateException(
                    "PAYMENT_AGGREGATOR_BASE_URL_INVALID: PAYMENT_AGGREGATOR_BASE_URL ne porte aucun hote");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** L'hote seul : jamais le chemin, qui pourrait porter un identifiant. */
    private static String hostOf(String baseUrl) {
        try {
            String host = URI.create(baseUrl.trim()).getHost();
            return host == null ? "[INCONNU]" : host;
        } catch (IllegalArgumentException malformed) {
            return "[INVALIDE]";
        }
    }
}
