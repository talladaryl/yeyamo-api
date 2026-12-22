package com.yeyamo_mobile.api.catalog_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.yeyamo_mobile.api.catalog_service.infrastructure.client.PartnerAuthorizationUnavailableException;

/**
 * CP 6.3 — pourquoi « Impossible de publier l'oeuvre ».
 *
 * <p>Constat de Daryl : la publication d'une oeuvre echouait, sans jamais dire
 * pourquoi. Deux causes, superposees.</p>
 *
 * <ol>
 *   <li><strong>L'adresse</strong> : {@code PartnerArtworkAuthorizationClient}
 *       visait {@code http://partner-service:8101} par defaut -- et 8101 est
 *       media-service. catalog-service n'a aucune surcharge d'environnement dans
 *       le compose de production : le controle de droits interrogeait donc le
 *       mauvais service, recevait une erreur, et refusait TOUTE creation
 *       d'oeuvre. Corrige dans le meme lot (port 8087).</li>
 *   <li><strong>Le code de sortie</strong> : {@code requireOwner} leve une
 *       {@code SecurityException}, qu'AUCUN gestionnaire ne rattrapait. Elle
 *       sortait en 500 nu, dont le corps RFC 7807 ne porte que
 *       {@code "title": "Internal Server Error"} : l'application n'avait aucun
 *       code a traduire. C'est ce que ces tests figent.</li>
 * </ol>
 */
class ArtworkPublishRefusalTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("L'artisan d'un AUTRE partenaire est refuse en 403, avec son code")
    void anotherPartnersArtisanIsForbidden() {
        ResponseEntity<Map<String, Object>> response =
                handler.forbidden(new SecurityException("Partner artwork authorization denied"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("ARTWORK_PARTNER_FORBIDDEN", body(response).get("code"));
        // Le message parle a la personne, pas au journal.
        assertTrue(String.valueOf(body(response).get("message")).contains("artisan"));
    }

    @Test
    @DisplayName("Un service des partenaires injoignable rend 503, et non 403")
    void anUnreachablePartnerServiceIsNotARefusal() {
        ResponseEntity<Map<String, Object>> response = handler.authorizationUnavailable(
                new PartnerAuthorizationUnavailableException("Partner artwork authorization unavailable"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("UPSTREAM_UNAVAILABLE", body(response).get("code"));
    }

    @Test
    @DisplayName("Les deux cas restent distinguables : un refus n'est pas une panne")
    void refusalAndOutageDoNotShareACode() {
        String refusal = String.valueOf(body(handler.forbidden(new SecurityException("x"))).get("code"));
        String outage = String.valueOf(body(handler.authorizationUnavailable(
                new PartnerAuthorizationUnavailableException("y"))).get("code"));

        assertFalse(refusal.equals(outage), "l'application doit pouvoir dire si reessayer a un sens");
    }

    @Test
    @DisplayName("L'indisponibilite reste une SecurityException : aucune ecriture a l'aveugle")
    void theOutageStillBlocksTheWrite() {
        // Tout `catch (SecurityException)` deja ecrit continue de la rattraper :
        // c'est ce qui garantit qu'une panne du voisin n'ouvre pas la creation.
        assertTrue(SecurityException.class.isAssignableFrom(PartnerAuthorizationUnavailableException.class));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> body(ResponseEntity<Map<String, Object>> response) {
        return (Map<String, Object>) response.getBody();
    }
}
