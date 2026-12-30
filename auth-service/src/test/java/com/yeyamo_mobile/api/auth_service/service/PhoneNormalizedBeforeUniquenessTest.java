package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.yeyamo_mobile.api.auth_service.dto.LoginRequest;
import com.yeyamo_mobile.api.auth_service.dto.RegisterRequest;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;
import com.yeyamo_mobile.api.auth_service.service.CountryValidationService.CountryValidationResult;

/**
 * G1 point 1 — le numéro est au format E.164 avant le contrôle d'unicité, avant
 * l'enregistrement, et les deux orthographes désignent le même compte.
 *
 * <p><strong>Ce que la relecture a établi, et qui n'était pas ce qu'on croyait.</strong>
 * À l'inscription, rien ne CONVERTIT le numéro — mais rien n'en a besoin :
 * {@code validateRegisterRequest} le refuse s'il n'est pas déjà en E.164
 * ({@code AuthService:619}), et ce refus précède à la fois le contrôle d'unicité
 * ({@code :179}) et l'enregistrement ({@code :185}). Les deux reçoivent donc la
 * MÊME chaîne, déjà internationale. Un numéro local ne peut pas créer un second
 * compte : il n'en crée aucun.</p>
 *
 * <p><strong>Le vrai défaut était ailleurs : à la CONNEXION.</strong> L'écran
 * annonce « Email ou numéro de téléphone », et {@code AuthService:225-227} puis
 * {@code CustomUserDetailsService:21-22} cherchaient l'identifiant tel quel, à la
 * casse près. Quelqu'un inscrit sous « +237655123456 » qui tapait
 * « 237655123456 » ne se trouvait pas, et lisait « Identifiant ou mot de passe
 * invalide » — un message qui accuse son mot de passe. Et le compteur de
 * tentatives échouées étant tenu PAR identifiant, deux orthographes du même
 * numéro comptaient séparément.</p>
 *
 * <p><strong>La limite assumée.</strong> La forme purement nationale
 * (« 655123456 ») n'est pas résolue ici, et ne peut pas l'être : il faudrait
 * connaître le pays, or c'est la personne qu'on cherche. auth-service n'a d'ailleurs
 * aucun accès à l'indicatif — {@code CountryValidationResult} porte la langue, le
 * fuseau et la devise, pas le code téléphonique. C'est le client qui la met au
 * format, avec l'indicatif qu'il connaît ({@code normalizeLoginIdentifier} de
 * {@code src/features/auth/phone.ts}), et le harnais mobile le vérifie.</p>
 */
class PhoneNormalizedBeforeUniquenessTest {

    private static final String E164 = "+237655123456";
    private static final String DIGITS_ONLY = "237655123456";
    private static final String NATIONAL = "655123456";
    private static final String HASH = "hash";

    private AuthService authService;
    private UserRepository users;
    private PasswordEncoder passwordEncoder;
    private LoginAttemptService loginAttempts;

    @BeforeEach
    void setup() {
        users = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        loginAttempts = mock(LoginAttemptService.class);
        JwtService jwtService = mock(JwtService.class);
        RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
        RoleRepository roles = mock(RoleRepository.class);
        CountryValidationService countries = mock(CountryValidationService.class);

        /*
         * Le gestionnaire d'authentification est appele sur le chemin qui
         * REUSSIT : le passer nul ferait echouer le test pour une raison qui
         * n'est pas celle qu'il mesure.
         */
        AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
        authService = new AuthService(users, mock(OAuthAccountRepository.class), roles,
                passwordEncoder, authenticationManager, jwtService, refreshTokens, null, null, null,
                loginAttempts, mock(AuthEventOutbox.class), mock(AntiBotVerifier.class), countries);

        when(roles.findByCode(any())).thenReturn(Optional.of(new Role()));
        when(passwordEncoder.encode(anyString())).thenReturn(HASH);
        when(jwtService.accessTokenExpirationMs()).thenReturn(1_800_000L);
        when(jwtService.generateAccessToken(any())).thenReturn("access");
        when(refreshTokens.create(any())).thenReturn("refresh");
        when(users.existsByEmail(anyString())).thenReturn(false);
        when(users.existsByPhone(anyString())).thenReturn(false);
        when(users.findByEmail(anyString())).thenReturn(Optional.empty());
        when(users.findByPhone(anyString())).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(countries.validateRegistrationEligibility(anyString(), any(Boolean.class)))
                .thenReturn(new CountryValidationResult("CM", "LIVE", true, "fr", "Africa/Douala", "XAF"));
    }

    private static RegisterRequest registration(String phone) {
        return new RegisterRequest("contact@entreprise.com", phone, "motdepassedouze", "Awa Diop",
                null, "CM", null, null, null, AccountType.EXPLORER);
    }

    // ---- l'invariant de l'inscription -------------------------------------

    @Test
    @DisplayName("Le contrôle d'unicité et l'enregistrement reçoivent la MÊME chaîne, déjà en E.164")
    void theUniquenessCheckAndTheSaveSeeTheSameInternationalNumber() {
        authService.register(registration(E164));

        ArgumentCaptor<String> checked = ArgumentCaptor.forClass(String.class);
        verify(users).existsByPhone(checked.capture());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());

