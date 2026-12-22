package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.application.OrderService;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.staff.StaffInvitationService;

/**
 * Les refus métier de la billetterie, rendus sous la forme attendue par les clients :
 * un code, un message et des détails exploitables.
 */
@RestControllerAdvice
public class TicketBusinessExceptionHandler {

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

    /** Une dependance muette refuse l'ecriture : jamais d'acceptation a l'aveugle. */
    @ExceptionHandler({ EventDetailsClient.DependencyUnavailableException.class,
            StaffInvitationService.StaffLookupUnavailableException.class })
    ResponseEntity<Problem> unavailable(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Problem("DEPENDENCY_UNAVAILABLE",
                exception.getMessage(), Map.of(), Instant.now()));
    }

    public record Problem(String code, String detail, Map<String, Object> details, Instant timestamp) {}
}
