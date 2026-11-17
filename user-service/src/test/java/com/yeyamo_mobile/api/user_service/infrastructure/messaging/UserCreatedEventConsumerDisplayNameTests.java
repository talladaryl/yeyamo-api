package com.yeyamo_mobile.api.user_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.user_service.application.UserProfileService;
import com.yeyamo_mobile.api.user_service.domain.model.DisplayNames;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

/**
 * What name a profile is born with.
 *
 * <p>The consumer used to read {@code "displayName", "name", "email"} in that
 * order, so an account registered without a name became its own e-mail address,
 * shown on every card in the Feed. These tests pin the three cases the fix has
 * to answer for: a usable name, no name at all, and a name that is really an
 * address.</p>
 */
class UserCreatedEventConsumerDisplayNameTests {

    private UserProfileService profileService;
    private UserCreatedEventConsumer consumer;

    @BeforeEach
    void setup() {
        ObjectMapper mapper = new ObjectMapper();
        profileService = mock(UserProfileService.class);
        ProcessedEventRepository processedEvents = mock(ProcessedEventRepository.class);
        when(processedEvents.existsById(any(UUID.class))).thenReturn(false);
        consumer = new UserCreatedEventConsumer(mapper, profileService, processedEvents);
    }

    @Test
    void aUsableNameIsStoredAsSent() throws Exception {
        consumer.consume(event("\"displayName\": \"Awa Diop\","));
        assertEquals("Awa Diop", capturedName());
    }

    @Test
    void noNameAtAllFallsBackToTheNeutralLabel() throws Exception {
        consumer.consume(event(""));
        // Not the e-mail, not a fragment of it, not an internal identifier.
        assertEquals(DisplayNames.FALLBACK, capturedName());
    }

    @Test
    void anEmailSentAsNameIsReplacedByTheNeutralLabel() throws Exception {
        consumer.consume(event("\"displayName\": \"awa@example.com\","));
        assertEquals(DisplayNames.FALLBACK, capturedName());
    }

    @Test
    void theSecondaryNameCandidateGoesThroughTheSameRule() throws Exception {
        // "name" is still read after "displayName" — but it is validated like
        // anything else, so a provider sending an address changes nothing.
        consumer.consume(event("\"name\": \"Awa Diop\","));
        assertEquals("Awa Diop", capturedName());
    }

    @Test
    void theRestOfThePayloadIsStillHonoured() throws Exception {
        UUID cityId = UUID.randomUUID();
        consumer.consume("""
                {
                  "eventType": "user.created",
                  "eventId": "%s",
                  "correlationId": "corr-1",
                  "payload": {
                    "userId": "42",
                    "displayName": "Awa Diop",
                    "email": "awa@example.com",
                    "countryCode": "CM",
                    "cityId": "%s",
                    "preferredLanguageCode": "fr",
                    "timezone": "Africa/Douala"
                  }
                }
                """.formatted(UUID.randomUUID(), cityId));

        verify(profileService).createFromIdentityWithLocation(eq("42"), eq("Awa Diop"), eq("CM"), eq(cityId),
                eq("fr"), eq("Africa/Douala"), eq("corr-1"));
    }

    /** The domain's own last resort, exercised without the consumer. */
    @Test
    void theDomainItselfNeverInventsANameFromAnIdentifier() {
        UserProfile born = UserProfile.create("42", null);
        assertEquals(DisplayNames.FALLBACK, born.getDisplayName());

        UserProfile fromEmail = UserProfile.create("42", "awa@example.com");
        assertEquals(DisplayNames.FALLBACK, fromEmail.getDisplayName());

        UserProfile named = UserProfile.create("42", "  Awa Diop ");
        assertEquals("Awa Diop", named.getDisplayName());
    }

    @Test
    void theSharedRuleMatchesTheOneAuthServiceApplies() {
        assertEquals("Awa Diop", DisplayNames.sanitize("  Awa Diop  "));
        assertNull(DisplayNames.sanitize("A"));
        assertNull(DisplayNames.sanitize("awa@example.com"));
        assertNull(DisplayNames.sanitize("2024"));
        assertNull(DisplayNames.sanitize("a".repeat(DisplayNames.MAX_LENGTH + 1)));
        assertNotNull(DisplayNames.sanitize("a".repeat(DisplayNames.MAX_LENGTH)));
    }

    // ---- helpers ----------------------------------------------------------

    /** A {@code user.created} whose payload always carries an e-mail address. */
    private String event(String displayNameField) {
        return """
                {
                  "eventType": "user.created",
                  "eventId": "%s",
                  "correlationId": "corr-1",
                  "payload": {
                    "userId": "42",
                    %s
                    "email": "awa@example.com",
                    "status": "PENDING",
                    "countryCode": "CM"
                  }
                }
                """.formatted(UUID.randomUUID(), displayNameField);
    }

    private String capturedName() {
        org.mockito.ArgumentCaptor<String> name = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(profileService).createFromIdentityWithLocation(anyString(), name.capture(), any(), any(), any(),
                any(), any());
        return name.getValue();
    }
}
