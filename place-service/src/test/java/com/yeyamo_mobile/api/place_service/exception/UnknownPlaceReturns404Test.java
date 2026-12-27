package com.yeyamo_mobile.api.place_service.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.place_service.dto.ErrorResponse;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AP 2.4 - Un lieu inconnu repond 404, et non 500.
 *
 * <p><strong>Le defaut corrige.</strong>
 * {@code GlobalExceptionHandler} declarait {@code @ExceptionHandler(Exception.class)}
 * comme seul filet : il attrapait donc aussi {@code ResponseStatusException}, la
 * classe de Spring dont le role est precisement de PORTER un statut.
 * {@code InternalPlaceSummaryController} leve un
 * {@code ResponseStatusException(NOT_FOUND, "PLACE_NOT_FOUND")} pour un lieu
 * inconnu ; l'appelant recevait {@code 500 INTERNAL_ERROR}.</p>
 *
 * <p><strong>Pourquoi cela comptait au-dela d'un code.</strong> Le defaut touchait
 * TOUTE route de ce service levant cette exception, et chaque 404 legitime
 * apparaissait comme une panne dans le journal -- ce qui noie les vraies.</p>
 *
 * <p>Ce test appelle le gestionnaire directement : c'est lui l'objet du defaut, et
 * un contexte Spring complet n'ajouterait rien a la demonstration.</p>
 */
class UnknownPlaceReturns404Test {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final WebRequest request = mock(WebRequest.class);

    @Test
    @DisplayName("un lieu inconnu repond 404 avec son code metier")
    void anunknownPlaceAnswers404WithItsBusinessCode() {
        when(request.getHeader("X-Correlation-Id")).thenReturn("corr-1");

        ResponseEntity<ErrorResponse> response = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "PLACE_NOT_FOUND"), request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("PLACE_NOT_FOUND", response.getBody().code());
        assertEquals("corr-1", response.getBody().correlationId());
    }

    @Test
    @DisplayName("les autres statuts portes sont respectes aussi")
    void theotherCarriedStatusesAreRespectedToo() {
        for (HttpStatus status : new HttpStatus[] { HttpStatus.FORBIDDEN, HttpStatus.CONFLICT,
                HttpStatus.BAD_REQUEST }) {
            ResponseEntity<ErrorResponse> response = handler.handleResponseStatus(
                    new ResponseStatusException(status, "PLACE_" + status.name()), request);

            assertEquals(status, response.getStatusCode(), "le statut porte doit etre rendu tel quel");
        }
    }

    /**
     * Une raison en texte libre ne devient PAS un code d'erreur.
     *
     * <p>Une raison peut nommer une ressource -- « Lieu 30603b89 introuvable ».
     * Elle ne doit ni servir de code, ni sortir dans le message.</p>
     */
    @Test
    @DisplayName("une raison en texte libre ne fuit pas dans la reponse")
    void afreeTextReasonDoesNotLeakIntoTheResponse() {
        UUID placeId = UUID.randomUUID();

        ResponseEntity<ErrorResponse> response = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Lieu " + placeId + " introuvable"), request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("NOT_FOUND", response.getBody().code(), "un texte libre n'est pas un code");
        assertFalse(response.getBody().message().contains(placeId.toString()),
                "l'identifiant demande ne doit pas revenir dans le message");
    }

    /** Le filet general reste en place pour tout le reste. */
    @Test
    @DisplayName("une exception imprevue reste un 500 INTERNAL_ERROR")
    void anunexpectedExceptionStaysA500() {
        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(
                new IllegalStateException("pilote hors service"), request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("INTERNAL_ERROR", response.getBody().code());
        assertFalse(response.getBody().message().contains("pilote"),
                "le message interne ne sort jamais");
    }

    /**
     * Le gestionnaire specifique passe AVANT le filet general.
     *
     * <p>Spring resout le gestionnaire le plus specifique ; ce test fige le fait
     * que les deux existent, parce que supprimer le specifique ramenerait le
     * defaut sans rien casser d'autre.</p>
     */
    @Test
    @DisplayName("les deux gestionnaires coexistent")
    void thetwoHandlersCoexist() throws Exception {
        assertTrue(GlobalExceptionHandler.class
                .getMethod("handleResponseStatus", ResponseStatusException.class, WebRequest.class)
                .isAnnotationPresent(org.springframework.web.bind.annotation.ExceptionHandler.class));
        assertTrue(GlobalExceptionHandler.class
                .getMethod("handleUnexpected", Exception.class, WebRequest.class)
                .isAnnotationPresent(org.springframework.web.bind.annotation.ExceptionHandler.class));
    }
}
