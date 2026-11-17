package com.yeyamo_mobile.api.ads_delivery_service.interfaces.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * The error contract of ads-delivery-service, exercised on a throw-away controller.
 *
 * <p>Standalone MockMvc on purpose: no Spring context, no database, so the
 * suite stays runnable on a memory-constrained machine.</p>
 */
class GlobalExceptionHandlerTests {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void anInvalidBodyAnswersValidationErrorWithTheOffendingField() throws Exception {
        mockMvc.perform(post("/probe/validate").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("X-Correlation-ID", "test-correlation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("name"))
                .andExpect(jsonPath("$.correlationId").value("test-correlation"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void anUnreadableBodyAnswersMalformedRequest() throws Exception {
        mockMvc.perform(post("/probe/validate").contentType(MediaType.APPLICATION_JSON).content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void aMissingResourceAnswersNotFound() throws Exception {
        mockMvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void anUnsupportedMethodAnswersMethodNotAllowed() throws Exception {
        mockMvc.perform(delete("/probe/boom"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void anUnexpectedFailureAnswersInternalErrorAndLeaksNothing() throws Exception {
        String payload = mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Une erreur interne est survenue"))
                .andReturn().getResponse().getContentAsString();
        // Neither the internal message nor a stack frame may reach the client.
        assertFalse(payload.contains("internal-secret"));
        assertFalse(payload.contains("java."));
    }

    @Test
    void aDeniedAccessAnswersForbidden() throws Exception {
        mockMvc.perform(get("/probe/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @RestController
    static class ProbeController {
        record Payload(@NotBlank String name) { }

        @PostMapping("/probe/validate")
        void validate(@Valid @RequestBody Payload payload) { }

        @GetMapping("/probe/missing")
        void missing() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/probe/missing", "missing");
        }

        @GetMapping("/probe/boom")
        void boom() {
            throw new IllegalStateException("internal-secret");
        }

        @GetMapping("/probe/denied")
        void denied() {
            throw new SecurityException("internal-secret");
        }
    }
}
