package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.yeyamo_mobile.api.auth_service.dto.LoginRequest;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.exception.PendingDeletionException;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.dto.OAuthLoginRequest;
import com.yeyamo_mobile.api.auth_service.models.OAuthAccount;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;
import com.yeyamo_mobile.api.auth_service.service.OAuthTokenVerifier.OAuthUserInfo;

/**
 * Ce que la connexion révèle d'un compte en attente de suppression.
 *
 * <p>La branche {@code PENDING_DELETION} vérifie l'empreinte du mot de passe
 * elle-même, au lieu de passer par {@code authenticationManager}. Ce
 * raccourci doit rester indiscernable du chemin normal tant que le mot de passe
 * n'est pas validé : mêmes compteurs, même erreur, mêmes refus. Ces tests
 * pincent exactement cela.</p>
 */
class PendingDeletionLoginSecurityTests {

    private static final String IDENTIFIER = "awa@example.com";
    private static final String GOOD_PASSWORD = "SecurePassword123!";
    private static final String BAD_PASSWORD = "mauvais-mot-de-passe";
    private static final String HASH = "$2a$12$empreinte";

    private UserRepository users;
    private PasswordEncoder passwordEncoder;
    private AuthenticationManager authenticationManager;
    private LoginAttemptService loginAttempts;
    private AccountDeletionService accountDeletion;
    private OAuthAccountRepository oAuthAccounts;
    private OAuthTokenVerifier oAuthVerifier;
    private AuthService authService;
    private User user;

