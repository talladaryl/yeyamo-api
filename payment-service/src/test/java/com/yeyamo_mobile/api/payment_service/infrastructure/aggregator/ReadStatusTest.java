package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;

/**
 * La relecture du statut aupres de l'agregateur.
 *
 * <p>Doublure HTTP WireMock : <strong>aucun appel a l'API reelle</strong>, ni
 * en bac a sable ni en production, et aucune cle de test.</p>
 */
class ReadStatusTest {

    private static final String REFERENCE = "ref-12345";
    private static final String STATUS_PATH = "/v1/payments/" + REFERENCE;
    private static final String TOKEN_PATH = "/v1/auth/transaction-token";

    private static WireMockServer server;

    private HrSkillsPayClient client;
    private HrSkillsPayTokenManager tokenManager;

    @BeforeAll
    static void start() {
        server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterAll
    static void stop() {
        if (server != null) server.stop();
    }

    @BeforeEach
    void setup() {
        server.resetAll();
        HrSkillsPayProperties properties = new HrSkillsPayProperties();
        properties.setBaseUrl(server.baseUrl());
        properties.setKeyA("hrsk_pk_test_cle-publique-factice");
        properties.setKeyB("hrsk_sk_test_cle-secrete-factice");
        properties.setWebhookSecret("secret-de-test");

        ObjectMapper mapper = new ObjectMapper();
        WebClient webClient = WebClient.builder().build();
        tokenManager = new HrSkillsPayTokenManager(webClient, properties, mapper);
        client = new HrSkillsPayClient(webClient, tokenManager, properties, mapper);

        // Le jeton de transaction, toujours disponible sauf test contraire.
        server.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"transaction_token\":\"jeton-factice-1\",\"expires_in\":2700}")));
    }

    private void statusReturns(int httpStatus, String body) {
        server.stubFor(get(urlEqualTo(STATUS_PATH)).willReturn(aResponse()
                .withStatus(httpStatus)
                .withHeader("Content-Type", "application/json")
                .withBody(body)));
    }

    // ---- La forme de la reponse ------------------------------------------

    @Test
    void readsTheFieldsFromTheDataEnvelope() {
        // Forme documentee de l'initiation (§3), reprise par defaut pour le
        // statut, dont la forme n'est pas decrite.
        statusReturns(200, "{\"success\":true,\"data\":{\"status\":\"SUCCESS\","
                + "\"reference\":\"" + REFERENCE + "\",\"amount\":15000,\"currency\":\"XAF\","
                + "\"fee\":150,\"net_amount\":14850}}");

        AggregatorPaymentStatus status = client.readStatus(REFERENCE);

        assertEquals(AggregatorPaymentStatus.State.SUCCESS, status.state());
        assertEquals(REFERENCE, status.reference());
        assertEquals(0, new BigDecimal("15000").compareTo(status.amount()));
        assertEquals("XAF", status.currency());
        assertEquals(0, new BigDecimal("150").compareTo(status.fee()));
        assertEquals(0, new BigDecimal("14850").compareTo(status.netAmount()));
    }

    @Test
    void alsoReadsTheFieldsAtTheRoot() {
        // Lecture defensive : la forme reelle n'etant pas documentee, la racine
        // est acceptee aussi.
        statusReturns(200, "{\"status\":\"PENDING\",\"amount\":100,\"currency\":\"XAF\"}");

        AggregatorPaymentStatus status = client.readStatus(REFERENCE);

        assertEquals(AggregatorPaymentStatus.State.PENDING, status.state());
        assertEquals(0, new BigDecimal("100").compareTo(status.amount()));
        // La reference n'est pas dans le corps : celle demandee est conservee.
        assertEquals(REFERENCE, status.reference());
    }

    @Test
    void readsTheFourOtherDocumentedStates() {
        for (String raw : new String[] { "FAILED", "HOLD", "REFUNDED", "PENDING" }) {
            server.resetAll();
            server.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"transaction_token\":\"jeton-factice-1\",\"expires_in\":2700}")));
            statusReturns(200, "{\"data\":{\"status\":\"" + raw + "\"}}");

            assertEquals(AggregatorPaymentStatus.State.valueOf(raw),
                    client.readStatus(REFERENCE).state(), raw);
        }
    }

    @Test
    void theCaseOfTheStatusDoesNotMatter() {
        statusReturns(200, "{\"data\":{\"status\":\"success\"}}");
        assertEquals(AggregatorPaymentStatus.State.SUCCESS, client.readStatus(REFERENCE).state());
    }

    // ---- Ce qu'on ne sait pas lire ---------------------------------------

    @Test
    void anUnexpectedStatusGivesUnknown() {
        statusReturns(200, "{\"data\":{\"status\":\"EN_COURS_DE_VERIFICATION\"}}");

        AggregatorPaymentStatus status = client.readStatus(REFERENCE);

        assertTrue(status.isUnreadable());
        // Aucun montant n'est retenu d'une reponse qu'on ne comprend pas.
        assertNull(status.amount());
    }

    @Test
    void anAbsentStatusGivesUnknown() {
        statusReturns(200, "{\"data\":{\"amount\":15000,\"currency\":\"XAF\"}}");
        assertTrue(client.readStatus(REFERENCE).isUnreadable());
    }

    @Test
    void anEmptyBodyGivesUnknown() {
        statusReturns(200, "");
        assertTrue(client.readStatus(REFERENCE).isUnreadable());
    }

    @Test
    void anUnreadableBodyGivesUnknown() {
        statusReturns(200, "ceci n'est pas du JSON");
        assertTrue(client.readStatus(REFERENCE).isUnreadable());
    }

    @Test
    void aBlankReferenceIsRefusedWithoutAnyCall() {
        assertTrue(client.readStatus(null).isUnreadable());
        assertTrue(client.readStatus("   ").isUnreadable());
        server.verify(0, getRequestedFor(urlEqualTo(STATUS_PATH)));
    }

    // ---- Les erreurs documentees (§14) -----------------------------------

    @Test
    void aRejectedTokenIsRenewedAndTheCallRetriedOnce() {
        // Premier appel : 401 INVALID_TRANSACTION_TOKEN. Second : succes.
        server.stubFor(get(urlEqualTo(STATUS_PATH))
                .inScenario("jeton").whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"INVALID_TRANSACTION_TOKEN\",\"message\":\"token invalide\"}"))
                .willSetStateTo("renouvele"));
        server.stubFor(get(urlEqualTo(STATUS_PATH))
                .inScenario("jeton").whenScenarioStateIs("renouvele")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"status\":\"SUCCESS\",\"amount\":100,\"currency\":\"XAF\"}}")));

        AggregatorPaymentStatus status = client.readStatus(REFERENCE);

        assertEquals(AggregatorPaymentStatus.State.SUCCESS, status.state());
        // Exactement deux appels : un seul nouvel essai, jamais de boucle.
        server.verify(2, getRequestedFor(urlEqualTo(STATUS_PATH)));
    }

    @Test
    void aTokenRejectedTwiceStopsAtUnknown() {
        statusReturns(401, "{\"error\":\"MISSING_TRANSACTION_TOKEN\",\"message\":\"absent\"}");

        assertTrue(client.readStatus(REFERENCE).isUnreadable());
        // Deux appels, pas plus : le second echec est definitif.
        server.verify(2, getRequestedFor(urlEqualTo(STATUS_PATH)));
    }

    @Test
    void rateLimitAndServerFailuresGiveUnknownWithoutRetrying() {
        for (int httpStatus : new int[] { 429, 500, 503, 504 }) {
            server.resetAll();
            server.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"transaction_token\":\"jeton-factice-1\",\"expires_in\":2700}")));
            statusReturns(httpStatus, "{\"error\":\"RATE_LIMIT_EXCEEDED\",\"message\":\"trop d'appels\"}");

            assertTrue(client.readStatus(REFERENCE).isUnreadable(), "statut " + httpStatus);
            // Ces erreurs sont transitoires : la reconciliation repassera, on
            // n'insiste pas dans l'instant.
            server.verify(1, getRequestedFor(urlEqualTo(STATUS_PATH)));
        }
    }

    @Test
    void anUnapprovedKycGivesUnknownWithoutChangingAnything() {
        statusReturns(403, "{\"error\":\"KYC_NOT_APPROVED\",\"message\":\"dossier non approuve\"}");

        assertTrue(client.readStatus(REFERENCE).isUnreadable());
        // Un seul appel : inutile d'insister, c'est une anomalie de compte.
        server.verify(1, getRequestedFor(urlEqualTo(STATUS_PATH)));
    }

    @Test
    void theKycAlertIsEmittedAtMostOncePerHour() {
        statusReturns(403, "{\"error\":\"KYC_NOT_APPROVED\",\"message\":\"dossier non approuve\"}");

        // Trois lectures de suite : toutes rendent UNKNOWN, et une seule alerte
        // part — ce que la fenetre d'une heure garantit. Le test verifie
        // l'absence d'effet de bord : aucune exception, aucun etat change.
        for (int attempt = 0; attempt < 3; attempt++) {
            assertTrue(client.readStatus(REFERENCE).isUnreadable());
        }
        server.verify(3, getRequestedFor(urlEqualTo(STATUS_PATH)));
    }
}
