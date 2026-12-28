package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmResponse;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotAction;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;

/**
 * AP 4.2 - la page publique ne dit jamais si une adresse a un compte.
 *
 * <p><strong>Le risque propre a cette fonction.</strong> Google Play exige qu'on
 * puisse demander la suppression de son compte depuis un navigateur, sans
 * installer l'application. Une route publique dont le seul parametre est une
 * ADRESSE est, par construction, un oracle : si elle repond differemment selon
 * qu'un compte existe ou non, n'importe qui peut verifier qu'une adresse est
 * inscrite sur YeYamo -- ce qui est une donnee personnelle, et le point de depart
 * d'un hameconnage cible.</p>
 *
 * <p>La regle appliquee est celle de {@code AuthService.requestPasswordReset},
 * qui est publique depuis le debut pour la meme raison : on rend sans rien dire
 * quand l'adresse est inconnue.</p>
 */
class WebAccountDeletionDoesNotRevealAccountsTest {

    private static final String KNOWN = "voyageur@test.io";
    private static final String UNKNOWN = "personne@test.io";
    private static final String PARTNER = "partenaire@test.io";

    /* ---------------- la demande de code ---------------- */

    @Test
    @DisplayName("une adresse connue recoit un code")
    void aKnownAddressGetsACode() {
        Fixture fixture = new Fixture();
        fixture.withUser(KNOWN, UserStatus.ACTIVE, AccountType.EXPLORER);
        when(fixture.otp.generate(WebAccountDeletionService.PURPOSE, KNOWN)).thenReturn("483915");

        fixture.service().requestCode(KNOWN, "jeton", "203.0.113.7");

        verify(fixture.emails).sendAccountDeletionCode(eq(KNOWN), eq("483915"), anyInt());
    }

    @Test
    @DisplayName("une adresse inconnue ne declenche RIEN, et ne leve pas")
    void anUnknownAddressDoesNothingAndDoesNotThrow() {
        Fixture fixture = new Fixture();
        when(fixture.users.findByEmail(UNKNOWN)).thenReturn(Optional.empty());

        // Ne leve pas : c'est tout l'objet. Une exception serait un oracle.
        fixture.service().requestCode(UNKNOWN, "jeton", "203.0.113.7");

        verifyNoInteractions(fixture.emails);
        verify(fixture.otp, never()).generate(anyString(), anyString());
    }

    /**
     * Un compte partenaire est refuse, et le refus est SILENCIEUX.
     *
     * <p>Le distinguer dirait \u00ab cette adresse est celle d'un partenaire \u00bb, ce qui
     * est exactement l'information qu'on ne veut pas donner. L'ecran mobile, lui,
     * peut le dire : la personne y est deja authentifiee.</p>
     */
    @Test
    @DisplayName("un compte partenaire est refuse sans le dire")
    void aPartnerAccountIsRefusedSilently() {
        Fixture fixture = new Fixture();
        fixture.withUser(PARTNER, UserStatus.ACTIVE, AccountType.PARTNER);
        doThrow(new ApiException("PARTNER_ACCOUNT_ACTIVE", "refus", HttpStatus.CONFLICT))
                .when(fixture.deletion).assertNotPartner(any());

        fixture.service().requestCode(PARTNER, "jeton", null);

        verifyNoInteractions(fixture.emails);
    }

    @Test
    @DisplayName("un compte deja supprime ne recoit rien")
    void anAlreadyDeletedAccountGetsNothing() {
        Fixture fixture = new Fixture();
        fixture.withUser(KNOWN, UserStatus.DELETED, AccountType.EXPLORER);

        fixture.service().requestCode(KNOWN, "jeton", null);

        verifyNoInteractions(fixture.emails);
    }

    /**
     * L'anti-robot passe AVANT la lecture en base.
     *
     * <p>Sinon la difference de temps de reponse entre une adresse connue et une
     * inconnue reste mesurable -- un oracle plus lent, mais un oracle quand meme.
     * Et sans lui, cette route est un envoyeur de courriels a la demande.</p>
     */
    @Test
    @DisplayName("l'anti-robot est verifie avant toute lecture en base")
    void theAntiBotCheckRunsBeforeAnyDatabaseRead() {
        Fixture fixture = new Fixture();
        doThrow(new ApiException("ANTIBOT_FAILED", "refus", HttpStatus.FORBIDDEN))
                .when(fixture.antiBot).verify(anyString(), any(), any());

        assertThrows(ApiException.class,
                () -> fixture.service().requestCode(KNOWN, "mauvais-jeton", null));

        verifyNoInteractions(fixture.users);
        verifyNoInteractions(fixture.emails);
    }

    @Test
    @DisplayName("l'anti-robot est appele avec l'action dediee")
    void theAntiBotCheckUsesItsOwnAction() {
        Fixture fixture = new Fixture();
        fixture.withUser(KNOWN, UserStatus.ACTIVE, AccountType.EXPLORER);
        when(fixture.otp.generate(anyString(), anyString())).thenReturn("483915");

        fixture.service().requestCode(KNOWN, "jeton", "203.0.113.7");

        verify(fixture.antiBot).verify("jeton", AntiBotAction.DELETE_ACCOUNT, "203.0.113.7");
    }

    /* ---------------- la confirmation ---------------- */