        assertAll(
                () -> assertEquals(E164, checked.getValue(), "le contrôle d'unicité"),
                () -> assertEquals(E164, saved.getValue().getPhone(), "l'enregistrement"),
                () -> assertEquals(checked.getValue(), saved.getValue().getPhone(),
                        "les deux doivent voir exactement la même valeur"));
    }

    @Test
    @DisplayName("Un numéro local n'atteint NI le contrôle d'unicité NI l'enregistrement")
    void anationalNumberReachesNeitherCheckNorSave() {
        ApiException refused = assertThrows(ApiException.class,
                () -> authService.register(registration(NATIONAL)));

        assertAll(
                () -> assertEquals("PHONE_INVALID", refused.getCode()),
                () -> assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus()),
                /*
                 * C'est CELA qui garantit qu'aucun doublon ne peut naitre : le
                 * refus precede les deux. Il n'y a donc pas de fenetre ou une
                 * orthographe passerait le controle d'unicite et s'enregistrerait.
                 */
                () -> verify(users, never()).existsByPhone(anyString()),
                () -> verify(users, never()).save(any(User.class)));
    }

    @Test
    @DisplayName("Un numéro espacé non plus, même s'il porte l'indicatif")
    void aspacedInternationalNumberIsRefusedToo() {
        ApiException refused = assertThrows(ApiException.class,
                () -> authService.register(registration("+237 655 123 456")));
        assertEquals("PHONE_INVALID", refused.getCode());
        verify(users, never()).save(any(User.class));
    }

    // ---- les deux orthographes designent le meme compte --------------------

    private User existingAccount() {
        User user = new User();
        user.setId(42L);
        user.setPhone(E164);
        user.setPasswordHash(HASH);
        user.setEmailVerifiedAt(Instant.now());
        return user;
    }

    @Test
    @DisplayName("« 237655123456 » trouve le compte enregistré sous « +237655123456 »")
    void thedigitsOnlyFormFindsTheInternationalAccount() {
        User account = existingAccount();
        when(users.findByPhone(E164)).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("motdepassedouze", HASH)).thenReturn(true);

        assertNotNull(authService.login(new LoginRequest(DIGITS_ONLY, "motdepassedouze", null)));
        // La recherche verbatim a bien eu lieu d'abord, puis la forme prefixee.
        verify(users).findByPhone(DIGITS_ONLY);
        verify(users).findByPhone(E164);
    }

    @Test
    @DisplayName("La forme internationale elle-même continue de trouver, sans recherche de plus")
    void theinternationalFormStillFindsDirectly() {
        when(users.findByPhone(E164)).thenReturn(Optional.of(existingAccount()));
        when(passwordEncoder.matches("motdepassedouze", HASH)).thenReturn(true);

        assertNotNull(authService.login(new LoginRequest(E164, "motdepassedouze", null)));
        /*
         * Trouve du premier coup : la seconde recherche n'est pas lancee. C'est ce
         * que garantit l'enchainement `or(...)` de `Optional`, paresseux.
         */
        verify(users).findByPhone(E164);
        verify(users, never()).findByPhone("+" + E164);
    }

    @Test
    @DisplayName("Une adresse électronique n'est jamais transformée en numéro")
    void anemailIsNeverTurnedIntoAPhoneNumber() {
        assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest("personne@example.com", "motdepassedouze", null)));

        verify(users).findByEmail("personne@example.com");
        verify(users).findByPhone("personne@example.com");
        /*
         * La forme internationale d'une adresse est une chaine VIDE, qui ne
         * correspond a aucun compte : aucune recherche parasite, et surtout
         * aucun « +personne@example.com ».
         *
         * <p>`atLeastOnce` et non `times(1)` : depuis G2, une seconde forme de
         * repli -- la forme nationale des comptes d'avant la regle E.164 -- rend
         * elle aussi une chaine vide pour une adresse. Deux recherches a vide sur
         * une colonne UNIQUE indexee ne coutent rien, et la garantie qui compte
         * est qu'AUCUNE ne porte l'adresse.</p>
         */
        verify(users, org.mockito.Mockito.atLeastOnce()).findByPhone("");
        verify(users, never()).findByPhone("+personne@example.com");
    }

    @Test
    @DisplayName("Un identifiant qui n'est pas un numéro ne produit aucune recherche préfixée")
    void anidentifierThatIsNotANumberProducesNoPrefixedLookup() {
        for (String identifier : new String[] { "awa", "awa.diop", "12345", "1234567890123456" }) {
            assertThrows(ApiException.class,
                    () -> authService.login(new LoginRequest(identifier, "motdepassedouze", null)));
            /*
             * « 12345 » est trop court et « 1234567890123456 » trop long pour un
             * numero E.164 : la borne de six a quinze chiffres les ecarte, et
             * aucun « +12345 » n'est tente.
             */
            verify(users, never()).findByPhone("+" + identifier);
        }
    }

    @Test
    @DisplayName("Le compteur de tentatives échouées est tenu sur l'identifiant tapé")
    void thefailedAttemptCounterUsesTheTypedIdentifier() {
        when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

        assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest(DIGITS_ONLY, "mauvaismotdepasse", null)));

        /*
         * Constat ASSUME, et nomme ici pour qu'il se voie : le compteur reste pose
         * sur l'identifiant tel que tape. Deux orthographes du meme numero comptent
         * donc encore separement. Les unifier demanderait de resoudre le compte
         * AVANT de compter l'echec -- ce qui reviendrait a dire a un attaquant si
         * le numero existe. Le compteur separe est le moindre mal ; c'est le client
         * qui, en normalisant, fait converger les deux en pratique.
         */
        verify(loginAttempts).failed(DIGITS_ONLY);
        verify(loginAttempts, never()).failed(E164);
    }
}
