package com.yeyamo_mobile.api.commerce_service.interfaces;

import com.yeyamo_mobile.api.commerce_service.application.ArtworkCommerceService;
import com.yeyamo_mobile.api.commerce_service.application.CommerceService;
import com.yeyamo_mobile.api.commerce_service.persistence.ArtworkOffer;
import com.yeyamo_mobile.api.commerce_service.persistence.ArtworkOrder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.oauth2.jwt.Jwt;
import com.yeyamo.security.hardening.payments.PaymentFeature;
import com.yeyamo.security.hardening.payments.RequiresPayments;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ArtworkCommerceController {

    /** R2 lot B : faux en V1. Voir `yeyamo.payments.enabled`. */
    @org.springframework.beans.factory.annotation.Value("${yeyamo.payments.enabled:false}")
    private boolean paymentsEnabled;
    private final ArtworkCommerceService service;

    public ArtworkCommerceController(ArtworkCommerceService service) {
        this.service = service;
    }

    public record OfferRequest(@NotNull UUID artworkId, @NotBlank String artisanPartnerId,
            @NotNull ArtworkOffer.SaleType saleType, @Positive BigDecimal amount,
            @Pattern(regexp = "^[A-Z]{3}$") String currencyCode, @PositiveOrZero int availableQuantity,
            @Pattern(regexp = "^[A-Z]{2}$") String countryCode, boolean internationalShipping,
            boolean customOrderAllowed, @NotNull ArtworkOffer.Status status) {
    }
    public record OfferStatus(@NotNull ArtworkOffer.Status status) { }
    public record OrderRequest(@NotNull UUID offerId, @Min(1) int quantity,
            @NotNull ArtworkOrder.DeliveryType deliveryType,
            @NotBlank @Pattern(regexp = "mtn|orange|moov|airtel|mpesa|wave|free|tmoney|afrimoney") String operator,
            @NotBlank @Pattern(regexp = "\\+[1-9]\\d{1,14}") String phoneNumber) { }
    public record CancelRequest(@NotBlank String reason) { }
    public record StatusRequest(@NotNull ArtworkOrder.Status status, @NotBlank String reason) { }

    @GetMapping("/artwork-offers/{artworkId}")
    public ArtworkOffer offer(@PathVariable UUID artworkId) { return service.offer(artworkId).orElseThrow(); }

    @PostMapping("/artwork-offers")
    @ResponseStatus(HttpStatus.CREATED)
    public ArtworkOffer createOffer(@Valid @RequestBody OfferRequest request, @AuthenticationPrincipal Jwt jwt) {
        // R2 lot B. Une offre d'oeuvre n'existe que pour etre commandee, et la commande
        // est fermee : publier une offre que personne ne peut acheter n'a pas de sens.
        //
        // Le refus est ICI et non porte par @RequiresPayments : `partner(jwt)` leve une
        // SecurityException pour qui n'est ni partenaire ni administrateur, et
        // l'intercepteur du starter s'execute AVANT. Un compte sans identite de
        // partenaire aurait donc recu 409 au lieu de 403. Un drapeau metier ne doit
        // jamais masquer un refus d'autorisation.
        //
        // CONSEQUENCE A CONNAITRE : un artisan ne peut pas constituer son catalogue a
        // l'avance tant que les paiements sont fermes. Si vous preferez le lui laisser
        // preparer, retirez ces trois lignes -- la commande reste refusee de toute facon
        // par l'annotation de /artwork-orders.
        String partnerId = partner(jwt);
        if (!paymentsEnabled) {
            throw new PaymentsClosedException();
        }
        return service.createOffer(command(request), partnerId, admin(jwt));
    }

    /**
     * Rendue en 409 {@code PAYMENTS_DISABLED}, le meme code que le garde du starter.
     *
     * <p>Elle etend {@link ResponseStatusException} et <strong>non</strong>
     * {@code RuntimeException} avec un {@code @ResponseStatus}. La raison est le
     * {@code @ExceptionHandler(Exception.class)} de {@code GlobalExceptionHandler} : il
     * attrape tout ce qui n'a pas de gestionnaire plus precis et rend
     * {@code 500 INTERNAL_ERROR}, en <strong>avalant</strong> l'annotation. C'est
     * exactement le defaut R2-024, corrige dans cinq services au palier 1.A ; il n'y a
     * aucune raison d'en introduire une sixieme occurrence ici.</p>
     *
     * <p>{@code ResponseStatusException} a, lui, son gestionnaire
     * ({@code GlobalExceptionHandler:105}), qui prend la raison comme code quand elle en a
     * la forme. D'ou la raison {@code PAYMENTS_DISABLED} : le mobile porte deja sa propre
     * phrase francaise pour ce code.</p>
     */
    static class PaymentsClosedException extends ResponseStatusException {
        PaymentsClosedException() {
            super(HttpStatus.CONFLICT, "PAYMENTS_DISABLED");
        }
    }

    @PutMapping("/artwork-offers/{id}")
    public ArtworkOffer updateOffer(@PathVariable UUID id, @Valid @RequestBody OfferRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.updateOffer(id, command(request), partner(jwt), admin(jwt));
    }

    @PatchMapping("/artwork-offers/{id}/status")
    public ArtworkOffer offerStatus(@PathVariable UUID id, @Valid @RequestBody OfferStatus request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.status(id, request.status(), partner(jwt), admin(jwt));
    }

    // R2 lot B : encaissement pur. Une commande d'oeuvre n'a aucune variante gratuite,
    // d'ou le refus de la route entiere. 409 PAYMENTS_DISABLED.
    //
    // Les LECTURES restent ouvertes -- /artwork-orders/me, /artwork-orders/{id} et
    // l'annulation : fermer le paiement ne doit pas effacer le passe.
    @RequiresPayments(PaymentFeature.CASH_IN)
    @PostMapping("/artwork-orders")
    @ResponseStatus(HttpStatus.CREATED)
    public ArtworkOrder order(@Valid @RequestBody OrderRequest request, @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId,
            @AuthenticationPrincipal Jwt jwt) {
        return service.createOrder(new ArtworkCommerceService.OrderCommand(request.offerId(), request.quantity(), request.deliveryType(),
                new CommerceService.CashInDetails(request.operator(), countryClaim(jwt), request.phoneNumber())),
                jwt.getSubject(), idempotencyKey, correlationId);
    }

    @GetMapping("/artwork-orders/me")
    public List<ArtworkOrder> mine(@AuthenticationPrincipal Jwt jwt) { return service.mine(jwt.getSubject()); }

    @GetMapping("/artwork-orders/{id}")
    public ArtworkOrder detail(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.detail(id, admin(jwt) ? partner(jwt) : jwt.getSubject(), admin(jwt));
    }

    @PostMapping("/artwork-orders/{id}/cancel")
    public ArtworkOrder cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest request,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId,
            @AuthenticationPrincipal Jwt jwt) {
        return service.cancel(id, jwt.getSubject(), request.reason(), correlationId);
    }

    @GetMapping("/artisan/orders")
    public List<ArtworkOrder> artisan(@AuthenticationPrincipal Jwt jwt) { return service.artisan(partner(jwt)); }

    @GetMapping("/artisan/orders/{id}")
    public ArtworkOrder artisanDetail(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.detail(id, partner(jwt), admin(jwt));
    }

    @PatchMapping("/artisan/orders/{id}/status")
    public ArtworkOrder artisanStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest request,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId,
            @AuthenticationPrincipal Jwt jwt) {
        return service.artisanStatus(id, request.status(), partner(jwt), admin(jwt), request.reason(), correlationId);
    }

    private ArtworkCommerceService.OfferCommand command(OfferRequest request) {
        return new ArtworkCommerceService.OfferCommand(request.artworkId(), request.artisanPartnerId(), request.saleType(),
                request.amount(), request.currencyCode(), request.availableQuantity(), request.countryCode(),
                request.internationalShipping(), request.customOrderAllowed(), request.status());
    }

    private boolean admin(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return roles != null && (roles.contains("ADMIN") || roles.contains("SUPER_ADMIN"));
    }

    private String partner(Jwt jwt) {
        Object partnerId = jwt.getClaims().get("partnerId");
        if (partnerId != null) return partnerId.toString();
        if (admin(jwt)) return jwt.getSubject();
        throw new SecurityException("Partner identity missing");
    }

    /**
     * Le pays porte par le jeton, exige par le catalogue.
     *
     * <p>Un jeton emis avant l'introduction de cette revendication est
     * <strong>valide</strong> : il manque seulement une information. La reponse
     * doit donc etre un <strong>401</strong> avec le code
     * {@code TOKEN_REFRESH_REQUIRED}, que le client HTTP du mobile sait
     * rattraper en rafraichissant le jeton
     * ({@code src/services/api/client.ts}) -- comme le fait deja
     * {@code TicketApiExceptionHandler}.</p>
     *
     * <p>C'etait un {@code IllegalStateException} nu, donc un <strong>500</strong>
     * via le gestionnaire de dernier recours : le mobile ne pouvait pas le
     * rattraper et la personne restait bloquee. Le {@code ResponseStatusException}
     * passe par {@code GlobalExceptionHandler.status(...)}, qui reconnait une
     * raison en forme de code et la place dans {@code code}.</p>
     */
    private String countryClaim(Jwt jwt) {
        String country = jwt.getClaimAsString("country");
        if (country == null || !country.matches("[A-Z]{2}")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "TOKEN_REFRESH_REQUIRED");
        }
        return country;
    }
}
