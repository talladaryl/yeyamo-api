package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmRequest;
import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionRequestResponse;
import com.yeyamo_mobile.api.auth_service.enums.AccountDeletionReason;
import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.exception.PendingDeletionException;
import com.yeyamo_mobile.api.auth_service.models.AccountDeletionCode;
import com.yeyamo_mobile.api.auth_service.models.AccountReactivationToken;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.AccountDeletionCodeRepository;
import com.yeyamo_mobile.api.auth_service.repository.AccountReactivationTokenRepository;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * La suppression de compte : le code, la désactivation, la réactivation,
 * l'effacement.
 *
 * <p>Les dépôts sont des mocks adossés à une table en mémoire, pour que chaque
 * test raconte un enchaînement complet : c'est le seul moyen de pincer
 * l'idempotence, les limites de débit et l'épuisement des essais.</p>
 */
class AccountDeletionServiceTests {

    private static final Long USER_ID = 42L;

    private final Map<Long, AccountDeletionCode> storedCodes = new HashMap<>();
    private final Map<UUID, AccountReactivationToken> storedTokens = new HashMap<>();

    private UserRepository users;
    private AccountDeletionCodeRepository codes;
    private AccountReactivationTokenRepository tokens;
    private OAuthAccountRepository oAuthAccounts;
    private RefreshTokenService refreshTokens;
    private EmailService emails;
    private AuthEventOutbox events;
    private AccountDeletionService service;
    private User user;

    @BeforeEach
    void setup() {
        storedCodes.clear();
        storedTokens.clear();

        users = mock(UserRepository.class);
        codes = mock(AccountDeletionCodeRepository.class);
        tokens = mock(AccountReactivationTokenRepository.class);
        oAuthAccounts = mock(OAuthAccountRepository.class);
        refreshTokens = mock(RefreshTokenService.class);
        emails = mock(EmailService.class);
        events = mock(AuthEventOutbox.class);

        user = new User();
        user.setId(USER_ID);
        user.setEmail("awa@example.com");
        user.setPasswordHash("hashed");
        user.setStatus(UserStatus.ACTIVE);

        when(users.findById(USER_ID)).thenAnswer(invocation -> Optional.of(user));
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        when(codes.findById(anyLong())).thenAnswer(call -> Optional.ofNullable(storedCodes.get(call.getArgument(0))));
        when(codes.save(any(AccountDeletionCode.class))).thenAnswer(call -> {
            AccountDeletionCode row = call.getArgument(0);
            storedCodes.put(row.getUserId(), row);
            return row;
        });
        org.mockito.Mockito.doAnswer(call -> storedCodes.remove(call.<Long>getArgument(0)))
                .when(codes).deleteByUserId(anyLong());

        when(tokens.save(any(AccountReactivationToken.class))).thenAnswer(call -> {
            AccountReactivationToken row = call.getArgument(0);
            storedTokens.put(read(row, "id", UUID.class), row);
            return row;
        });
        when(tokens.findByTokenHash(anyString())).thenAnswer(call -> {
            String wanted = call.getArgument(0);
            return storedTokens.values().stream()
                    .filter(row -> wanted.equals(read(row, "tokenHash", String.class)))
                    .findFirst();
        });
        org.mockito.Mockito.doAnswer(call -> {
            Long userId = call.getArgument(0);
            storedTokens.values().removeIf(row -> userId.equals(row.getUserId()));
            return null;
        }).when(tokens).deleteByUserId(anyLong());

        service = new AccountDeletionService(users, codes, tokens, oAuthAccounts, refreshTokens, emails, events,
                properties(Duration.ofDays(30)));
    }

    private AccountDeletionProperties properties(Duration gracePeriod) {
        return new AccountDeletionProperties(gracePeriod, Duration.ofMinutes(10), Duration.ofSeconds(60),
                Duration.ofHours(1), 5, 3, Duration.ofMinutes(10), 50);
    }

    // ---- demander le code -------------------------------------------------

