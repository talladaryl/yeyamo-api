package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.application.InventoryService;
import com.yeyamo_mobile.api.ticket_service.application.OrderService;
import com.yeyamo_mobile.api.ticket_service.application.TicketIssuanceService;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.staff.StaffInvitationService;

/**
 * Les refus métier de la billetterie, rendus sous la forme attendue par les clients :
 * un code, un message et des détails exploitables.
 */
@RestControllerAdvice
public class TicketBusinessExceptionHandler {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(TicketBusinessExceptionHandler.class);

    /**
     * CP 4.1. Un type de billet payant, refuse a la creation.
     *
     * <p>409 et non 422 : la demande est bien formee, c'est l'etat du produit qui
     * la refuse -- les paiements ne sont pas encore ouverts. Le code est distinct
     * de {@code PAID_TICKETS_DISABLED}, qui refuse une COMMANDE de billet payant :
     * l'un parle au partenaire qui cree, l'autre a l'acheteur.</p>
     */
    @ExceptionHandler(TicketManagementService.PaidTicketTypesUnavailableException.class)
    ResponseEntity<Problem> paidTypesUnavailable(TicketManagementService.PaidTicketTypesUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("PAID_TICKETS_UNAVAILABLE",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    @ExceptionHandler(TicketManagementService.TicketPriceTooLowException.class)
    ResponseEntity<Problem> priceTooLow(TicketManagementService.TicketPriceTooLowException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new Problem("TICKET_PRICE_TOO_LOW",
                exception.getMessage(), Map.of("minimum", exception.getMinimum()), Instant.now()));
    }

    // R2 lot B : un billet payant commande alors que la V1 n'en vend aucun.
    // UNPROCESSABLE_CONTENT, et non UNPROCESSABLE_ENTITY qui est depreciee depuis
    // Spring 7 -- meme code 422.
    @ExceptionHandler(OrderService.PaidTicketsDisabledException.class)
    ResponseEntity<Problem> paidTicketsDisabled(OrderService.PaidTicketsDisabledException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(new Problem("PAID_TICKETS_DISABLED",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    @ExceptionHandler(OrderService.FreeTicketLimitReachedException.class)
    ResponseEntity<Problem> freeLimit(OrderService.FreeTicketLimitReachedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("FREE_TICKET_LIMIT_REACHED",
                exception.getMessage(), Map.of("limit", exception.getLimit()), Instant.now()));
    }

    @ExceptionHandler(OrderService.PaymentDetailsRequiredException.class)
    ResponseEntity<Problem> paymentDetails(OrderService.PaymentDetailsRequiredException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new Problem(exception.getCode(),
                exception.getMessage(), Map.of(), Instant.now()));
    }

    @ExceptionHandler(TicketManagementService.TicketCapacityExceededException.class)
    ResponseEntity<Problem> capacityExceeded(TicketManagementService.TicketCapacityExceededException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKET_CAPACITY_EXCEEDED",
                exception.getMessage(),
                Map.of("capacity", exception.getCapacity(), "requested", exception.getRequested()), Instant.now()));
    }

    @ExceptionHandler(TicketManagementService.TicketSalesPeriodInvalidException.class)
    ResponseEntity<Problem> salesPeriod(TicketManagementService.TicketSalesPeriodInvalidException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new Problem("TICKET_SALES_PERIOD_INVALID",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    @ExceptionHandler(TicketManagementService.TicketTypeHasSalesException.class)
    ResponseEntity<Problem> typeHasSales(TicketManagementService.TicketTypeHasSalesException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKET_TYPE_HAS_SALES",
                exception.getMessage(), Map.of("issued", exception.getIssued()), Instant.now()));
    }

