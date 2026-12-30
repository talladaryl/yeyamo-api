package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.yeyamo_mobile.api.auth_service.dto.LoginRequest;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;

/**
 * G2 point 3 — un compte enregistré AVANT la règle E.164 se connecte encore par
 * son numéro.
 *
 * <p><strong>La régression, et elle vient de moi.</strong> Le motif
 * {@code \+[1-9]\d{1,14}} est exigé à l'inscription depuis le 13/08/2026 (commit
 * {@code c083a8a9}) : aucun numéro local ne peut plus être ÉCRIT. Mais un compte
 * créé avant cette date peut porter « 655123456 » en base. Avant G1, le mobile
 * envoyait l'identifiant tel que tapé, donc {@code findByPhone("655123456")}
 * trouvait la ligne. Depuis G1, le mobile envoie la forme internationale, et
 * {@code findByPhone("+237655123456")} ne la trouve plus. <strong>J'ai donc
 * cassé la connexion par numéro de ces comptes-là</strong> en corrigeant celle
 * des autres.</p>
 *
 * <p><strong>Pourquoi corriger sans attendre les chiffres de production.</strong>
 * Je ne peux pas lire la base, donc je ne sais pas si de telles lignes existent.
 * Mais la perte de capacité, elle, est certaine et déjà déployée : si une seule
 * ligne est dans ce cas, la personne est enfermée dehors sans message utile. La
 * correction est strictement ADDITIVE — une recherche de plus, en dernier — et
 * <strong>inactive tant que la propriété n'est pas posée</strong>. Elle ne peut
 * donc rien casser, et elle retire un risque silencieux.</p>
 *
 * <p><strong>Rien n'est réécrit en base.</strong> Aucune migration, aucun
 * {@code UPDATE} : c'est une recherche supplémentaire, pas une normalisation des
 * données.</p>
 */
class LegacyLocalPhoneStillLogsInTest {

    private static final String E164 = "+237655123456";
    private static final String LEGACY_LOCAL = "655123456";
    private static final String CALLING_CODE = "+237";
    private static final String HASH = "hash";
    private static final String PASSWORD = "motdepassedouze";

    private AuthService authService;
    private AuthenticationManager authenticated;
    private UserRepository users;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setup() {
        users = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);
        RefreshTokenService refreshTokens = mock(RefreshTokenService.class);

        /*
         * Le gestionnaire d'authentification se comporte comme le VRAI : Spring
         * Security repasse l'identifiant a `CustomUserDetailsService`, qui ne
         * sait resoudre qu'une adresse ou un numero STOCKES. Une doublure qui
         * accepte tout a masque exactement le defaut que ce test doit attraper --
         * un compte retrouve par une forme de repli echouait ensuite ici.
         */
        authenticated = mock(AuthenticationManager.class);
        when(authenticated.authenticate(any())).thenAnswer(invocation -> {
            var token = (org.springframework.security.authentication.UsernamePasswordAuthenticationToken)
                    invocation.getArgument(0);
            String name = String.valueOf(token.getPrincipal());
            if (!LEGACY_LOCAL.equals(name) && !E164.equals(name)) {
                throw new org.springframework.security.core.userdetails.UsernameNotFoundException(name);
            }
            return token;
        });
        authService = new AuthService(users, mock(OAuthAccountRepository.class),
                mock(RoleRepository.class), passwordEncoder, authenticated,
                jwtService, refreshTokens, null, null, null, mock(LoginAttemptService.class),
                mock(AuthEventOutbox.class), mock(AntiBotVerifier.class), null);

