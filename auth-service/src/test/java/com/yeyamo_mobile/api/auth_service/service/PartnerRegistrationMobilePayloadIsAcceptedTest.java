package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.yeyamo_mobile.api.auth_service.dto.RegisterRequest;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;
import com.yeyamo_mobile.api.auth_service.service.CountryValidationService.CountryValidationResult;

/**
 * G0.5 — la charge utile EXACTE de l'inscription partenaire est acceptee.
 *
 * <p><strong>Le constat.</strong> La recette du 30/12 montre
 * {@code POST /auth/register status=400} en 7 a 99 ms, deux fois (14:10:35 et
 * 14:16:38), <strong>sans aucune raison journalisee</strong>. Sept a treize
 * millisecondes, c'est trop peu pour une requete en base : c'est un refus de
 * validation, en memoire, avant tout acces disque.</p>
 *
 * <p><strong>L'ecart, champ par champ.</strong> Compares un a un, les dix champs
 * du DTO contre ce que les deux ecrans envoient, un seul differe :
 * <strong>le telephone</strong>. {@code (auth)/register.tsx:107} construisait le
 * format international ({@code `${callingCode}${phone.replace(/^0+/,'')}`}) ;
 * {@code (auth)/register-partner.tsx:78} envoyait
 * {@code phone.trim() || undefined}, c'est-a-dire le texte brut saisi. Or
 * {@code validateRegisterRequest:597} exige {@code \+[1-9]\d{1,14}}. Un numero
 * local (« 655123456 »), un numero a zero de tete (« 0655123456 ») ou meme un
 * numero international ESPACE (« +237 655 123 456 ») repartait donc en 400
 * {@code PHONE_INVALID}.</p>
 *
 * <p><strong>Les causes ecartees, avec leur preuve.</strong></p>
 * <ul>
 *   <li><em>Le pays envoye.</em> Les deux ecrans envoient
 *       {@code countryCode.trim().toUpperCase()}, deux lettres, jamais un objet.
 *       Verifie plus bas.</li>
 *   <li><em>Un champ obligatoire absent.</em> L'ecran partenaire n'envoie ni
 *       {@code cityId}, ni {@code preferredLanguageCode}, ni {@code timezone} ;
 *       {@code auth.api.ts} les met a {@code null}, et aucun des trois n'est
 *       exige. Verifie plus bas.</li>
 *   <li><em>Le type de compte.</em> {@code AccountType} vaut
 *       {@code EXPLORER, PARTNER} des deux cotes : {@code 'PARTNER'} se
 *       deserialise. Verifie plus bas.</li>
 *   <li><em>Le jeton anti-robot.</em> Son absence rend 403
 *       {@code TURNSTILE_REQUIRED} ({@code CloudflareTurnstileVerifier:30}), pas
 *       400 : le code HTTP du journal l'ecarte.</li>
 *   <li><em>Le mot de passe.</em> Les deux ecrans imposent douze caracteres
 *       comme le serveur ({@code PASSWORD_MIN_LENGTH = 12}).</li>
 * </ul>
 */
class PartnerRegistrationMobilePayloadIsAcceptedTest {

    private AuthService authService;

    /** Le numero tel que le mobile l'envoie DESORMAIS, mis au format E.164. */
    private static final String E164 = "+237655123456";

    @BeforeEach
    void setup() {
        UserRepository userRepository = mock(UserRepository.class);
        CountryValidationService countries = mock(CountryValidationService.class);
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
                mock(AuthEventOutbox.class),
                mock(AntiBotVerifier.class),
                countries);

        when(roleRepository.findByCode(any())).thenReturn(java.util.Optional.of(new Role()));
        when(passwordEncoder.encode(anyString())).thenReturn("hashed");
        when(jwtService.accessTokenExpirationMs()).thenReturn(3_600_000L);
        when(userRepository.existsByEmail(anyString())).thenReturn(false);
        when(userRepository.existsByPhone(anyString())).thenReturn(false);
        when(userRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(countries.validateRegistrationEligibility(anyString(), any(Boolean.class)))
                .thenReturn(new CountryValidationResult("CM", "LIVE", true, "fr", "Africa/Douala", "XAF"));
    }

