package com.yeyamo_mobile.api.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AdminCampaignGatewayContractTest {
    @Test
    void campaignAdminRouteIsMoreSpecificAndPrioritized() throws IOException {
        var campaign = GatewayRoutesFixture.route("campaign-service");
        assertThat(campaign).containsEntry("order", "-100");
        assertThat(campaign.get("predicates[0]"))
                .startsWith("Path=/api/v1/campaigns/**,/api/v1/admin/campaigns/**");
        // Ici l'ordre de DECLARATION est bien le contrat : la Gateway Server MVC
        // arbitre par l'index, et la route specifique doit venir avant la
        // generale. L'assertion porte donc sur les index, mais ils sont RESOLUS
        // depuis les identifiants au lieu d'etre ecrits en dur.
        assertThat(GatewayRoutesFixture.indexOf("campaign-service"))
                .as("la route des campagnes doit preceder la route generale /admin/**")
                .isLessThan(GatewayRoutesFixture.indexOf("admin-service"));
    }

    @Test
    void convertsRolesScopesAndPermissionsWithoutDoublePrefixes() {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60),
                Map.of("alg", "none"), Map.of(
                        "sub", "42",
                        "roles", List.of("ADMIN"),
                        "scope", "campaign:approve campaign:read",
                        "scopes", List.of("campaign:reject"),
                        "permissions", List.of("users:suspend")));
        var authentication = new SecurityConfig().authoritiesConverter().convert(jwt);
        assertThat(authentication.getAuthorities()).extracting("authority").contains(
                "ROLE_ADMIN", "SCOPE_campaign:approve", "SCOPE_campaign:read",
                "SCOPE_campaign:reject", "PERMISSION_users:suspend");
    }

    @Test
    void platformUsersRouteTargetsAuthBeforeGenericAdmin() throws IOException {
        var platformUsers = GatewayRoutesFixture.route("auth-service-admin-platform-users");
        assertThat(platformUsers)
                .containsEntry("order", "-110")
                .containsEntry("uri", "lb://auth-service")
                .containsEntry("predicates[0]",
                        "Path=/api/v1/admin/platform-users/**,/api/v1/admin/platform-users");
        assertThat(GatewayRoutesFixture.indexOf("auth-service-admin-platform-users"))
                .isLessThan(GatewayRoutesFixture.indexOf("admin-service"));
    }

    @Test
    void xpLedgerRouteTargetsGamificationBeforeGenericAdmin() throws IOException {
        var gamification = GatewayRoutesFixture.route("gamification-service");
        assertThat(gamification)
                .containsEntry("order", "-100")
                .containsEntry("uri", "lb://gamification-service");
        assertThat(gamification.get("predicates[0]")).contains("/api/v1/admin/gamification/**");
        assertThat(GatewayRoutesFixture.indexOf("gamification-service"))
                .isLessThan(GatewayRoutesFixture.indexOf("admin-service"));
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
