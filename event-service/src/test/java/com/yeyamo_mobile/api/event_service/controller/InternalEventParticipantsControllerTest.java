package com.yeyamo_mobile.api.event_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Internal participants endpoint (C1 §1): the roster messaging-service reads to
 * build and repair an outing group.
 */
class InternalEventParticipantsControllerTest {

    private static final String TOKEN = "internal-token-for-tests";

    private final EventRepository events = mock(EventRepository.class);
    private final EventRegistrationRepository registrations = mock(EventRegistrationRepository.class);

    private UUID eventId;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        eventId = UUID.randomUUID();
        mvc = MockMvcBuilders
                .standaloneSetup(new InternalEventParticipantsController(events, registrations, TOKEN))
                .build();
        Event event = new Event();
        event.setId(eventId);
        event.setOwnerUserId("organizer-1");
        when(events.findById(eventId)).thenReturn(Optional.of(event));
    }

    @Test
    void returnsTheOrganizerAndTheActiveParticipantsWithAValidToken() throws Exception {
        when(registrations.findActiveUserIdsByEventId(eventId, RegistrationStatus.CANCELLED))
                .thenReturn(List.of("participant-2", "participant-3"));

        mvc.perform(get("/internal/events/{id}/participants", eventId).header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.organizerUserId").value("organizer-1"))
                .andExpect(jsonPath("$.participantUserIds.length()").value(2))
                .andExpect(jsonPath("$.participantUserIds[0]").value("participant-2"));
    }

    @Test
    void refusesWithoutAToken() throws Exception {
        mvc.perform(get("/internal/events/{id}/participants", eventId))
                .andExpect(status().isForbidden());

        verify(registrations, never()).findActiveUserIdsByEventId(any(), any());
    }

    @Test
    void refusesWithTheWrongToken() throws Exception {
        mvc.perform(get("/internal/events/{id}/participants", eventId).header("X-Internal-Token", "guessed"))
                .andExpect(status().isForbidden());

        verify(registrations, never()).findActiveUserIdsByEventId(any(), any());
    }

    /**
     * Cancellations are excluded by the query, which the controller must ask
     * for by passing CANCELLED as the excluded status — not by filtering after
     * the fact.
     */
    @Test
    void excludesCancelledRegistrations() throws Exception {
        when(registrations.findActiveUserIdsByEventId(eventId, RegistrationStatus.CANCELLED))
                .thenReturn(List.of("participant-2"));

        mvc.perform(get("/internal/events/{id}/participants", eventId).header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participantUserIds.length()").value(1))
                .andExpect(jsonPath("$.participantUserIds[0]").value("participant-2"));

        verify(registrations).findActiveUserIdsByEventId(eq(eventId), eq(RegistrationStatus.CANCELLED));
    }

    @Test
    void answersNotFoundForAnUnknownEvent() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(events.findById(unknown)).thenReturn(Optional.empty());

        mvc.perform(get("/internal/events/{id}/participants", unknown).header("X-Internal-Token", TOKEN))
                .andExpect(status().isNotFound());
    }

    /** A service started without a token must not accept an empty header. */
    @Test
    void refusesEverythingWhenNoTokenIsConfigured() throws Exception {
        MockMvc unconfigured = MockMvcBuilders
                .standaloneSetup(new InternalEventParticipantsController(events, registrations, ""))
                .build();

        unconfigured.perform(get("/internal/events/{id}/participants", eventId).header("X-Internal-Token", ""))
                .andExpect(status().isForbidden());
    }
}
