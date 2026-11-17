package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yeyamo_mobile.api.auth_service.dto.RegisterRequest;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.event.AuthOutboxEvent;
import com.yeyamo_mobile.api.auth_service.event.AuthOutboxRepository;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;
import com.yeyamo_mobile.api.auth_service.service.CountryValidationService.CountryValidationResult;
import com.yeyamo_mobile.api.auth_service.service.OAuthTokenVerifier.OAuthUserInfo;

/**
 * The display name: the rule, the refusal, and the event that carries it.
 *
 * <p>Registration used to accept {@code displayName} and never read it, so the
 * chosen name never left this service and every consumer fell back to the
 * e-mail address. These tests pin the three links of the chain that fix it.</p>
 */
class DisplayNameRegistrationTests {

    private AuthService authService;
    private UserRepository userRepository;
    private CountryValidationService countryValidationService;
    private AuthEventOutbox eventOutbox;

    @BeforeEach
    void setup() {
        userRepository = mock(UserRepository.class);
        countryValidationService = mock(CountryValidationService.class);
        eventOutbox = mock(AuthEventOutbox.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        RoleRepository roleRepository = mock(RoleRepository.class);

        authService = new AuthService(
                userRepository,
                mock(OAuthAccountRepository.class),
                roleRepository,
                passwordEncoder,
                null,
                jwtService,
                mock(RefreshTokenService.class),
                null,
                null,
                null,
                null,
                eventOutbox,
                mock(AntiBotVerifier.class),
                countryValidationService);

        when(roleRepository.findByCode(any())).thenReturn(java.util.Optional.of(new Role()));
        when(passwordEncoder.encode(anyString())).thenReturn("hashed");
        when(jwtService.accessTokenExpirationMs()).thenReturn(3600000L);
    }

    // ---- the rule ---------------------------------------------------------

    @Test
    void aPlausibleNameIsKeptAsTyped() {
        for (String name : new String[] { "Awa", "Jean-Pierre", "N'Guessan Marie", "Ada 2", "Jo" }) {
            assertEquals(name, DisplayNameRule.sanitize(name), name);
        }
    }

    @Test
    void surroundingSpaceIsTrimmedRatherThanRefused() {
        assertEquals("Awa Diop", DisplayNameRule.sanitize("   Awa Diop  "));
    }

    @Test
    void anImplausibleNameIsRefused() {
        String[] refused = {
                null,
                "", // empty
                "A", // one character
                "   ", // blank once trimmed
                "awa@example.com", // an e-mail address
                "@awa", // the arobase alone is enough to refuse
                "2024", // digits only, not one letter
                "Awa <script>", // characters a name does not carry
                "Awaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", // 52 characters
        };
        for (String name : refused) {
            assertNull(DisplayNameRule.sanitize(name), String.valueOf(name));
        }
    }

    @Test
    void aProviderNameTooLongIsTruncatedRatherThanDropped() {
        String fromGoogle = "Marie".repeat(20); // 100 characters
        String kept = DisplayNameRule.fromProviderClaim(fromGoogle);
        assertEquals(DisplayNameRule.MAX_LENGTH, kept.length());
    }

    @Test
    void aProviderEmailIsNeverAcceptedAsAName() {
        assertNull(DisplayNameRule.fromProviderClaim("awa@example.com"));
    }

    // ---- the refusal ------------------------------------------------------

    @Test
    void registeringWithAnEmailAsNameIsRefusedWithItsOwnCode() {
        ApiException failure = assertThrows(ApiException.class,
                () -> authService.register(request("awa@example.com")));

        // Its own code, not VALIDATION_ERROR: the mobile client shows the
        // sentence under the field.
        assertEquals("DISPLAY_NAME_INVALID", failure.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatus());
        verify(userRepository, never()).save(any(User.class));
        verify(eventOutbox, never()).userCreated(any(), any(), any());
    }

    @Test
    void registeringWithNoNameAtAllIsRefused() {
        ApiException failure = assertThrows(ApiException.class, () -> authService.register(request(null)));
        assertEquals("DISPLAY_NAME_INVALID", failure.getCode());
    }

    // ---- the event --------------------------------------------------------

    @Test
    void theChosenNameTravelsInTheUserCreatedEvent() {
        acceptCountryAndSave();

        authService.register(request("  Awa Diop  "));

        // Trimmed, exactly as the rule sanitised it.
        verify(eventOutbox).userCreated(any(User.class), eq("Awa Diop"), isNull());
    }

    @Test
    void theEventPayloadActuallyCarriesTheField() throws Exception {
        AuthOutboxRepository rows = mock(AuthOutboxRepository.class);
        // The envelope carries an Instant; Spring's auto-configured mapper knows
        // how to write one, a bare mapper does not.
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AuthEventOutbox outbox = new AuthEventOutbox(rows, mapper);
        User user = new User();
        user.setId(42L);
        user.setEmail("awa@example.com");
        user.setStatus(com.yeyamo_mobile.api.auth_service.enums.UserStatus.PENDING);

        outbox.userCreated(user, "Awa Diop", "corr-1");

        ArgumentCaptor<AuthOutboxEvent> captor = ArgumentCaptor.forClass(AuthOutboxEvent.class);
        verify(rows).save(captor.capture());
        JsonNode payload = mapper.readTree(captor.getValue().getPayload()).path("payload");
        assertEquals("Awa Diop", payload.path("displayName").asText());
        // The fields the consumers already read are untouched.
        assertEquals("42", payload.path("userId").asText());
        assertEquals("awa@example.com", payload.path("email").asText());
    }

    @Test
    void theOAuthUserInfoCarriesTheProvidersName() {
        // The two-argument shape is kept for callers that have no name.
        assertNull(new OAuthUserInfo("google", "sub-1", "awa@example.com").displayName());
        assertEquals("Awa Diop",
                new OAuthUserInfo("google", "sub-1", "awa@example.com", "Awa Diop").displayName());
    }

    // ---- helpers ----------------------------------------------------------

    private RegisterRequest request(String displayName) {
        return new RegisterRequest("awa@example.com", "+237699123456", "SecurePassword123!", displayName,
                "turnstile-token", "CM", null, "fr", "Africa/Douala");
    }

    private void acceptCountryAndSave() {
        when(countryValidationService.validateRegistrationEligibility("CM", false))
                .thenReturn(new CountryValidationResult("CM", "LIVE", true, "fr", "Africa/Douala", "XAF"));
        when(userRepository.existsByEmail(anyString())).thenReturn(false);
        when(userRepository.existsByPhone(anyString())).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });
    }
}