    @ExceptionHandler(TicketManagementService.TicketQuantityBelowSoldException.class)
    ResponseEntity<Problem> quantityBelowSold(TicketManagementService.TicketQuantityBelowSoldException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKET_QUANTITY_BELOW_SOLD",
                exception.getMessage(), Map.of("issued", exception.getIssued()), Instant.now()));
    }

    @ExceptionHandler(StaffInvitationService.StaffAccountNotFoundException.class)
    ResponseEntity<Problem> staffNotFound(StaffInvitationService.StaffAccountNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Problem("STAFF_ACCOUNT_NOT_FOUND",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    /**
     * Un @identifiant inconnu : 404, et c'est voulu (H2 1.4).
     *
     * <p>Contrairement a une adresse e-mail, un @identifiant est public. Le dire
     * introuvable ne revele donc aucun secret, et l'organisateur doit pouvoir
     * corriger sa saisie plutot que croire son invitation partie.</p>
     */
    @ExceptionHandler(StaffInvitationService.StaffHandleNotFoundException.class)
    ResponseEntity<Problem> staffHandleNotFound(StaffInvitationService.StaffHandleNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Problem("STAFF_HANDLE_NOT_FOUND",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    @ExceptionHandler(StaffInvitationService.StaffLookupRateLimitedException.class)
    ResponseEntity<Problem> staffRateLimited(StaffInvitationService.StaffLookupRateLimitedException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(new Problem("STAFF_LOOKUP_RATE_LIMITED",
                exception.getMessage(), Map.of("limit", exception.getLimit()), Instant.now()));
    }

    @ExceptionHandler(StaffInvitationService.StaffRoleForbiddenException.class)
    ResponseEntity<Problem> staffRole(StaffInvitationService.StaffRoleForbiddenException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Problem("STAFF_ROLE_FORBIDDEN",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    /**
     * Le QR n'a pas pu etre signe : aucun billet n'a ete emis (C.1).
     *
     * <p>503 et non 500 : la cause est une indisponibilite -- typiquement une cle
     * de signature absente --, l'acheteur n'y est pour rien, et le geste se
     * reessaie. Le message dit explicitement que rien n'a ete enregistre, pour
     * qu'une personne qui le lit ne cherche pas un billet qui n'existe pas.</p>
     */
    @ExceptionHandler(TicketIssuanceService.QrGenerationFailedException.class)
    ResponseEntity<Problem> qrUnavailable(TicketIssuanceService.QrGenerationFailedException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Problem("TICKET_QR_UNAVAILABLE",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    /** Une dependance muette refuse l'ecriture : jamais d'acceptation a l'aveugle. */
    @ExceptionHandler({ EventDetailsClient.DependencyUnavailableException.class,
            StaffInvitationService.StaffLookupUnavailableException.class })
    ResponseEntity<Problem> unavailable(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Problem("DEPENDENCY_UNAVAILABLE",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    /**
     * Deux fois la meme categorie sur un evenement : 409 (T2-C 4.2).
     *
     * <p>Un index UNIQUE la refuse deja en base ; ce gestionnaire existe pour que
     * l'application recoive un code et le nom de la categorie, au lieu d'une
     * violation de contrainte rendue 500.</p>
     */
    @ExceptionHandler(TicketManagementService.DuplicateTicketCategoryException.class)
    ResponseEntity<Problem> duplicateCategory(TicketManagementService.DuplicateTicketCategoryException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKET_CATEGORY_ALREADY_USED",
                "Cette catégorie est déjà définie pour cet événement.",
                Map.of("category", exception.getCategory().name()), Instant.now()));
    }

    /**
     * Plus de place : 409 {@code TICKETS_SOLD_OUT} (T2-C 3, etape 5).
     *
     * <p>{@code InsufficientInventoryException} n'etait mappe par personne : une
     * categorie epuisee rendait 500, indiscernable d'une panne. Le decompte,
     * lui, etait deja sur : {@code findByIdForUpdate} pose un verrou pessimiste
     * sur le type de billet avant {@code canReserve} puis {@code reserve}, dans
     * une seule transaction -- deux demandes concurrentes pour la derniere place
     * ne peuvent pas reussir toutes les deux. Ce qui manquait etait le REFUS
     * lisible.</p>
     */
    @ExceptionHandler(InventoryService.InsufficientInventoryException.class)
    ResponseEntity<Problem> soldOut(InventoryService.InsufficientInventoryException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKETS_SOLD_OUT",
                "Il ne reste plus assez de places dans cette catégorie.", Map.of(), Instant.now()));
    }

    /** Le maximum par personne, avec sa valeur pour que l'écran puisse la dire. */
    @ExceptionHandler(InventoryService.MaxTicketsPerBuyerException.class)
    ResponseEntity<Problem> maxPerBuyer(InventoryService.MaxTicketsPerBuyerException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("TICKET_MAX_PER_BUYER",
                "Vous avez atteint le nombre maximum de billets pour cet événement.",
                Map.of("maximum", exception.getMaximum(), "alreadyHeld", exception.getAlreadyHeld()),
                Instant.now()));
    }

    /** L'activité est terminée : 409 {@code EVENT_CLOSED}, jamais un billet. */
    @ExceptionHandler(InventoryService.EventClosedException.class)
    ResponseEntity<Problem> eventClosed(InventoryService.EventClosedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Problem("EVENT_CLOSED",
                "Cet événement est terminé.",
                Map.of("closedAt", String.valueOf(exception.getClosedAt())), Instant.now()));
    }

    /**
     * Un refus de DROIT, rendu 403 et non 500 (T2-C 1.1).
     *
     * <p><strong>Le defaut corrige.</strong> Quinze emplacements de ce service
     * levent {@code SecurityException} -- « Partner mismatch », « Ticket does not
     * belong to user », « Hold does not belong to user », « Staff member is not
     * assigned to this event », « Partner permission denied » dans
     * {@code PartnerTicketController.allow}. AUCUN n'etait mappe : chacun
     * ressortait en 500, ce qui rend un refus legitime indiscernable d'une panne
     * et empeche le mobile de l'afficher correctement. C'est la seconde cause
     * des 500 de C3, et elle touchait TOUTES les routes du controleur
     * partenaire, pas seulement la liste des types.</p>
     *
     * <p>Le message n'est jamais celui de l'exception : il ne doit dire ni quel
     * partenaire, ni quel compte, ni quel evenement. Le detail technique reste
     * dans les journaux du serveur.</p>
     */
    @ExceptionHandler(SecurityException.class)
    ResponseEntity<Problem> forbidden(SecurityException exception) {
        log.warn("event=TICKET_ACCESS_DENIED reason={}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Problem("TICKET_ACCESS_DENIED",
                "Vous n'avez pas l'autorisation d'accéder à cette billetterie.", Map.of(), Instant.now()));
    }

    /**
     * Une ressource de billetterie absente, rendue 404 et non 500 (T2-C 1.1).
     *
     * <p>Les {@code .orElseThrow()} sans argument de {@code TicketManagementService}
     * levent {@code NoSuchElementException} : une configuration, un type ou une
     * affectation introuvable sortait en 500. Le cas « evenement sans
     * billetterie » ne passe plus par ici -- il rend desormais une liste vide --
     * mais un identifiant inconnu reste une ressource absente.</p>
     *
     * <p>L'avertissement est volontaire : si un {@code NoSuchElementException}
     * venait d'un defaut de programmation plutot que d'un identifiant inconnu,
     * ce journal le montre au lieu de le masquer derriere un 404 silencieux.</p>
     */
    @ExceptionHandler(java.util.NoSuchElementException.class)
    ResponseEntity<Problem> notFound(java.util.NoSuchElementException exception) {
        log.warn("event=TICKET_RESOURCE_NOT_FOUND type={}", exception.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Problem("TICKET_RESOURCE_NOT_FOUND",
                "Cette ressource de billetterie est introuvable.", Map.of(), Instant.now()));
    }

    public record Problem(String code, String detail, Map<String, Object> details, Instant timestamp) {}
}
