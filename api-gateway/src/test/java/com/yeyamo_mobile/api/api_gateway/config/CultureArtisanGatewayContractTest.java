package com.yeyamo_mobile.api.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CultureArtisanGatewayContractTest {

    @Test
    void cultureAndArtisanRoutesUseTheirOwningServices() throws IOException {
        // Chaque route est retrouvee par son identifiant, puis on verifie LE
        // SERVICE qu'elle vise et LE CHEMIN qu'elle couvre -- ce qui est le
        // contrat. L'index ou elle se trouve n'en fait pas partie.
        assertRoute("culture-service", "lb://culture-service",
                "Path=/api/v1/culture/**,/api/v1/admin/culture/**");
        assertRoute("graph-service", "lb://graph-service",
                "Path=/api/v1/culture-graph/**,/api/v1/admin/culture-graph/**");
        assertRoute("catalog-artworks", "lb://catalog-service",
                "Path=/api/v1/artworks/**");
        assertRoute("catalog-artisan-artworks", "lb://catalog-service",
                "Path=/api/v1/artisans/*/artworks");
        assertRoute("partner-artisans", "lb://partner-service",
                "Path=/api/v1/artisans/**,/api/v1/admin/artisans/**,/api/v1/artisan-specialties/**,/api/v1/partners/me/artisan-profile");
        assertRoute("commerce-artwork-orders", "lb://commerce-service",
                "Path=/api/v1/artwork-orders/**,/api/v1/artisan/orders/**");
        assertRoute("commerce-artwork-offers", "lb://commerce-service",
                "Path=/api/v1/artwork-offers/**");
    }

    private static void assertRoute(String id, String uri, String predicate) throws IOException {
        var route = GatewayRoutesFixture.route(id);
        assertThat(route).as("route %s", id).containsEntry("uri", uri);
        // `startsWith` et non `isEqualTo` : la liste des chemins d'une route
        // s'allonge -- des variantes sans joker y ont ete ajoutees pour que
        // `/api/v1/artworks` corresponde autant que `/api/v1/artworks/x`. Le
        // contrat est le chemin de TETE, pas la liste entiere.
        assertThat(route.get("predicates[0]")).as("chemin de %s", id).startsWith(predicate);
    }

    @Test
    void specialisedRateLimitValuesAreConfigured() throws IOException {
        String properties = Files.readString(gatewayProperties());
        assertThat(properties).contains("security.rate-limit.culture.upload-audio.requests")
                .contains("security.rate-limit.culture.upload-artwork.requests")
                .contains("security.rate-limit.culture.contributions.requests")
                .contains("security.rate-limit.culture.translations.requests")
                .contains("security.rate-limit.culture.quiz-attempts.requests")
                .contains("security.rate-limit.culture.orders.requests")
                .contains("security.rate-limit.culture.reporting.requests");
    }

    @Test
    void circuitBreakerUsesMvcIdArgumentForEveryConfiguredRoute() throws IOException {
        assertThat(GatewayRoutesFixture.route("graph-service"))
                .containsEntry("filters[0].args.id", "graphServiceCircuitBreaker");
        // `args.name` est le reglage de la gateway REACTIVE : il serait ignore ici,
        // en silence, et la route n'aurait aucun disjoncteur.
        assertThat(GatewayRoutesFixture.text()).doesNotContain("filters[0].args.name=");
    }

    private Path gatewayProperties() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int depth = 0; depth < 3 && current != null; depth++, current = current.getParent()) {
            Path candidate = current.resolve("cloud-conf-yeyamo/api-gateway.properties");
            if (Files.exists(candidate)) return candidate;
        }
        throw new IllegalStateException("cloud-conf-yeyamo/api-gateway.properties not found");
    }
}