    @Test
    @DisplayName("un code valide declenche EXACTEMENT le parcours de l'ecran mobile")
    void avalidCodeTriggersTheVerySamePath() {
        Fixture fixture = new Fixture();
        User user = fixture.withUser(KNOWN, UserStatus.ACTIVE, AccountType.EXPLORER);
        AccountDeletionConfirmResponse expected =
                new AccountDeletionConfirmResponse(Instant.parse("2027-01-27T00:00:00Z"));
        when(fixture.deletion.scheduleDeletion(eq(user), anyString(), any())).thenReturn(expected);

        AccountDeletionConfirmResponse actual = fixture.service().confirm(KNOWN, "483915", "corr-1");

        assertSame(expected, actual);
        verify(fixture.otp).verify(WebAccountDeletionService.PURPOSE, KNOWN, "483915");
        verify(fixture.deletion).scheduleDeletion(eq(user), anyString(), eq("corr-1"));
    }

    /**
     * Le code est verifie AVANT qu'on cherche le compte.
     *
     * <p>C'est l'ordre qui rend la confirmation muette : une adresse sans compte
     * n'a jamais recu de code, donc {@code verify} echoue avec la MEME erreur qu'un
     * code faux. Chercher le compte d'abord aurait rendu un message different.</p>
     */
    @Test
    @DisplayName("une adresse inconnue echoue comme un code faux")
    void anUnknownAddressFailsLikeAWrongCode() {
        Fixture fixture = new Fixture();
        when(fixture.users.findByEmail(UNKNOWN)).thenReturn(Optional.empty());
        // Aucun code n'a ete genere pour cette adresse : verify echoue.
        doThrow(new ApiException("OTP_INVALID", "Code invalide", HttpStatus.BAD_REQUEST))
                .when(fixture.otp).verify(anyString(), eq(UNKNOWN), anyString());

        ApiException refused = assertThrows(ApiException.class,
                () -> fixture.service().confirm(UNKNOWN, "483915", null));

        assertEquals("OTP_INVALID", refused.getCode());
        verify(fixture.deletion, never()).scheduleDeletion(any(), anyString(), any());
    }

    /**
     * Et meme si le code passait, un compte introuvable rend le MEME code d'erreur.
     *
     * <p>Cas theorique -- il faudrait que le compte disparaisse entre l'envoi du
     * code et sa confirmation -- mais c'est la seule branche ou le service pourrait
     * encore trahir l'existence d'un compte, et elle rend {@code OTP_INVALID}.</p>
     */
    @Test
    @DisplayName("un compte disparu entre-temps rend aussi OTP_INVALID")
    void anAccountGoneInTheMeantimeAlsoReturnsOtpInvalid() {
        Fixture fixture = new Fixture();
        when(fixture.users.findByEmail(KNOWN)).thenReturn(Optional.empty());

        ApiException refused = assertThrows(ApiException.class,
                () -> fixture.service().confirm(KNOWN, "483915", null));

        assertEquals("OTP_INVALID", refused.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
    }

    @Test
    @DisplayName("l'adresse est normalisee : la casse et les espaces ne creent pas un second compte")
    void theAddressIsNormalised() {
        Fixture fixture = new Fixture();
        fixture.withUser(KNOWN, UserStatus.ACTIVE, AccountType.EXPLORER);
        when(fixture.otp.generate(anyString(), anyString())).thenReturn("483915");

        fixture.service().requestCode("  Voyageur@Test.IO  ", "jeton", null);

        verify(fixture.users).findByEmail(KNOWN);
    }

    /* ---------------- le drapeau ---------------- */

    /**
     * Eteinte, la route rend 404 -- pas 403.
     *
     * <p>Une route destructrice et publique ne doit pas exister avant la page qui
     * l'appelle. 403 dirait \u00ab il y a quelque chose ici, mais pas pour vous \u00bb ; 404
     * ne dit rien du tout.</p>
     */
    @Test
    @DisplayName("eteinte, elle rend 404 et ne touche a rien")
    void disabledItReturns404AndTouchesNothing() {
        Fixture fixture = new Fixture();
        WebAccountDeletionService service = fixture.service(false);

        for (Runnable call : new Runnable[] {
                () -> service.requestCode(KNOWN, "jeton", null),
                () -> service.confirm(KNOWN, "483915", null) }) {
            ApiException refused = assertThrows(ApiException.class, call::run);
            assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        }

        verifyNoInteractions(fixture.users);
        verifyNoInteractions(fixture.emails);
        verifyNoInteractions(fixture.antiBot);
        verifyNoInteractions(fixture.deletion);
    }

    /* ---------------- montage ---------------- */

    private static final class Fixture {
        final UserRepository users = mock(UserRepository.class);
        final OtpService otp = mock(OtpService.class);
        final EmailService emails = mock(EmailService.class);
        final AntiBotVerifier antiBot = mock(AntiBotVerifier.class);
        final AccountDeletionService deletion = mock(AccountDeletionService.class);

        Fixture() {
            when(otp.expirationMinutes()).thenReturn(10);
        }

        User withUser(String email, UserStatus status, AccountType type) {
            User user = new User();
            user.setId(4L);
            user.setEmail(email);
            user.setStatus(status);
            user.setAccountType(type);
            user.setRoles(Set.of());
            when(users.findByEmail(email)).thenReturn(Optional.of(user));
            return user;
        }

        WebAccountDeletionService service() {
            return service(true);
        }

        WebAccountDeletionService service(boolean enabled) {
            return new WebAccountDeletionService(users, otp, emails, antiBot, deletion, enabled);
        }
    }
}