    @BeforeEach
    void setup() {
        users = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        authenticationManager = mock(AuthenticationManager.class);
        loginAttempts = mock(LoginAttemptService.class);
        accountDeletion = mock(AccountDeletionService.class);
        oAuthAccounts = mock(OAuthAccountRepository.class);
        oAuthVerifier = mock(OAuthTokenVerifier.class);
        JwtService jwtService = mock(JwtService.class);
        RefreshTokenService refreshTokens = mock(RefreshTokenService.class);

        authService = new AuthService(users, oAuthAccounts, mock(RoleRepository.class),
                passwordEncoder, authenticationManager, jwtService, refreshTokens, oAuthVerifier, null, null,
                loginAttempts, mock(AuthEventOutbox.class), mock(AntiBotVerifier.class), null);
        authService.setAccountDeletion(accountDeletion);

        user = new User();
        user.setId(42L);
        user.setEmail(IDENTIFIER);
        user.setPasswordHash(HASH);
        user.setEmailVerifiedAt(Instant.now());
        when(users.findByEmail(IDENTIFIER)).thenAnswer(invocation -> Optional.of(user));
        when(users.findByPhone(anyString())).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtService.accessTokenExpirationMs()).thenReturn(1_800_000L);
        when(jwtService.generateAccessToken(any())).thenReturn("access");
        when(refreshTokens.create(any())).thenReturn("refresh");
    }

    private LoginRequest login(String password) {
        return new LoginRequest(IDENTIFIER, password, null);
    }

    // ---- point 1 : la même vérification que le chemin normal --------------

    @Test
    void theHashIsCheckedByTheEncoderAndNeverCompared() {
        user.setStatus(UserStatus.PENDING_DELETION);
        user.setDeletionScheduledAt(Instant.now().plus(Duration.ofDays(30)));
        when(passwordEncoder.matches(GOOD_PASSWORD, HASH)).thenReturn(true);
        when(accountDeletion.pendingDeletionFailure(user))
                .thenReturn(new PendingDeletionException(user.getDeletionScheduledAt(), "jeton"));

        assertThrows(PendingDeletionException.class, () -> authService.login(login(GOOD_PASSWORD)));

        // C'est bien l'encodeur qui tranche : aucune comparaison de chaînes, et
        // c'est le même bean que celui du chemin normal.
        verify(passwordEncoder).matches(GOOD_PASSWORD, HASH);
    }

    // ---- point 2 : les mêmes compteurs et le même verrou -----------------

    @Test
    void aWrongPasswordFeedsTheSameFailureCounter() {
        pending();
        when(passwordEncoder.matches(BAD_PASSWORD, HASH)).thenReturn(false);

        assertThrows(ApiException.class, () -> authService.login(login(BAD_PASSWORD)));

        // Le même compteur que la connexion normale : au bout de
        // security.max-login-attempts échecs, LoginAttemptService.failed pose la
        // clé auth:login:lock:<sha256(identifiant)> et le verrou s'applique.
        verify(loginAttempts).failed(IDENTIFIER);
        verify(loginAttempts, never()).succeeded(anyString());
    }

    @Test
    void theLockIsCheckedBeforeTheAccountStatusIsEvenRead() {
        pending();
        // assertAllowed est appelé en tête de login(), avant toute lecture du
        // compte : un identifiant verrouillé ne peut donc pas se servir de ce
        // chemin pour contourner le verrou.
        org.mockito.Mockito.doThrow(new ApiException("LOGIN_TEMPORARILY_LOCKED",
                "Trop de tentatives. Reessayez plus tard.", HttpStatus.TOO_MANY_REQUESTS))
                .when(loginAttempts).assertAllowed(IDENTIFIER);

        ApiException failure = assertThrows(ApiException.class, () -> authService.login(login(GOOD_PASSWORD)));

        assertEquals("LOGIN_TEMPORARILY_LOCKED", failure.getCode());
        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(accountDeletion, never()).pendingDeletionFailure(any());
    }

    @Test
    void theRightPasswordClearsTheCounterLikeASuccessfulLogin() {
        pending();
        when(passwordEncoder.matches(GOOD_PASSWORD, HASH)).thenReturn(true);
        when(accountDeletion.pendingDeletionFailure(user))
                .thenReturn(new PendingDeletionException(user.getDeletionScheduledAt(), "jeton"));

        assertThrows(PendingDeletionException.class, () -> authService.login(login(GOOD_PASSWORD)));

        // Les identifiants étaient bons : le compteur est remis à zéro, comme
        // après une connexion réussie. Une réactivation n'use pas les essais.
        verify(loginAttempts).succeeded(IDENTIFIER);
        verify(loginAttempts, never()).failed(anyString());
    }

    // ---- point 3 : aucune fuite avant la validation du mot de passe ------

    @Test
    void aWrongPasswordSaysExactlyWhatAnActiveAccountWouldSay() {
        when(passwordEncoder.matches(eq(BAD_PASSWORD), anyString())).thenReturn(false);
        org.mockito.Mockito.doThrow(new BadCredentialsException("nope"))
                .when(authenticationManager).authenticate(any());

        // Compte actif, mauvais mot de passe.
        user.setStatus(UserStatus.ACTIVE);
        ApiException onActive = assertThrows(ApiException.class, () -> authService.login(login(BAD_PASSWORD)));

        // Même compte, en attente de suppression, même mauvais mot de passe.
        pending();
        ApiException onPending = assertThrows(ApiException.class, () -> authService.login(login(BAD_PASSWORD)));

        assertEquals("INVALID_CREDENTIALS", onPending.getCode());
        assertEquals(onActive.getCode(), onPending.getCode());
        assertEquals(onActive.getStatus(), onPending.getStatus());
        assertEquals(onActive.getMessage(), onPending.getMessage());
        // Et surtout : rien d'autre. Aucune échéance, aucun jeton.
        assertNotEquals(PendingDeletionException.class, onPending.getClass());
        verify(accountDeletion, never()).pendingDeletionFailure(any());
    }

    @Test
    void anErasedAccountAnswersLikeAnAccountThatNeverExisted() {
        user.setStatus(UserStatus.DELETED);
        user.setPasswordHash(null);

        ApiException onDeleted = assertThrows(ApiException.class, () -> authService.login(login(GOOD_PASSWORD)));

        // Même code et même message que pour un identifiant inconnu.
        when(users.findByEmail(IDENTIFIER)).thenReturn(Optional.empty());
        ApiException onUnknown = assertThrows(ApiException.class, () -> authService.login(login(GOOD_PASSWORD)));

        assertEquals("INVALID_CREDENTIALS", onDeleted.getCode());
        assertEquals(onUnknown.getCode(), onDeleted.getCode());
        assertEquals(onUnknown.getMessage(), onDeleted.getMessage());
        // Aucune empreinte n'est comparée dans les deux cas : la durée de
        // réponse est donc elle aussi la même.
        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(loginAttempts, times(2)).failed(IDENTIFIER);
    }

    // ---- point 4 : les autres statuts restent refusés --------------------

    @Test
    void lockedAndBannedAccountsAreStillRefusedWithoutReactivation() {
        // LOCKED et BANNED passent par authenticationManager, dont
        // UserPrincipal.isAccountNonLocked() les rejette : l'echec devient
        // INVALID_CREDENTIALS, exactement comme avant X5.
        org.mockito.Mockito.doThrow(new LockedException("locked"))
                .when(authenticationManager).authenticate(any());

        for (UserStatus status : new UserStatus[] { UserStatus.LOCKED, UserStatus.BANNED,
                UserStatus.BLOCKED, UserStatus.SUSPENDED }) {
            user.setStatus(status);
            ApiException failure = assertThrows(ApiException.class,
                    () -> authService.login(login(GOOD_PASSWORD)), status.name());
            assertEquals("INVALID_CREDENTIALS", failure.getCode(), status.name());
            assertInstanceOf(ApiException.class, failure);
            assertNotEquals(PendingDeletionException.class, failure.getClass(), status.name());
        }

        // Aucun de ces quatre statuts n'ouvre la réactivation.
        verify(accountDeletion, never()).pendingDeletionFailure(any());
    }

    @Test
    void onlyPendingDeletionOpensTheReactivation() {
        pending();
        when(passwordEncoder.matches(GOOD_PASSWORD, HASH)).thenReturn(true);
        when(accountDeletion.pendingDeletionFailure(user))
                .thenReturn(new PendingDeletionException(user.getDeletionScheduledAt(), "jeton"));

        PendingDeletionException failure = assertThrows(PendingDeletionException.class,
                () -> authService.login(login(GOOD_PASSWORD)));

        assertEquals("ACCOUNT_PENDING_DELETION", failure.getCode());
        assertEquals(HttpStatus.FORBIDDEN, failure.getStatus());
        verify(accountDeletion, times(1)).pendingDeletionFailure(user);
    }

    // ---- point 4, par Google --------------------------------------------

    @Test
    void blockedAndSuspendedAreRefusedByGoogleLikeByPassword() {
        // Reference : le chemin par mot de passe traduit l'echec de
        // authenticationManager en invalidCredentials()
        // (AuthService.java:254-257), soit INVALID_CREDENTIALS / 401 /
        // « Identifiant ou mot de passe invalide ». Google dit la meme chose.
        for (UserStatus status : new UserStatus[] { UserStatus.BLOCKED, UserStatus.SUSPENDED }) {
            user.setStatus(status);
            linkGoogleAccount();

            ApiException failure = assertThrows(ApiException.class,
                    () -> authService.oauthLogin("google", new OAuthLoginRequest("jeton-google")), status.name());

            assertEquals("INVALID_CREDENTIALS", failure.getCode(), status.name());
            assertEquals(HttpStatus.UNAUTHORIZED, failure.getStatus(), status.name());
            assertEquals("Identifiant ou mot de passe invalide", failure.getMessage(), status.name());
            assertNotEquals(PendingDeletionException.class, failure.getClass(), status.name());
        }
        // Aucun de ces deux statuts n'ouvre la reactivation, et aucune session
        // n'est ouverte.
        verify(accountDeletion, never()).pendingDeletionFailure(any());
        verify(users, never()).save(any(User.class));
    }

    @Test
    void lockedAndBannedKeepTheirOwnRefusalByGoogle() {
        // Inchange : ces deux statuts etaient deja refuses explicitement ici,
        // avec ACCOUNT_DISABLED. L'alignement ne portait que sur BLOCKED et
        // SUSPENDED, qu'aucun test explicite ne refusait.
        for (UserStatus status : new UserStatus[] { UserStatus.LOCKED, UserStatus.BANNED }) {
            user.setStatus(status);
            linkGoogleAccount();

            ApiException failure = assertThrows(ApiException.class,
                    () -> authService.oauthLogin("google", new OAuthLoginRequest("jeton-google")), status.name());

            assertEquals("ACCOUNT_DISABLED", failure.getCode(), status.name());
            assertEquals(HttpStatus.FORBIDDEN, failure.getStatus(), status.name());
        }
    }

    @Test
    void anErasedAccountIsUnknownToGoogleToo() {
        user.setStatus(UserStatus.DELETED);
        linkGoogleAccount();

        ApiException failure = assertThrows(ApiException.class,
                () -> authService.oauthLogin("google", new OAuthLoginRequest("jeton-google")));

        assertEquals("INVALID_CREDENTIALS", failure.getCode());
        assertEquals(HttpStatus.UNAUTHORIZED, failure.getStatus());
    }

    @Test
    void pendingDeletionStillOpensTheReactivationByGoogle() {
        pending();
        linkGoogleAccount();
        when(accountDeletion.pendingDeletionFailure(user))
                .thenReturn(new PendingDeletionException(user.getDeletionScheduledAt(), "jeton"));

        PendingDeletionException failure = assertThrows(PendingDeletionException.class,
                () -> authService.oauthLogin("google", new OAuthLoginRequest("jeton-google")));

        assertEquals("ACCOUNT_PENDING_DELETION", failure.getCode());
    }

    // ---- outillage -------------------------------------------------------

    /** Le compte courant, deja relie a un compte Google. */
    private void linkGoogleAccount() {
        when(oAuthVerifier.verify(eq("google"), anyString()))
                .thenReturn(new OAuthUserInfo("google", "sub-1", IDENTIFIER, "Awa Diop"));
        OAuthAccount link = new OAuthAccount();
        link.setUser(user);
        link.setProvider("google");
        link.setProviderUserId("sub-1");
        when(oAuthAccounts.findByProviderAndProviderUserId("google", "sub-1")).thenReturn(Optional.of(link));
    }

    private void pending() {
        user.setStatus(UserStatus.PENDING_DELETION);
        user.setDeletionRequestedAt(Instant.now());
        user.setDeletionScheduledAt(Instant.now().plus(Duration.ofDays(30)));
    }
}