    @Test
    void aRequestSendsOneCodeAndNeverStoresItInClear() {
        AccountDeletionRequestResponse response = service.requestCode(user);

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emails).sendAccountDeletionCode(eq("awa@example.com"), code.capture(), anyInt());
        assertTrue(code.getValue().matches("\\d{6}"), code.getValue());
        assertNotNull(response.expiresAt());
        assertNotNull(response.resendAvailableAt());
        // La ligne porte un SHA-256, jamais les six chiffres.
        assertFalse(read(storedCodes.get(USER_ID), "codeHash", String.class).contains(code.getValue()));
    }

    @Test
    void aSecondRequestWithinOneMinuteIsRefused() {
        service.requestCode(user);

        ApiException failure = assertThrows(ApiException.class, () -> service.requestCode(user));

        assertEquals("DELETION_CODE_RESEND_TOO_SOON", failure.getCode());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, failure.getStatus());
        verify(emails, times(1)).sendAccountDeletionCode(anyString(), anyString(), anyInt());
    }

    @Test
    void aFourthRequestWithinOneHourIsRefused() {
        // Trois envois autorisés, puis le quota de la fenêtre est atteint. Le
        // délai de renvoi est contourné en remontant la dernière date d'envoi :
        // sans cela le test devrait attendre une minute entre chaque demande.
        service.requestCode(user);
        for (int sends = 2; sends <= 3; sends++) {
            ageLastSentBy(Duration.ofMinutes(5));
            service.requestCode(user);
        }
        ageLastSentBy(Duration.ofMinutes(5));

        ApiException failure = assertThrows(ApiException.class, () -> service.requestCode(user));

        assertEquals("DELETION_REQUEST_RATE_LIMITED", failure.getCode());
        assertEquals(3, storedCodes.get(USER_ID).getSentCount());
    }

    @Test
    void theWindowReopensAfterOneHour() {
        service.requestCode(user);
        for (int sends = 2; sends <= 3; sends++) {
            ageLastSentBy(Duration.ofMinutes(5));
            service.requestCode(user);
        }
        // La fenêtre est glissante : une heure plus tard le quota repart à zéro.
        ageLastSentBy(Duration.ofMinutes(5));
        write(storedCodes.get(USER_ID), "windowStartedAt", Instant.now().minus(Duration.ofHours(2)));

        service.requestCode(user);

        assertEquals(1, storedCodes.get(USER_ID).getSentCount());
    }

    @Test
    void aPartnerAccountIsRefusedBeforeAnyCodeIsSent() {
        user.getRoles().add(role(Roles.PARTNER));

        ApiException failure = assertThrows(ApiException.class, () -> service.requestCode(user));

        assertEquals("PARTNER_ACCOUNT_ACTIVE", failure.getCode());
        assertEquals(HttpStatus.CONFLICT, failure.getStatus());
        verify(emails, never()).sendAccountDeletionCode(anyString(), anyString(), anyInt());
        assertTrue(storedCodes.isEmpty());
    }

    @Test
    void aGoogleAccountWithoutPasswordStillGetsItsCode() {
        // C'est le cas qui justifie l'envoi par e-mail : aucune empreinte de mot
        // de passe à vérifier, mais une adresse connue.
        user.setPasswordHash(null);

        service.requestCode(user);

        verify(emails).sendAccountDeletionCode(eq("awa@example.com"), anyString(), anyInt());
    }

    // ---- confirmer --------------------------------------------------------

    @Test
    void theRightCodeDeactivatesTheAccountAndSchedulesTheErasure() {
        String code = sendAndCaptureCode();
        Instant before = Instant.now();

        Instant scheduled = service.confirm(user,
                new AccountDeletionConfirmRequest(code, AccountDeletionReason.PRIVACY), "corr-1")
                .scheduledDeletionAt();

        assertEquals(UserStatus.PENDING_DELETION, user.getStatus());
        assertNotNull(user.getDeletionRequestedAt());
        assertEquals(scheduled, user.getDeletionScheduledAt());
        assertTrue(scheduled.isAfter(before.plus(Duration.ofDays(29))));
        // Les sessions partent tout de suite ; rien d'autre n'est détruit.
        verify(refreshTokens).revokeAll(user);
        verify(events).accountDeletionRequested(eq(user), eq(scheduled), eq("corr-1"));
        verify(events, never()).accountDeleted(any(), any());
    }

    @Test
    void aWrongCodeSaysHowManyAttemptsAreLeft() {
        sendAndCaptureCode();

        AccountDeletionService.InvalidDeletionCodeException failure =
                assertThrows(AccountDeletionService.InvalidDeletionCodeException.class,
                        () -> service.confirm(user, new AccountDeletionConfirmRequest("000000", null), null));

        assertEquals("DELETION_CODE_INVALID", failure.getCode());
        assertEquals(4, failure.getAttemptsLeft());
        assertEquals(UserStatus.ACTIVE, user.getStatus());
    }

    @Test
    void theFifthWrongCodeExhaustsTheAttempts() {
        sendAndCaptureCode();
        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThrows(AccountDeletionService.InvalidDeletionCodeException.class,
                    () -> service.confirm(user, new AccountDeletionConfirmRequest("000000", null), null));
        }

        ApiException failure = assertThrows(ApiException.class,
                () -> service.confirm(user, new AccountDeletionConfirmRequest("000000", null), null));

        assertEquals("DELETION_CODE_TOO_MANY_ATTEMPTS", failure.getCode());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, failure.getStatus());
    }

    @Test
    void anExpiredCodeIsRefused() {
        String code = sendAndCaptureCode();
        write(storedCodes.get(USER_ID), "expiresAt", Instant.now().minusSeconds(1));

        ApiException failure = assertThrows(ApiException.class,
                () -> service.confirm(user, new AccountDeletionConfirmRequest(code, null), null));

        assertEquals("DELETION_CODE_EXPIRED", failure.getCode());
        assertEquals(UserStatus.ACTIVE, user.getStatus());
    }

    @Test
    void confirmingTwiceAnswersTheSameScheduleWithoutASecondEvent() {
        String code = sendAndCaptureCode();
        Instant scheduled = service.confirm(user, new AccountDeletionConfirmRequest(code, null), null)
                .scheduledDeletionAt();

        // Second envoi du même formulaire : la même échéance, pas une erreur.
        assertEquals(scheduled,
                service.confirm(user, new AccountDeletionConfirmRequest(code, null), null).scheduledDeletionAt());
        verify(events, times(1)).accountDeletionRequested(any(), any(), any());
    }

    // ---- réactiver --------------------------------------------------------

    @Test
    void aValidTokenBringsTheAccountBackExactlyAsItWas() {
        String code = sendAndCaptureCode();
        service.confirm(user, new AccountDeletionConfirmRequest(code, null), null);
        PendingDeletionException failure = service.pendingDeletionFailure(user);

        User reactivated = service.reactivate(failure.getReactivationToken(), "corr-2");

        assertEquals(UserStatus.ACTIVE, reactivated.getStatus());
        assertNull(reactivated.getDeletionRequestedAt());
        assertNull(reactivated.getDeletionScheduledAt());
        assertTrue(storedCodes.isEmpty());
        verify(events).accountDeletionCancelled(eq(user), eq("corr-2"));
    }

    @Test
    void aReactivationTokenIsSingleUse() {
        String token = service.pendingDeletionFailure(pendingUser()).getReactivationToken();
        service.reactivate(token, null);

        ApiException failure = assertThrows(ApiException.class, () -> service.reactivate(token, null));

        assertEquals("REACTIVATION_TOKEN_INVALID", failure.getCode());
    }

    @Test
    void anExpiredReactivationTokenIsRefused() {
        String token = service.pendingDeletionFailure(pendingUser()).getReactivationToken();
        storedTokens.values().forEach(row -> write(row, "expiresAt", Instant.now().minusSeconds(1)));

        assertEquals("REACTIVATION_TOKEN_INVALID",
                assertThrows(ApiException.class, () -> service.reactivate(token, null)).getCode());
    }

    @Test
    void anUnknownTokenIsRefused() {
        assertEquals("REACTIVATION_TOKEN_INVALID",
                assertThrows(ApiException.class, () -> service.reactivate("inconnu", null)).getCode());
    }

    @Test
    void anAlreadyErasedAccountCannotBeReactivated() {
        String token = service.pendingDeletionFailure(pendingUser()).getReactivationToken();
        user.setStatus(UserStatus.DELETED);

        assertEquals("REACTIVATION_TOKEN_INVALID",
                assertThrows(ApiException.class, () -> service.reactivate(token, null)).getCode());
    }

    @Test
    void theLoginFailureCarriesTheScheduleAndAToken() {
        PendingDeletionException failure = service.pendingDeletionFailure(pendingUser());

        assertEquals("ACCOUNT_PENDING_DELETION", failure.getCode());
        assertEquals(HttpStatus.FORBIDDEN, failure.getStatus());
        assertNotNull(failure.getScheduledDeletionAt());
        assertNotNull(failure.getReactivationToken());
        // Le jeton n'est pas stocké en clair.
        assertFalse(storedTokens.values().stream()
                .anyMatch(row -> failure.getReactivationToken()
                        .equals(read(row, "tokenHash", String.class))));
    }

    // ---- effacer ----------------------------------------------------------

    @Test
    void aDueAccountIsErasedAndItsIdentityIsReleased() {
        User pending = pendingUser();
        pending.setDeletionScheduledAt(Instant.now().minusSeconds(1));
        service.pendingDeletionFailure(pending);
        sendAndCaptureCode();

        assertTrue(service.purge(USER_ID));

        assertEquals(UserStatus.DELETED, pending.getStatus());
        // L'adresse est remplacée, pas vidée : la colonne est unique et la
        // personne doit pouvoir se réinscrire avec la même.
        assertTrue(pending.getEmail().endsWith("@deleted.invalid"), pending.getEmail());
        assertFalse(pending.getEmail().contains("awa"));
        assertNull(pending.getPasswordHash());
        assertNull(pending.getPhone());
        assertNull(pending.getDeletionScheduledAt());
        verify(oAuthAccounts).deleteByUserId(USER_ID);
        verify(events).accountDeleted(eq(pending), any());
        assertTrue(storedCodes.isEmpty());
        assertTrue(storedTokens.isEmpty());
    }

    @Test
    void anAlreadyErasedAccountIsIgnoredWithoutASecondEvent() {
        User pending = pendingUser();
        pending.setDeletionScheduledAt(Instant.now().minusSeconds(1));
        assertTrue(service.purge(USER_ID));

        // Rejouer la passe ne doit rien changer ni rien émettre.
        assertFalse(service.purge(USER_ID));
        verify(events, times(1)).accountDeleted(any(), any());
    }

    @Test
    void anAccountWhoseDeadlineHasNotPassedIsLeftAlone() {
        User pending = pendingUser();
        pending.setDeletionScheduledAt(Instant.now().plusSeconds(600));

        assertFalse(service.purge(USER_ID));

        assertEquals(UserStatus.PENDING_DELETION, pending.getStatus());
        verify(events, never()).accountDeleted(any(), any());
    }

    @Test
    void anActiveAccountIsNeverErasedByThePurge() {
        assertFalse(service.purge(USER_ID));
        assertEquals(UserStatus.ACTIVE, user.getStatus());
        verify(events, never()).accountDeleted(any(), any());
    }

    // ---- outillage --------------------------------------------------------

    private String sendAndCaptureCode() {
        service.requestCode(user);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emails, org.mockito.Mockito.atLeastOnce())
                .sendAccountDeletionCode(anyString(), code.capture(), anyInt());
        return code.getValue();
    }

    private void ageLastSentBy(Duration amount) {
        AccountDeletionCode row = storedCodes.get(USER_ID);
        write(row, "lastSentAt", row.getLastSentAt().minus(amount));
    }

    private User pendingUser() {
        user.setStatus(UserStatus.PENDING_DELETION);
        user.setDeletionRequestedAt(Instant.now());
        user.setDeletionScheduledAt(Instant.now().plus(Duration.ofDays(30)));
        return user;
    }

    private Role role(Roles code) {
        Role role = new Role();
        role.setCode(code);
        return role;
    }

    /** Lit un champ privé : ces entités n'exposent pas leurs empreintes. */
    private <T> T read(Object target, String name, Class<T> type) {
        return type.cast(field(target, name).get(target, null));
    }

    private void write(Object target, String name, Instant value) {
        field(target, name).set(target, value);
    }

    /** Accès réflexif minimal, pour déplacer l'horloge sans l'injecter. */
    private FieldAccess field(Object target, String name) {
        try {
            Field declared = target.getClass().getDeclaredField(name);
            declared.setAccessible(true);
            return new FieldAccess(declared);
        } catch (NoSuchFieldException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record FieldAccess(Field field) {
        Object get(Object target, Object unusedMarker) {
            try {
                return field.get(target);
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException(exception);
            }
        }

        void set(Object target, Object value) {
            try {
                field.set(target, value);
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