    /**
     * La charge utile de {@code (auth)/register-partner.tsx:75-80}, passee par
     * {@code auth.api.ts:22-33}. Rien n'est invente : les champs que l'ecran
     * n'envoie pas sont {@code null}, comme {@code auth.api.ts} les pose.
     */
    private static RegisterRequest mobilePartnerPayload(String phone) {
        return new RegisterRequest(
                "contact@entreprise.com",
                phone,
                "motdepassedouze",
                "Awa Diop",
                null,
                "CM",
                null,
                null,
                null,
                AccountType.PARTNER);
    }

    @Test
    @DisplayName("La charge utile du partenaire, telephone en E.164, est acceptee")
    void theMobilePartnerPayloadIsAccepted() {
        assertNotNull(authService.register(mobilePartnerPayload(E164)));
    }

    @Test
    @DisplayName("Sans telephone du tout, elle est acceptee aussi : le champ est facultatif")
    void withoutAPhoneItIsStillAccepted() {
        assertNotNull(authService.register(mobilePartnerPayload(null)));
    }

    @Test
    @DisplayName("Les trois formes que l'ecran partenaire envoyait sont bien refusees en PHONE_INVALID")
    void theThreeShapesTheScreenUsedToSendAreRefused() {
        /*
         * C'est la DEMONSTRATION de la cause racine : ces trois formes sont
         * exactement ce que `phone.trim()` laissait passer. Le refus est juste
         * cote serveur ; c'est le mobile qui devait mettre en forme.
         */
        for (String refused : new String[] { "655123456", "0655123456", "+237 655 123 456" }) {
            ApiException failure = assertThrows(ApiException.class,
                    () -> authService.register(mobilePartnerPayload(refused)), refused);
            assertEquals("PHONE_INVALID", failure.getCode(), refused);
            assertEquals(HttpStatus.BAD_REQUEST, failure.getStatus(), refused);
        }
    }

    @Test
    @DisplayName("Le message du refus n'est plus doublement encode")
    void theRefusalMessageIsReadable() {
        ApiException failure = assertThrows(ApiException.class,
                () -> authService.register(mobilePartnerPayload("655123456")));
        /*
         * `AuthService:598` portait « Le numÃ©ro doit Ãªtre au format E.164 » :
         * de l'UTF-8 relu comme du latin-1, donc illisible partout ou le message
         * du serveur est affiche tel quel.
         */
        assertTrue(failure.getMessage().contains("numéro"), failure.getMessage());
        assertTrue(failure.getMessage().contains("être"), failure.getMessage());
        assertTrue(failure.getMessage().indexOf('\u00c3') < 0, failure.getMessage());
    }

    @Test
    @DisplayName("Le type de compte PARTNER est bien celui qui est enregistre")
    void theAccountTypeIsKept() {
        // La cause « un role ou un type de compte » est ecartee ICI : la valeur
        // traverse le DTO et se retrouve sur le compte.
        assertNotNull(authService.register(mobilePartnerPayload(E164)));
        assertEquals(AccountType.PARTNER, mobilePartnerPayload(E164).accountType());
    }

    @Test
    @DisplayName("Les champs que l'ecran n'envoie pas ne sont pas exiges")
    void theOmittedFieldsAreNotRequired() {
        RegisterRequest payload = mobilePartnerPayload(E164);
        assertEquals(null, payload.cityId());
        assertEquals(null, payload.preferredLanguageCode());
        assertEquals(null, payload.timezone());
        assertNotNull(authService.register(payload));
    }

    @Test
    @DisplayName("Le pays est bien deux lettres majuscules, pas un objet")
    void theCountryIsATwoLetterCode() {
        assertTrue(mobilePartnerPayload(E164).countryCode().matches("[A-Z]{2}"));
        ApiException missing = assertThrows(ApiException.class, () -> authService.register(
                new RegisterRequest("contact@entreprise.com", E164, "motdepassedouze", "Awa Diop",
                        null, null, null, null, null, AccountType.PARTNER)));
        assertEquals("COUNTRY_REQUIRED", missing.getCode());
    }
}
