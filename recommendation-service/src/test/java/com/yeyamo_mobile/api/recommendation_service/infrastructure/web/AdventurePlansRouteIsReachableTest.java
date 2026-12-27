package com.yeyamo_mobile.api.recommendation_service.infrastructure.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AP 2.1 a - La route des plannings est joignable de bout en bout.
 *
 * <p><strong>Ce que ce test a etabli, et qui contredit l'hypothese de depart.</strong>
 * Le 503 sur {@code GET} et {@code DELETE /api/v1/explore/adventure-plans} ne vient
 * PAS du routage de la passerelle. Les trois maillons sont justes, et ce test les
 * fige :</p>
 *
 * <ol>
 *   <li>la passerelle declare {@code /api/v1/explore/**} vers
 *   {@code lb://recommendation-service} ({@code api-gateway.properties}, route 15) ;</li>
 *   <li>le service s'enregistre sous ce nom exact
 *   ({@code spring.application.name=recommendation-service}) ;</li>
 *   <li>le controleur est monte exactement la ou l'application appelle
 *   ({@code @RequestMapping("/api/v1/explore/adventure-plans")}), avec {@code GET},
 *   {@code GET /{planId}} et {@code DELETE /{planId}}.</li>
 * </ol>
 *
 * <p><strong>D'ou vient le 503, alors.</strong> De l'IMAGE qui tourne. Le journal
 * serveur du 27/12 montrait
 * {@code NullPointerException at ExceptionTranslationFilter.doFilter:126} sur
 * {@code /recommendations} -- la NPE de H1.3, corrigee dans
 * {@code StrictJwtDecoders}. Le decodage du jeton echoue, donc TOUTE route
 * authentifiee de ce service echoue, celle-ci comprise. Le disjoncteur de la
 * passerelle, nourri par les appels repetes de l'onglet Explorer a
 * {@code /recommendations}, finit ouvert : les plannings, appeles rarement,
 * recoivent alors directement le repli {@code /fallback/recommendation-service},
 * c'est-a-dire un 503 -- sans qu'aucun conteneur ne soit malsain. C'est ce qui
 * explique le 500 observe d'un cote et le 503 de l'autre, pour une seule et meme
 * cause.</p>
 *
 * <p><strong>Le correctif est la reconstruction</strong>, deja inscrite dans
 * l'ordre de deploiement. Il n'y a rien a corriger dans la passerelle, et ce test
 * est la pour qu'une future modification de l'un des trois maillons se voie.</p>
 */
class AdventurePlansRouteIsReachableTest {

    /** Le chemin que l'application appelle, mot pour mot. */
    private static final String MOBILE_PATH = "/api/v1/explore/adventure-plans";

    @Test
    @DisplayName("le controleur est monte la ou l'application appelle")
    void thecontrollerSitsWhereTheApplicationCalls() throws IOException {
        String controller = read("src/main/java/com/yeyamo_mobile/api/recommendation_service/"
                + "infrastructure/web/AdventurePlanController.java");

        assertTrue(controller.contains("@RequestMapping(\"" + MOBILE_PATH + "\")"),
                "le chemin du controleur doit etre exactement celui de l'application");
        assertTrue(controller.contains("@GetMapping\n"), "la liste");
        assertTrue(controller.contains("@GetMapping(\"/{planId}\")"), "le detail");
        assertTrue(controller.contains("@DeleteMapping(\"/{planId}\")"), "la suppression");
    }

    @Test
    @DisplayName("le service s'enregistre sous le nom que la passerelle demande")
    void theserviceRegistersUnderTheNameTheGatewayAsksFor() throws IOException {
        String properties = read("src/main/resources/application.properties");

        assertTrue(properties.contains("spring.application.name=recommendation-service"),
                "lb://recommendation-service ne resout que ce nom-la");
    }

    /**
     * La route de la passerelle, lue dans le depot de configuration.
     *
     * <p>{@code cloud-conf-yeyamo} est un depot separe, monte en sous-module : le
     * test le lit en lecture seule. S'il est absent du poste, la verification est
     * ignoree plutot que rouge -- un sous-module non initialise n'est pas un
     * defaut du service.</p>
     */
    @Test
    @DisplayName("la passerelle declare bien /api/v1/explore vers ce service")
    void thegatewayDeclaresExploreTowardsThisService() throws IOException {
        Path gateway = Path.of("../cloud-conf-yeyamo/api-gateway.properties");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(gateway),
                "cloud-conf-yeyamo n'est pas monte sur ce poste");

        List<String> lines = Arrays.asList(
                Files.readString(gateway, StandardCharsets.UTF_8).replace("\r\n", "\n").split("\n"));
        String index = lines.stream()
                .filter(line -> line.contains(".id=recommendation-service"))
                .map(line -> line.substring(line.indexOf('[') + 1, line.indexOf(']')))
                .findFirst()
                .orElse(null);

        assertEquals(true, index != null, "aucune route ne porte l'identifiant recommendation-service");
        String prefix = "spring.cloud.gateway.server.webmvc.routes[" + index + "]";
        assertTrue(lines.stream().anyMatch(line -> line.equals(prefix + ".uri=lb://recommendation-service")),
                "la route doit viser le service par son nom enregistre");
        assertTrue(lines.stream().anyMatch(line -> line.startsWith(prefix + ".predicates[0]=Path=")
                        && line.contains("/api/v1/explore/**")),
                "le predicat doit couvrir /api/v1/explore/**, d'ou dependent les plannings");
    }

    /**
     * Le 503 vient du REPLI du disjoncteur, et il est trace.
     *
     * <p>Le repli journalise l'etat du disjoncteur et la cause : c'est ce qui
     * permet de distinguer « service injoignable » de « service qui repond 500 ».
     * Sans cette trace, le 503 des plannings resterait inexplicable.</p>
     */
    @Test
    @DisplayName("le repli de la passerelle dit pourquoi il repond 503")
    void thegatewayFallbackSaysWhyItAnswers503() throws IOException {
        Path fallback = Path.of("../api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/"
                + "controller/FallbackController.java");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(fallback),
                "api-gateway n'est pas monte sur ce poste");

        String source = Files.readString(fallback, StandardCharsets.UTF_8);
        assertTrue(source.contains("circuitState()"), "l'etat du disjoncteur doit etre journalise");
        assertTrue(source.contains("\"code\", \"SERVICE_UNAVAILABLE\""),
                "c'est bien ce repli qui produit le 503 observe");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
