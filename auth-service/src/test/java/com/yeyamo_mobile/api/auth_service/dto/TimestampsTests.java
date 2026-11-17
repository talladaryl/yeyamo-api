package com.yeyamo_mobile.api.auth_service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.Month;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;

/**
 * The shape the mobile client actually receives.
 *
 * <p>A {@code LocalDateTime} reaches the wire as {@code 2026-11-16T14:48:24}:
 * no {@code Z}, no offset, and JavaScript reads it in the device's own zone. The
 * point of these tests is the trailing {@code Z}.</p>
 *
 * <p>Serialised through the web layer rather than through a hand-built
 * {@code ObjectMapper}: a bare Jackson mapper writes an {@code Instant} as a
 * number of seconds, so asserting against one would prove nothing about the
 * real response.</p>
 */
class TimestampsTests {

    private static final LocalDateTime STORED = LocalDateTime.of(2026, Month.NOVEMBER, 16, 14, 48, 24);

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController()).build();

    @Test
    void aStoredTimestampBecomesTheSameInstantInUtc() {
        assertEquals("2026-11-16T14:48:24Z", Timestamps.utc(STORED).toString());
        assertNull(Timestamps.utc(null));
    }

    @Test
    void theSessionResponseCarriesAnExplicitZone() throws Exception {
        mockMvc.perform(get("/probe/session"))
                .andExpect(status().isOk())
                // The suffix is what the mobile client needs; without it the
                // same string moves by the device's offset.
                .andExpect(jsonPath("$.expiresAt").value("2026-11-16T14:48:24Z"))
                .andExpect(jsonPath("$.revokedAt").value((Object) null));
    }

    @Test
    void theUserResponseCreationDateIsAlsoZoned() throws Exception {
        mockMvc.perform(get("/probe/user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").value("2026-11-16T14:48:24Z"));
    }

    @RestController
    static class ProbeController {
        @GetMapping("/probe/session")
        SessionResponse session() {
            return new SessionResponse(1L, Timestamps.utc(STORED), null, true);
        }

        @GetMapping("/probe/user")
        UserResponse user() {
            return new UserResponse(42L, "awa@example.com", null, UserStatus.ACTIVE, Set.of(), Set.of(), Set.of(),
                    Timestamps.utc(STORED), null, AccountType.EXPLORER);
        }
     }
}
