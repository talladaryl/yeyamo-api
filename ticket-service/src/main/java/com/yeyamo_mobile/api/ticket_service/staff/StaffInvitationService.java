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
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;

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
            @Value("${yeyamo.services.auth-url:http://auth-service:8082}") String authUrl,
            @Value("${yeyamo.services.user-url:http://user-service:8086}") String userUrl,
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
        StaffWindow window = windowFor(eventId);
        EventStaffAssignmentEntity assignment =
                tickets.assign(eventId, partnerId, authUserId, PARTNER_ROLE, window.from(), window.until());
        log.info("event=STAFF_INVITED partnerId={} assignmentId={} eventId={} validFrom={} validUntil={}",
                partnerId, assignment.getId(), eventId, window.from(), window.until());
        if (outbox != null) {
            outbox.publishStaffInvited(assignment.getId().toString(), eventId, authUserId, email,
                    PARTNER_ROLE.name(), window.title(), window.startAt(), window.from(), window.until());
        }
        return new PartnerTicketController.StaffByEmailResponse(assignment.getId(), displayName, eventId,
                PARTNER_ROLE);
    }

    /**
     * La fenetre pendant laquelle le controle est possible (T2-C 6.2).
     *
     * <p><strong>Le defaut corrige.</strong> La fenetre etait
     * {@code maintenant -> maintenant + 365 jours}, sans AUCUN lien avec les dates
     * de l'evenement. L'affectation de production le montre : valide du
     * 2026-12-22 au 2027-12-22, pour un evenement du 29 decembre. Un membre
     * d'equipe pouvait donc scanner un an durant, et le droit ne s'eteignait
     * jamais de lui-meme.</p>
     *
     * <p><strong>Les marges, documentees.</strong> {@link #DOORS_OPEN_BEFORE_START}
     * = 3 heures avant le debut : l'ouverture des portes, le temps d'installer
     * l'equipe et de laisser entrer les premiers. {@link #GRACE_AFTER_END} = 6
     * heures apres la fin : un evenement deborde, et un billet presente a la
     * sortie doit encore pouvoir etre verifie. Au-dela, le droit EXPIRE de
     * lui-meme -- c'est une comparaison de dates a chaque lecture, pas une tache
     * planifiee.</p>
     *
     * <p>Si event-service ne repond pas, on ne peut pas calculer la fenetre :
     * {@code EventDetailsClient.require} leve {@code DependencyUnavailableException},
     * rendue 503. Donner un droit de controle sans savoir quand il doit s'eteindre
     * serait pire que de faire reessayer.</p>
     */
    public static final Duration DOORS_OPEN_BEFORE_START = Duration.ofHours(3);
    public static final Duration GRACE_AFTER_END = Duration.ofHours(6);

    record StaffWindow(Instant from, Instant until, String title, Instant startAt) {}

    private StaffWindow windowFor(String eventId) {
        if (events == null) {
            // Dependance absente : on ne devine pas une fenetre, on refuse.
            throw new EventDetailsClient.DependencyUnavailableException();
        }
        EventDetailsClient.EventDetails details = events.require(eventId);
        Instant startAt = details.startAt();
        Instant endAt = details.endAt();
        // Une activite sans dates -- impossible en base, les deux colonnes sont
        // NOT NULL -- garderait l'ancienne fenetre plutot que d'echouer.
        Instant from = startAt != null ? startAt.minus(DOORS_OPEN_BEFORE_START) : Instant.now();
        Instant until = endAt != null ? endAt.plus(GRACE_AFTER_END)
                : from.plus(Duration.ofDays(1));
        return new StaffWindow(from, until, details.title(), startAt);
    }

    private OutboxService outbox;
    private EventDetailsClient events;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setOutbox(OutboxService value) { this.outbox = value; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEvents(EventDetailsClient value) { this.events = value; }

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
