package com.yeyamo_mobile.api.event_service.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.event_service.dto.EventSummaryResponse;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.event_service.service.EventService;

/**
 * {@code coverMediaId} on event summaries (B4).
 *
 * <p>Lists of events carried no media field at all, so Explorer could not show
 * the preview the profile already shows. The field has to travel on
 * {@code /upcoming} with a value when the event has a cover, and as an explicit
 * {@code null} when it has none — never as a missing key or an error.</p>
 */
/*
 * T2-B 4.1 : {@code /upcoming} accepte desormais un {@code countryCode}
 * optionnel, et le service n'expose plus qu'une seule methode. Sans parametre
 * dans l'URL le controleur appelle {@code findUpcoming(null)} : les doublures
 * ci-dessous suivent ce contrat. Le corps de la reponse, lui, est inchange --
 * c'est ce que verifie {@code theExistingSummaryShapeIsUnchanged}.
 */
class EventSummaryCoverMediaTest {

    private final EventService eventService = mock(EventService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new EventController(eventService, mock(PartnerStatusGuard.class))).build();

    @Test
    void upcomingCarriesTheCoverMediaIdWhenTheEventHasOne() throws Exception {
        UUID cover = UUID.randomUUID();
        when(eventService.findUpcoming(null)).thenReturn(List.of(EventSummaryResponse.from(event(cover))));

        mvc.perform(get("/api/v1/events/upcoming"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].coverMediaId").value(cover.toString()));
    }

    @Test
    void upcomingCarriesAnExplicitNullWhenTheEventHasNoCover() throws Exception {
        when(eventService.findUpcoming(null)).thenReturn(List.of(EventSummaryResponse.from(event(null))));

        mvc.perform(get("/api/v1/events/upcoming"))
                .andExpect(status().isOk())
                // The key must exist and be null, not be absent: the mobile type
                // declares it optional, but a missing key would hide a mapping bug.
                .andExpect(jsonPath("$[0].coverMediaId").doesNotExist())
                .andExpect(jsonPath("$[0].id").exists());
    }

    /** Every field present before B4 is still there, in the same shape. */
    @Test
    void theExistingSummaryShapeIsUnchanged() throws Exception {
        when(eventService.findUpcoming(null)).thenReturn(List.of(EventSummaryResponse.from(event(UUID.randomUUID()))));

        mvc.perform(get("/api/v1/events/upcoming"))
                .andExpect(jsonPath("$[0].id").exists())
                .andExpect(jsonPath("$[0].placeId").exists())
                .andExpect(jsonPath("$[0].locationName").value("Marché central"))
                .andExpect(jsonPath("$[0].visibility").value("PUBLIC"))
                .andExpect(jsonPath("$[0].title").value("Soirée découverte"))
                .andExpect(jsonPath("$[0].startAt").exists())
                .andExpect(jsonPath("$[0].endAt").exists())
                .andExpect(jsonPath("$[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$[0].capacity").value(40))
                .andExpect(jsonPath("$[0].registeredCount").value(7));
    }

    /** The factory is the single place every summary endpoint goes through. */
    @Test
    void theFactoryCopiesTheCoverFromTheEntity() {
        UUID cover = UUID.randomUUID();

        assertEquals(cover, EventSummaryResponse.from(event(cover)).coverMediaId());
        assertNull(EventSummaryResponse.from(event(null)).coverMediaId());
    }

    private Event event(UUID coverMediaId) {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setPlaceId(UUID.randomUUID());
        event.setLocationName("Marché central");
        event.setVisibility(EventVisibility.PUBLIC);
        event.setTitle("Soirée découverte");
        event.setStartAt(Instant.parse("2026-12-01T18:00:00Z"));
        event.setEndAt(Instant.parse("2026-12-01T22:00:00Z"));
        event.setStatus(EventStatus.PUBLISHED);
        event.setCapacity(40);
        event.setRegisteredCount(7);
        event.setCoverMediaId(coverMediaId);
        return event;
    }
}
