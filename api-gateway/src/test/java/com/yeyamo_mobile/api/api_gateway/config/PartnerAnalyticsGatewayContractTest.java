package com.yeyamo_mobile.api.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T2-A 6. Le tableau de bord d'un partenaire passe la Gateway.
 *
 * <p><strong>Le defaut mesure.</strong>
 * {@code GET /api/v1/analytics/partners/{id}/dashboard} repondait 403 en 4 a
 * 130 ms, a chaque appel, pour un partenaire dont le dossier est {@code APPROVED}
 * et qui en est le proprietaire -- et analytics-service ne journalisait AUCUNE
 * exception, parce qu'il ne recevait jamais la requete. La regle
 * {@code /api/v1/analytics/**} reservait tout le prefixe a
 * {@code ADMIN}, {@code SUPER_ADMIN} et {@code MODERATOR}.</p>
 *
 * <p><strong>L'ordre est le contrat.</strong> Spring Security evalue les
 * {@code requestMatchers} dans leur ordre de DECLARATION : la regle des
 * partenaires ne vaut que si elle precede le fourre-tout d'administration. Ce
 * test echouerait si quelqu'un la deplacait apres, ce qui rendrait le 403
 * exactement comme avant.</p>
 *
 * <p>Il echouait avant la correction : la regle n'existait pas.</p>
 */
class PartnerAnalyticsGatewayContractTest {

    private static final Path SOURCE = Path.of("src", "main", "java", "com", "yeyamo_mobile",
            "api", "api_gateway", "config", "SecurityConfig.java");

    private static String securityRules() throws IOException {
        String source = Files.readString(SOURCE, StandardCharsets.UTF_8);
        /*
         * Les commentaires de ce lot citent la regle qu'ils remplacent : sans les
         * retirer, ce test trouverait ce qu'il cherche a ecarter.
         *
         * W.2 : l'ouverture est ancree au DEBUT DE LIGNE, et c'est la correction
         * d'un vrai piege. Ce fichier contient des motifs de chemin ecrits en
         * litteraux -- "/**" entre autres -- et une expression reguliere ne
         * distingue pas un "/*" dans une chaine d'un vrai debut de commentaire.
         * Elle appariait donc ce litteral avec la fin d'un commentaire situe plus
         * loin, et avalait au passage les regles que ce test verifie. Le defaut
         * etait latent : il a suffi d'ajouter un commentaire dans SecurityConfig
         * pour deplacer l'appariement et faire disparaitre la regle des
         * partenaires -- trois echecs d'un coup, dont un
         * StringIndexOutOfBounds. Tous les vrais commentaires de ce fichier
         * commencent une ligne ; aucun litteral de chemin ne le fait.
         */
        return source.replaceAll("(?sm)^[ \\t]*/\\*.*?\\*/", "")
                .lines()
                .filter(line -> !line.strip().startsWith("//"))
                .reduce("", (left, right) -> left + "\n" + right);
    }

    @Test
    @DisplayName("un partenaire est autorisé sur ses propres statistiques")
    void aPartnerIsAllowedOnItsOwnAnalytics() throws IOException {
        String rules = securityRules();

        assertThat(rules)
                .as("la règle doit exister")
                .contains("\"/api/v1/analytics/partners/**\"");
        int matcher = rules.indexOf("\"/api/v1/analytics/partners/**\"");
        String grant = rules.substring(matcher, Math.min(rules.length(), matcher + 200));
        assertThat(grant)
                .as("elle doit accorder le rôle PARTNER")
                .contains("hasAnyRole(\"PARTNER\"");
    }

    @Test
    @DisplayName("elle précède le fourre-tout d'administration, sinon elle ne sert à rien")
    void itPrecedesTheAdministrationCatchAll() throws IOException {
        String rules = securityRules();

        int partnerRule = rules.indexOf("\"/api/v1/analytics/partners/**\"");
        int adminCatchAll = rules.indexOf("\"/api/v1/admin/**\", \"/api/v1/analytics/**\"");

        assertThat(partnerRule).as("la règle des partenaires doit être déclarée").isGreaterThanOrEqualTo(0);
        assertThat(adminCatchAll).as("le fourre-tout d'administration doit être déclaré").isGreaterThan(0);
        assertThat(partnerRule)
                .as("Spring Security évalue dans l'ordre de déclaration : la règle spécifique doit venir avant")
                .isLessThan(adminCatchAll);
    }

    @Test
    @DisplayName("le reste du préfixe analytics reste réservé à l'administration")
    void theRestOfTheAnalyticsPrefixStaysAdministrative() throws IOException {
        String rules = securityRules();

        int adminCatchAll = rules.indexOf("\"/api/v1/admin/**\", \"/api/v1/analytics/**\"");
        String grant = rules.substring(adminCatchAll, Math.min(rules.length(), adminCatchAll + 200));
        assertThat(grant)
                .as("aucun rôle n'a été ajouté au fourre-tout")
                .contains("hasAnyRole(\"ADMIN\", \"SUPER_ADMIN\", \"MODERATOR\")");
        assertThat(grant).doesNotContain("PARTNER");
    }

    @Test
    @DisplayName("la route n'est pas devenue anonyme pour autant")
    void theRouteIsStillAuthenticated() throws IOException {
        String rules = securityRules();
        assertThat(rules)
                .as("aucune règle permitAll ne doit couvrir les statistiques")
                .doesNotContain("\"/api/v1/analytics/partners/**\").permitAll()");
    }
}
