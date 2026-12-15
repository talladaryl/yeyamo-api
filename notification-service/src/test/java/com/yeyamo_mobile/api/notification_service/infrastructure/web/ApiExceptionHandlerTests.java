package com.yeyamo_mobile.api.notification_service.infrastructure.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.NoSuchElementException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * C6b-2 X4 — un 4xx de notification-service sort bien en 4xx.
 *
 * <p>Les trois gestionnaires declaraient un parametre
 * {@code @RequestHeader("X-Correlation-Id")}, que Spring 7 ne sait pas resoudre
 * sur une methode {@code @ExceptionHandler} : le gestionnaire echouait
 * lui-meme et le service rendait 500 pour tout 400, 404 et 409. Ce test
 * l'aurait vu, et le garde ferme.</p>
 *
 * <p>MockMvc autonome, comme {@code GlobalExceptionHandlerTests} de
 * ads-delivery-service : aucun contexte Spring, aucune base, la suite reste
 * executable sur une machine contrainte.</p>
 */
class ApiExceptionHandlerTests {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("Une ressource inexistante répond 404, et non 500")
    void aMissingResourceAnswersNotFound() throws Exception {
        mockMvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Notification introuvable"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    @DisplayName("Une requête invalide répond 400")
    void anInvalidRequestAnswersBadRequest() throws Exception {
        mockMvc.perform(get("/probe/invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("Un état incohérent répond 409")
    void anInvalidStateAnswersConflict() throws Exception {
        mockMvc.perform(get("/probe/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    @DisplayName("L'identifiant de corrélation est celui du MDC, posé par le filtre de durcissement")
    void theCorrelationIdComesFromTheMdc() throws Exception {
        MDC.put("correlationId", "correlation-de-test");

        mockMvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.correlationId").value("correlation-de-test"));
    }

    @Test
    @DisplayName("Sans corrélation, le corps garde exactement la forme d'avant")
    void theCorrelationFieldBehavesAsBefore() throws Exception {
        mockMvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                // Avant le correctif, l'en-tete absent donnait `correlation == null`
                // et la valeur nulle n'etait pas serialisee. Le MDC vide donne
                // exactement le meme corps : aucun client ne voit de changement.
                .andExpect(jsonPath("$.correlationId").doesNotExist())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    /** Un contrôleur jetable, qui ne sert qu'à lever les trois exceptions traitées. */
    @RestController
    static final class ProbeController {
        @GetMapping("/probe/missing")
        String missing() {
            throw new NoSuchElementException("Notification introuvable");
        }

        @GetMapping("/probe/invalid")
        String invalid() {
            throw new IllegalArgumentException("Canal inconnu");
        }

        @GetMapping("/probe/conflict")
        String conflict() {
            throw new IllegalStateException("Notification déjà lue");
        }
    }
}
