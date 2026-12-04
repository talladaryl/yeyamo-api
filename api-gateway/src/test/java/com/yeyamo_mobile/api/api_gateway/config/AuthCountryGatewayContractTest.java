package com.yeyamo_mobile.api.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class AuthCountryGatewayContractTest {

    @Test
    void authAndCountriesUseLoadBalancedCircuitBreakerRoutes() throws IOException {
        var auth = GatewayRoutesFixture.route("auth-service");
        var countries = GatewayRoutesFixture.route("country-config-service");

        assertThat(auth)
                .containsEntry("uri", "lb://auth-service")
                .containsEntry("filters[0].args.id", "authService");
        assertThat(auth.get("predicates[0]")).startsWith("Path=/api/v1/auth/**");
        assertThat(countries)
                .containsEntry("uri", "lb://country-config-service")
                .containsEntry("filters[0].args.id", "countryConfigService");
        // Le chemin de tete, non la liste entiere : celle-ci s'est allongee des
        // zones administratives et des localites.
        assertThat(countries.get("predicates[0]")).startsWith("Path=/api/v1/countries/**");
    }

    private Path gatewayProperties() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int depth = 0; depth < 3 && current != null; depth++, current = current.getParent()) {
            Path candidate = current.resolve("cloud-conf-yeyamo/api-gateway.properties");
            if (Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("cloud-conf-yeyamo/api-gateway.properties not found");
    }
}