        when(jwtService.accessTokenExpirationMs()).thenReturn(1_800_000L);
        when(jwtService.generateAccessToken(any())).thenReturn("access");
        when(refreshTokens.create(any())).thenReturn("refresh");
        when(users.findByEmail(anyString())).thenReturn(Optional.empty());
        when(users.findByPhone(anyString())).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(passwordEncoder.matches(PASSWORD, HASH)).thenReturn(true);
    }

    /** L'indicatif des numéros d'avant la règle. Vide = correction inactive. */
    private void withLegacyCallingCode(String value) {
        ReflectionTestUtils.setField(authService, "legacyPhoneCallingCode", value);
    }

    /** Un compte dont le numéro est resté au format LOCAL en base. */
    private User legacyAccount() {
        User user = new User();
        user.setId(7L);
        user.setPhone(LEGACY_LOCAL);
        user.setPasswordHash(HASH);
        user.setEmailVerifiedAt(Instant.now());
        return user;
    }

    @Test
    @DisplayName("Sans la propriété, le compte ancien reste introuvable : c'est bien la régression")
    void withoutThePropertyTheLegacyAccountIsStillLost() {
        withLegacyCallingCode("");
        when(users.findByPhone(LEGACY_LOCAL)).thenReturn(Optional.of(legacyAccount()));

        ApiException refused = assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest(E164, PASSWORD, null)));

        assertAll(
                () -> org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.UNAUTHORIZED, refused.getStatus()),
                /*
                 * La preuve que la correction est bien INACTIVE par defaut : la
                 * forme nationale n'est meme pas cherchee.
                 */
                () -> verify(users, never()).findByPhone(LEGACY_LOCAL));
    }

    @Test
    @DisplayName("Avec la propriété, « +237655123456 » retrouve la ligne « 655123456 »")
    void withThePropertyTheInternationalFormFindsTheLocalRow() {
        withLegacyCallingCode(CALLING_CODE);
        when(users.findByPhone(LEGACY_LOCAL)).thenReturn(Optional.of(legacyAccount()));

        assertNotNull(authService.login(new LoginRequest(E164, PASSWORD, null)));

        // L'ordre compte : la forme exacte d'abord, l'ancienne en dernier recours.
        verify(users).findByPhone(E164);
        verify(users).findByPhone(LEGACY_LOCAL);
    }

    @Test
    @DisplayName("L'identifiant passé à l'authentification est celui qui a RÉSOLU le compte")
    void theidentifierHandedToAuthenticationIsTheResolvedOne() {
        withLegacyCallingCode(CALLING_CODE);
        when(users.findByPhone(LEGACY_LOCAL)).thenReturn(Optional.of(legacyAccount()));

        assertNotNull(authService.login(new LoginRequest(E164, PASSWORD, null)));

        /*
         * C'EST le scenario qui attrape le defaut. `authenticate` recevait
         * l'identifiant TAPE (« +237655123456 »), que
         * `CustomUserDetailsService` ne sait pas resoudre pour un compte stocke
         * en « 655123456 » : la connexion echouait en INVALID_CREDENTIALS apres
         * avoir pourtant trouve le compte. C'est la valeur STOCKEE qui doit
         * partir.
         */
        org.mockito.ArgumentCaptor<org.springframework.security.core.Authentication> token =
                org.mockito.ArgumentCaptor.forClass(org.springframework.security.core.Authentication.class);
        verify(authenticated).authenticate(token.capture());
        org.junit.jupiter.api.Assertions.assertEquals(LEGACY_LOCAL,
                String.valueOf(token.getValue().getPrincipal()),
                "l'identifiant resolu, pas celui qui a ete tape");
    }

    @Test
    @DisplayName("Un compte déjà en E.164 est trouvé du premier coup, sans recherche ancienne")
    void anaccountAlreadyInE164IsFoundFirst() {
        withLegacyCallingCode(CALLING_CODE);
        User modern = legacyAccount();
        modern.setPhone(E164);
        when(users.findByPhone(E164)).thenReturn(Optional.of(modern));

        assertNotNull(authService.login(new LoginRequest(E164, PASSWORD, null)));

        /*
         * L'enchainement `or(...)` d'Optional est paresseux : trouve du premier
         * coup, aucune recherche de plus ne part. C'est ce qui garantit que la
         * correction ne coute rien au cas normal, qui est le cas de tout le monde.
         */
        verify(users).findByPhone(E164);
        verify(users, never()).findByPhone(LEGACY_LOCAL);
    }

    @Test
    @DisplayName("Une adresse électronique ne déclenche aucune recherche ancienne")
    void anemailTriggersNoLegacyLookup() {
        withLegacyCallingCode(CALLING_CODE);

        assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest("personne@example.com", PASSWORD, null)));

        verify(users).findByEmail("personne@example.com");
        // Une adresse ne commence pas par « +237 » : la forme ancienne est vide.
        verify(users, never()).findByPhone(LEGACY_LOCAL);
        verify(users, org.mockito.Mockito.atLeastOnce()).findByPhone("");
    }

    @Test
    @DisplayName("Un identifiant trop court après retrait de l'indicatif n'est pas cherché")
    void atooShortNationalPartIsNotLookedUp() {
        withLegacyCallingCode(CALLING_CODE);

        for (String identifier : new String[] { "+237", "+23712", "+237abcdefgh" }) {
            assertThrows(ApiException.class,
                    () -> authService.login(new LoginRequest(identifier, PASSWORD, null)));
            // Six chiffres au moins : en deca, ce n'est pas un numero national.
            verify(users, never()).findByPhone("12");
            verify(users, never()).findByPhone("abcdefgh");
        }
    }

    @Test
    @DisplayName("La correction n'écrit rien : aucune normalisation en base")
    void thecorrectionWritesNothing() {
        withLegacyCallingCode(CALLING_CODE);
        when(users.findByPhone(LEGACY_LOCAL)).thenReturn(Optional.of(legacyAccount()));

        authService.login(new LoginRequest(E164, PASSWORD, null));

        /*
         * La connexion met bien a jour la ligne -- la derniere connexion, le
         * compteur de tentatives -- mais le NUMERO n'est jamais reecrit. C'est la
         * garantie que Daryl demande : il decide de la normalisation apres avoir
         * vu les chiffres, pas le code a sa place.
         */
        org.mockito.ArgumentCaptor<User> saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(users, org.mockito.Mockito.atLeast(0)).save(saved.capture());
        for (User written : saved.getAllValues()) {
            org.junit.jupiter.api.Assertions.assertEquals(LEGACY_LOCAL, written.getPhone(),
                    "le numero ne doit jamais etre reecrit par une connexion");
        }
    }
}
