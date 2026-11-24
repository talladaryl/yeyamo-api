package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;
import com.yeyamo_mobile.api.ticket_service.interfaces.rest.PartnerTicketController;

/**
 * Ajoute un membre d'équipe à partir de l'adresse e-mail de son compte YeYamo.
 *
 * <p>Trois précautions, et chacune a une raison :</p>
 * <ul>
 *   <li>l'adresse ne voyage que dans le <strong>corps</strong> de la requête interne,
 *       jamais dans une URL — une URL finit dans les journaux d'accès ;</li>
 *   <li>la réponse au partenaire ne porte que le <strong>nom affiché</strong> : ni
 *       l'adresse, ni l'identifiant du compte, ni rien d'autre ;</li>
 *   <li>les recherches sont <strong>limitées</strong> : sans cela, un partenaire
 *       pourrait essayer des adresses en série pour savoir qui a un compte.</li>
 * </ul>
 */
@Service
public class StaffInvitationService {
    /** Au-delà, la recherche est refusée pour une heure. */
    public static final int LOOKUPS_PER_HOUR = 20;
    /** Seul rôle qu'un partenaire peut attribuer : le contrôle des billets. */
    public static final StaffRole PARTNER_ROLE = StaffRole.ACCESS_CONTROLLER;

    private static final Logger log = LoggerFactory.getLogger(StaffInvitationService.class);

    private final TicketManagementService tickets;
    private final StaffLookupAttemptRepository attempts;
    private final RestClient auth;
    private final RestClient users;
    private final String internalToken;

    public StaffInvitationService(TicketManagementService tickets, StaffLookupAttemptRepository attempts,
            @Value("${yeyamo.services.auth-url:http://auth-service:8080}") String authUrl,
            @Value("${yeyamo.services.user-url:http://user-service:8080}") String userUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.tickets = tickets;
        this.attempts = attempts;
        this.internalToken = internalToken;
        this.auth = RestClient.builder().baseUrl(authUrl).requestFactory(requestFactory()).build();
        this.users = RestClient.builder().baseUrl(userUrl).requestFactory(requestFactory()).build();
    }

    @Transactional
    public PartnerTicketController.StaffByEmailResponse invite(String partnerId, String email, String eventId) {
        requireLookupAllowance(partnerId);
        attempts.save(new StaffLookupAttempt(partnerId));

        String authUserId = lookup(email);
        if (authUserId == null) {
            // Le même refus pour un compte inexistant et pour un compte inactif :
            // la réponse ne doit pas dire lequel des deux.
            throw new StaffAccountNotFoundException();
        }
        String displayName = displayName(authUserId);
        Instant from = Instant.now();
        Instant until = from.plus(Duration.ofDays(365));
        EventStaffAssignmentEntity assignment =
                tickets.assign(eventId, partnerId, authUserId, PARTNER_ROLE, from, until);
        log.info("event=STAFF_INVITED partnerId={} assignmentId={} eventId={}",
                partnerId, assignment.getId(), eventId);
        return new PartnerTicketController.StaffByEmailResponse(assignment.getId(), displayName, eventId,
                PARTNER_ROLE);
    }

    /** Le rôle demandé par un partenaire : seul le contrôle des billets est permis. */
    public void requirePartnerRole(StaffRole role) {
        if (role != null && role != PARTNER_ROLE) {
            throw new StaffRoleForbiddenException(role);
        }
    }

    private void requireLookupAllowance(String partnerId) {
        long recent = attempts.countSince(partnerId, Instant.now().minus(Duration.ofHours(1)));
        if (recent >= LOOKUPS_PER_HOUR) {
            throw new StaffLookupRateLimitedException(LOOKUPS_PER_HOUR);
        }
    }

    /** L'identifiant du compte actif portant cette adresse, ou {@code null}. */
    private String lookup(String email) {
        if (internalToken == null || internalToken.isBlank()) {
            throw new StaffLookupUnavailableException();
        }
        try {
            Map<?, ?> body = auth.post()
                    .uri("/internal/users/lookup-by-email")
                    .header("X-Internal-Token", internalToken)
                    .header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body(Map.of("email", email))
                    .retrieve()
                    .body(Map.class);
            return body == null ? null : Objects.toString(body.get("authUserId"), null);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            return null;
        } catch (RuntimeException failure) {
            // L'adresse recherchée n'apparaît pas dans la trace.
            log.warn("event=STAFF_LOOKUP_UNAVAILABLE reason={}", failure.getClass().getSimpleName());
            throw new StaffLookupUnavailableException();
        }
    }

    private String displayName(String authUserId) {
        try {
            Map<?, ?> profile = users.get()
                    .uri("/api/v1/users/{id}", authUserId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Map.class);
            return profile == null ? authUserId : Objects.toString(profile.get("displayName"), authUserId);
        } catch (RuntimeException ignored) {
            // Le nom affiché est un confort : son absence n'empêche pas l'ajout.
            return authUserId;
        }
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    /** Aucun compte YeYamo actif n'utilise cette adresse. */
    public static class StaffAccountNotFoundException extends RuntimeException {
        public StaffAccountNotFoundException() {
            super("Aucun compte YeYamo n'utilise cette adresse");
        }
    }

    /** Trop de recherches d'adresses pour ce partenaire. */
    public static class StaffLookupRateLimitedException extends RuntimeException {
        private final int limit;

        StaffLookupRateLimitedException(int limit) {
            super("Au maximum " + limit + " recherches par heure");
            this.limit = limit;
        }

        public int getLimit() {
            return limit;
        }
    }

    /** Un rôle qu'un partenaire n'a pas le droit d'attribuer. */
    public static class StaffRoleForbiddenException extends RuntimeException {
        StaffRoleForbiddenException(StaffRole role) {
            super("Un partenaire ne peut attribuer que le controle des billets, pas " + role);
        }
    }

    /** auth-service n'a pas répondu : l'ajout est refusé, jamais accepté à l'aveugle. */
    public static class StaffLookupUnavailableException extends RuntimeException {
        StaffLookupUnavailableException() {
            super("La recherche du compte est momentanement indisponible");
        }
    }
}
