package com.yeyamo_mobile.api.user_service.infrastructure.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.user_service.application.UserProfileService;
import com.yeyamo_mobile.api.user_service.domain.model.DisplayNames;

class UserCreatedEventConsumerTests {

    /**
     * The minimal {@code user.created} auth-service has always been able to
     * emit: an identifier and an e-mail, nothing else.
     *
     * <p>This test used to expect the profile to be named
     * {@code "alice@yeyamo.test"}, because the consumer read {@code "email"} as
     * its third name candidate. The address is no longer a candidate: an event
     * with no usable name produces the neutral label, and the geographic fields
     * stay empty exactly as before.</p>
     */
    @Test
    void createsProfileFromAuthContractOnce() throws Exception {
        UserProfileService profiles = mock(UserProfileService.class);
        ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
        when(processed.existsById(any())).thenReturn(false);
        String event = """
                {
                  "eventId": "22222222-2222-2222-2222-222222222222",
                  "eventType": "user.created",
                  "correlationId": "req-2",
                  "payload": { "userId": "42", "email": "alice@yeyamo.test" }
                }
                """;

        new UserCreatedEventConsumer(new ObjectMapper(), profiles, processed).consume(event);

        verify(profiles).createFromIdentityWithLocation("42", DisplayNames.FALLBACK, null, null, null, null, "req-2");
        verify(processed).save(any(ProcessedEventEntity.class));
    }
}
