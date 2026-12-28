package com.yeyamo_mobile.api.auth_service.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmRequest;
import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmResponse;
import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionRequestResponse;
import com.yeyamo_mobile.api.auth_service.dto.AuthResponse;
import com.yeyamo_mobile.api.auth_service.dto.EmailRequest;
import com.yeyamo_mobile.api.auth_service.dto.ReactivateAccountRequest;
import com.yeyamo_mobile.api.auth_service.dto.WebAccountDeletionConfirmRequest;
import com.yeyamo_mobile.api.auth_service.security.UserPrincipal;
import com.yeyamo_mobile.api.auth_service.service.AccountDeletionService;
import com.yeyamo_mobile.api.auth_service.service.AuthService;
import com.yeyamo_mobile.api.auth_service.service.WebAccountDeletionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Les trois gestes de la suppression de compte.
 *
 * <p>Separe de {@code AuthController} parce que les deux premiers sont
 * authentifies et le troisieme est public : {@code /account/reactivate} est
 * appele apres une connexion refusee, donc sans session, et il est autorise par
 * le jeton a usage unique remis dans cette reponse 403.</p>
 */
@RestController
@RequestMapping("/api/v1/auth/account")
@Tag(name = "Account deletion", description = "Request, confirm, cancel")
public class AccountDeletionController {

    private final AccountDeletionService deletion;
    private final AuthService auth;
    private final WebAccountDeletionService web;

    public AccountDeletionController(AccountDeletionService deletion, AuthService auth,
            WebAccountDeletionService web) {
        this.deletion = deletion;
        this.auth = auth;
        this.web = web;
    }

    @Operation(summary = "Send a deletion code by e-mail",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "202", description = "Code sent")
    @ApiResponse(responseCode = "409", description = "PARTNER_ACCOUNT_ACTIVE")
    @ApiResponse(responseCode = "429",
            description = "DELETION_CODE_RESEND_TOO_SOON or DELETION_REQUEST_RATE_LIMITED")
    @PostMapping("/deletion/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AccountDeletionRequestResponse requestDeletion(@AuthenticationPrincipal UserPrincipal principal) {
        return deletion.requestCode(principal.user());
    }

    @Operation(summary = "Confirm the deletion with the code",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "Account deactivated, erasure scheduled")
    @ApiResponse(responseCode = "400", description = "DELETION_CODE_INVALID or DELETION_CODE_EXPIRED")
    @ApiResponse(responseCode = "429", description = "DELETION_CODE_TOO_MANY_ATTEMPTS")
    @PostMapping("/deletion/confirm")
    public AccountDeletionConfirmResponse confirmDeletion(
            @Valid @RequestBody AccountDeletionConfirmRequest request,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return deletion.confirm(principal.user(), request, correlationId);
    }

    /**
     * Annule une suppression en cours et ouvre une session.
     *
     * <p>Publique : la personne n'a plus de session, et le jeton a usage unique
     * du corps est la preuve qu'elle connait ses identifiants.</p>
     */
    @Operation(summary = "Cancel a pending deletion and sign in")
    @ApiResponse(responseCode = "200", description = "Session, in the same shape as a login")
    @ApiResponse(responseCode = "400", description = "REACTIVATION_TOKEN_INVALID")
    @PostMapping("/reactivate")
    public AuthResponse reactivate(
            @Valid @RequestBody ReactivateAccountRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return auth.sessionFor(deletion.reactivate(request.reactivationToken(), correlationId));
    }

    // ---- Le parcours public, depuis la page web (AP 4.2) -------------------

    /**
     * Demande un code de suppression, sans session.
     *
     * <p>Rend 202 dans TOUS les cas : adresse inconnue, compte partenaire, compte
     * deja parti. Sans cela, cette route dirait \u00ab cette adresse a un compte
     * YeYamo \u00bb a qui veut l'interroger. C'est la regle de
     * {@code /password/forgot}, qui est publique pour la meme raison.</p>
     *
     * <p>404 tant que {@code yeyamo.account-deletion.web-enabled} est faux.</p>
     */
    @Operation(summary = "Request a deletion code from the public web page")
    @ApiResponse(responseCode = "202",
            description = "Always, whether or not an account matches the address")
    @ApiResponse(responseCode = "404", description = "The public path is disabled")
    @PostMapping("/deletion/web/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestWebDeletion(@Valid @RequestBody EmailRequest request,
            @RequestHeader(value = "X-Forwarded-For", required = false) String forwardedFor) {
        web.requestCode(request.email(), request.turnstileToken(), clientIp(forwardedFor));
    }

    /**
     * Confirme la suppression avec le code recu, sans session.
     *
     * <p>Declenche exactement {@code AccountDeletionService.scheduleDeletion}, donc
     * le meme parcours que l'ecran du mobile : delai de grace, revocation des
     * sessions, evenement {@code user.deletion_requested}.</p>
     */
    @Operation(summary = "Confirm the deletion from the public web page")
    @ApiResponse(responseCode = "200", description = "Deletion scheduled")
    @ApiResponse(responseCode = "400", description = "OTP_INVALID")
    @ApiResponse(responseCode = "429", description = "OTP_MAX_ATTEMPTS")
    @ApiResponse(responseCode = "404", description = "The public path is disabled")
    @PostMapping("/deletion/web/confirm")
    public AccountDeletionConfirmResponse confirmWebDeletion(
            @Valid @RequestBody WebAccountDeletionConfirmRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return web.confirm(request.email(), request.code(), correlationId);
    }

    /**
     * La premiere adresse de {@code X-Forwarded-For}, celle du client.
     *
     * <p>L'en-tete est une liste que chaque relais complete : la DERNIERE est le
     * relais le plus proche, la PREMIERE est le client. Elle est declarative, donc
     * falsifiable -- elle ne sert qu'a l'anti-robot, jamais a une autorisation.</p>
     */
    private static String clientIp(String forwardedFor) {
        if (forwardedFor == null || forwardedFor.isBlank()) {
            return null;
        }
        int comma = forwardedFor.indexOf(',');
        return (comma < 0 ? forwardedFor : forwardedFor.substring(0, comma)).trim();
    }
}
