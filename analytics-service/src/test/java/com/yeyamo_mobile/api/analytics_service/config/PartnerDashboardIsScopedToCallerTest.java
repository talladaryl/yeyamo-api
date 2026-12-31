package com.yeyamo_mobile.api.analytics_service.config;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.bind.annotation.PathVariable;

import com.yeyamo_mobile.api.analytics_service.controller.AnalyticsController;
import com.yeyamo_mobile.api.analytics_service.dto.PartnerDashboardSummary;
import com.yeyamo_mobile.api.analytics_service.models.PartnerDimension;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.service.AnalyticsEventLogQueryService;
import com.yeyamo_mobile.api.analytics_service.service.AnalyticsQueryService;

/**
 * Le tableau de bord ne montre que les chiffres du partenaire connecte
 * (G4 R76, point 4).
 *
 * <p>La garantie demandee n'est pas « l'acces est verifie » mais « le partenaire
 * vient du jeton, jamais d'un parametre client ». Ce test verifie donc les deux
 * faces : qu'un autre compte ne recoit rien, ET qu'il n'existe aucun parametre
 * par lequel il pourrait nommer un dossier.</p>
 */
class PartnerDashboardIsScopedToCallerTest {

    private static final String OWNER_OF_PARTNER = "5";
    private static final String OTHER_ACCOUNT = "57";
    private static final UUID PARTNER_ID = UUID.fromString("d37633a9-3547-461a-9c93-b40b49f0649c");

    private final PartnerDimensionRepository partners = mock(PartnerDimensionRepository.class);
    private final AnalyticsQueryService queries = mock(AnalyticsQueryService.class);

    PartnerDashboardIsScopedToCallerTest() {
        PartnerDimension dimension = new PartnerDimension();
        dimension.setPartnerId(PARTNER_ID);
        dimension.setOwnerUserId(OWNER_OF_PARTNER);
        when(partners.findByOwnerUserId(OWNER_OF_PARTNER)).thenReturn(Optional.of(dimension));
        when(partners.findByOwnerUserId(OTHER_ACCOUNT)).thenReturn(Optional.empty());
        when(queries.partnerDashboardSummary(any(), anyInt())).thenAnswer(call ->
                new PartnerDashboardSummary(call.getArgument(0), null, null, 30, "Africa/Douala",
                        2, 1, 3, java.math.BigDecimal.valueOf(2500), "XAF", 3, 2));
    }

    @Test
    void theOwnerOfTheFileReadsHisOwnFigures() {
        ResponseEntity<PartnerDashboardSummary> response = controller()
                .myPartnerDashboard(authenticated(OWNER_OF_PARTNER), 30);

        assertAll(
                () -> assertEquals(HttpStatus.OK, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(PARTNER_ID, response.getBody().partnerId()));
        verify(queries).partnerDashboardSummary(PARTNER_ID, 30);
    }

    @Test
    void account57NeverSeesTheFiguresOfAccount5() {
        ResponseEntity<PartnerDashboardSummary> response = controller()
                .myPartnerDashboard(authenticated(OTHER_ACCOUNT), 30);

        assertAll(
                () -> assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode()),
                () -> assertEquals(null, response.getBody()));
        // Et surtout : aucune lecture n'est meme TENTEE sur le dossier d'autrui.
        verify(queries, never()).partnerDashboardSummary(PARTNER_ID, 30);
    }

    @Test
    void anAccountWithoutAnyPartnerFileGetsNotFoundRatherThanAZeroedDashboard() {
        when(partners.findByOwnerUserId("1")).thenReturn(Optional.empty());

        ResponseEntity<PartnerDashboardSummary> response = controller()
                .myPartnerDashboard(authenticated("1"), 30);

        /*
         * Un tableau a zero affirmerait « vous n'avez rien vendu ». La verite
         * est « vous n'avez pas de dossier » : ce n'est pas le meme message.
         */
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void anAnonymousCallerResolvesToNoPartnerAtAll() {
        assertTrue(new CallerPartnerResolver(partners).partnerId(null).isEmpty());
    }

    @Test
    void theRouteTakesNoPartnerIdentifierAtAll() throws NoSuchMethodException {
        Method route = AnalyticsController.class.getMethod("myPartnerDashboard",
                Authentication.class, int.class);

        for (Parameter parameter : route.getParameters()) {
            assertFalse(parameter.isAnnotationPresent(PathVariable.class),
                    "aucun parametre de chemin sur le tableau de bord du partenaire connecte");
        }
        assertFalse(route.toString().contains("UUID"),
                "aucun identifiant de partenaire dans la signature de la route");
    }

    @Test
    void theRouteIsDeclaredOnMeAndReadsTheSubjectOfTheToken() throws IOException {
        String controller = withoutComments(Path.of("src", "main", "java", "com", "yeyamo_mobile",
                "api", "analytics_service", "controller", "AnalyticsController.java"));
        String resolver = withoutComments(Path.of("src", "main", "java", "com", "yeyamo_mobile",
                "api", "analytics_service", "config", "CallerPartnerResolver.java"));

        assertAll(
                () -> assertTrue(controller.contains("\"/partners/me/dashboard\""),
                        "la route du partenaire connecte existe"),
                () -> assertTrue(controller.contains("callerPartner.partnerId(authentication)"),
                        "elle resout le partenaire depuis le jeton"),
                () -> assertTrue(resolver.contains("authentication.getName()"),
                        "et le sujet du jeton est la SEULE source du dossier"),
                () -> assertFalse(resolver.contains("@RequestParam"),
                        "le resolveur ne lit aucun parametre de requete"));
    }

    @Test
    void theLiteralRouteWinsOverTheTemplatedOne() {
        /*
         * Un doute reel : /partners/me/dashboard cohabite avec
         * /partners/{partnerId}/dashboard, dont le gabarit attend un UUID. Si
         * le gabarit l'emportait, « me » partirait en conversion d'UUID et la
         * route rendrait 400 au lieu du tableau de bord. Le comparateur de
         * specificite de Spring tranche, et c'est lui qu'on interroge.
         */
        org.springframework.web.util.pattern.PathPatternParser parser =
                new org.springframework.web.util.pattern.PathPatternParser();
        org.springframework.web.util.pattern.PathPattern literal =
                parser.parse("/api/v1/analytics/partners/me/dashboard");
        org.springframework.web.util.pattern.PathPattern templated =
                parser.parse("/api/v1/analytics/partners/{partnerId}/dashboard");

        assertTrue(org.springframework.web.util.pattern.PathPattern.SPECIFICITY_COMPARATOR
                .compare(literal, templated) < 0,
                "la route litterale doit etre choisie avant celle a gabarit");
    }

    /**
     * Le texte du fichier SANS ses commentaires.
     *
     * <p>Sans ce nettoyage, un commentaire qui cite une tournure interdite fait
     * echouer la regle qui l'interdit -- le piege deja rencontre douze fois
     * dans ce lot.</p>
     */
    private String withoutComments(Path relative) throws IOException {
        return Files.readString(relative).replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)^\\s*//.*$", "");
    }

    private AnalyticsController controller() {
        return new AnalyticsController(queries, mock(AnalyticsEventLogQueryService.class),
                new CallerPartnerResolver(partners));
    }

    private Authentication authenticated(String subject) {
        return new UsernamePasswordAuthenticationToken(subject, "n/a",
                AuthorityUtils.createAuthorityList("ROLE_PARTNER"));
    }
}
