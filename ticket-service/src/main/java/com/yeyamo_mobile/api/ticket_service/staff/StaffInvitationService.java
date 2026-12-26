package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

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
 * Ajoute un membre d'équipe à partir de son adresse e-mail, qu'il ait déjà un
 * compte YeYamo ou non (T2-D 5.1).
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

    /**
     * Invite un membre d'equipe par son adresse (T2-D 5.1).
     *
     * <p><strong>Ce qui changeait tout.</strong> Quand aucun compte ne portait
     * l'adresse, cette methode levait {@code StaffAccountNotFoundException},
     * rendue en {@code 404 STAFF_ACCOUNT_NOT_FOUND}. Deux consequences : un
     * organisateur ne pouvait pas inviter son equipe avant qu'elle s'inscrive,
     * et surtout la reponse DISAIT a qui la demandait si une adresse a un compte
     * YeYamo ou non -- une liste d'adresses essayees en serie donnait la liste
     * des comptes, malgre la limite de {@value #LOOKUPS_PER_HOUR} par heure.</p>
     *
     * <p><strong>La reponse est desormais la MEME dans les deux cas.</strong>
     * Compte existant : l'affectation est creee tout de suite. Compte absent :
     * une invitation en attente est gardee, et un courriel part. Dans les deux
     * cas l'organisateur lit « Invitation envoyee », et rien dans la reponse ne
     * permet de distinguer les deux chemins -- ni le code, ni le nom affiche, qui
     * n'est plus rendu.</p>
     *
     * <p>La limite de recherches reste en place : elle ne protege plus un secret
     * que la reponse trahissait, mais elle borne toujours ce qu'un partenaire
     * peut demander a auth-service.</p>
     */
    @Transactional
    public PartnerTicketController.StaffByEmailResponse invite(String partnerId, String email, String eventId) {
        requireLookupAllowance(partnerId);
        attempts.save(new StaffLookupAttempt(partnerId));

        // La recherche d'abord, la fenetre ensuite : les DEUX chemins ont besoin
        // de la fenetre -- le compte existant pour son droit de controle, le
        // compte absent pour la date d'expiration de son invitation --, donc
        // l'ordre ne revele rien. Le garder tel quel preserve en revanche l'ordre
        // des refus : un jeton interne absent reste une
        // StaffLookupUnavailableException, et non une dependance indisponible.
        String authUserId = lookup(email);
        StaffWindow window = windowFor(eventId);

        if (authUserId != null) {
            EventStaffAssignmentEntity assignment =
                    tickets.assign(eventId, partnerId, authUserId, PARTNER_ROLE, window.from(), window.until());
            log.info("event=STAFF_INVITED partnerId={} assignmentId={} eventId={} validFrom={} validUntil={}",
                    partnerId, assignment.getId(), eventId, window.from(), window.until());
            if (outbox != null) {
                outbox.publishStaffInvited(assignment.getId().toString(), eventId, authUserId, email,
                        PARTNER_ROLE.name(), window.title(), window.startAt(), window.from(), window.until());
            }
            return PartnerTicketController.StaffByEmailResponse.sent(eventId, PARTNER_ROLE);
        }

        UUID invitationId = rememberForLater(partnerId, eventId, email, window);
        return PartnerTicketController.StaffByEmailResponse.sent(eventId, PARTNER_ROLE, invitationId);
    }

    /**
     * Invite un membre d'equipe par son « @identifiant » (H2 1.4).
     *
     * <p><strong>Pourquoi un second chemin.</strong> L'etape « Equipe » du
     * parcours de creation doit pouvoir inviter quelqu'un que l'organisateur
     * connait sur YeYamo sans lui demander son adresse e-mail -- qu'il n'a
     * souvent pas, et qu'il n'a pas a connaitre. Un @identifiant est public : il
     * figure dans les liens et sur le profil.</p>
     *
     * <p><strong>Ce qui differe de l'invitation par adresse.</strong> Un
     * identifiant qui ne designe personne est dit INTROUVABLE, la ou une adresse
     * inconnue donne la meme reponse qu'une adresse connue (T2-D 5.1). Ce n'est
     * pas une incoherence : l'enjeu de T2-D 5.1 etait de ne pas reveler QUI a un
     * compte YeYamo a partir d'une adresse e-mail, information que le partenaire
     * n'a pas autrement. Un @identifiant, lui, est deja visible de tous -- il est
     * meme resolu publiquement par {@code GET /users/handle/&#123;handle&#125;} --
     * donc le refus ne porte aucun secret. Et il n'y a rien a « garder pour plus
     * tard » : un identifiant n'existe que s'il a deja un compte.</p>
     *
     * <p>Le role est le meme -- {@link #PARTNER_ROLE} -- et la fenetre aussi : le
     * droit s'eteint de lui-meme apres l'evenement.</p>
     *
     * <p>La limite de recherches s'applique comme pour l'adresse : elle borne ce
     * qu'un partenaire peut demander, ici a user-service.</p>
     */
    @Transactional
    public PartnerTicketController.StaffByEmailResponse inviteByHandle(String partnerId, String handle,
            String eventId) {
        requireLookupAllowance(partnerId);
        attempts.save(new StaffLookupAttempt(partnerId));

        String authUserId = lookupByHandle(handle);
        if (authUserId == null) {
            throw new StaffHandleNotFoundException();
        }
        StaffWindow window = windowFor(eventId);
        EventStaffAssignmentEntity assignment =
                tickets.assign(eventId, partnerId, authUserId, PARTNER_ROLE, window.from(), window.until());
        log.info("event=STAFF_INVITED_BY_HANDLE partnerId={} assignmentId={} eventId={} validUntil={}",
                partnerId, assignment.getId(), eventId, window.until());
        if (outbox != null) {
            // Aucune adresse : le compte existe, la notification part par son
            // identifiant -- c'est le chemin ordinaire.
            outbox.publishStaffInvited(assignment.getId().toString(), eventId, authUserId, null,
                    PARTNER_ROLE.name(), window.title(), window.startAt(), window.from(), window.until());
        }
        return PartnerTicketController.StaffByEmailResponse.sent(eventId, PARTNER_ROLE);
    }

    /**
     * L'identifiant du compte que designe ce « @identifiant », ou {@code null}.
     *
     * <p>Le « @ » de tete est retire ici : l'organisateur le tape, l'index ne le
     * porte pas. L'identifiant voyage dans l'URL -- contrairement a une adresse
     * e-mail -- parce qu'il est public ; il n'apparait pas pour autant dans le
     * journal de ce service.</p>
     *
     * <p>Visible dans le paquet, et non privee : {@code StaffInvitationByHandleTest}
     * la remplace pour eprouver la regle sans reseau. Le constructeur fabrique ses
     * propres {@code RestClient} a partir d'URL, donc rien d'autre ne peut etre
     * substitue.</p>
     */
    String lookupByHandle(String handle) {
        String trimmed = handle == null ? "" : handle.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.isBlank()) {
            return null;
        }
        if (internalToken == null || internalToken.isBlank()) {
            throw new StaffLookupUnavailableException();
        }
        try {
            Map<?, ?> body = users.get()
                    .uri(uriBuilder -> uriBuilder.path("/internal/users/by-handle")
                            .queryParam("handle", handle.trim().replaceFirst("^@", ""))
                            .build())
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Map.class);
            return body == null ? null : Objects.toString(body.get("authUserId"), null);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            return null;
        } catch (RuntimeException failure) {
            log.warn("event=STAFF_HANDLE_LOOKUP_UNAVAILABLE reason={}", failure.getClass().getSimpleName());
            throw new StaffLookupUnavailableException();
        }
    }

    /**
     * Garde l'invitation jusqu'a ce qu'un compte porte cette adresse.
     *
     * <p>Idempotent : reinviter la meme adresse pour le meme evenement renouvelle
     * la ligne existante -- sa date d'expiration suit l'evenement, qui a pu etre
     * deplace -- au lieu d'en creer une seconde. L'index unique
     * {@code (event_id, email_hash)} le garantit de toute facon.</p>
     *
     * <p>Le courriel part par la boite d'envoi, comme toute notification : il ne
     * doit pas dependre de la reussite d'un appel sortant dans la transaction.
     * Son adresse n'apparait NULLE PART dans le journal.</p>
     */
    private UUID rememberForLater(String partnerId, String eventId, String email, StaffWindow window) {
        if (pending == null) {
            // Depot absent -- tests unitaires construits a la main : on ne peut
            // pas garder l'invitation, et la dire envoyee serait mentir.
            throw new StaffAccountNotFoundException();
        }
        String emailHash = InvitedEmail.hash(email);
        /*
         * L'expiration est la FIN de l'evenement, et non la fin de la fenetre de
         * controle -- qui court six heures de plus. Passe l'evenement, rejoindre
         * son equipe n'a plus d'objet : creer un compte a ce moment-la donnerait
         * un droit de scan sur une soiree deja finie.
         *
         * Sans date de fin -- impossible en base, la colonne est NOT NULL --, la
         * fin de la fenetre sert de repli plutot que de refuser l'invitation.
         */
        Instant expiresAt = window.endAt() != null ? window.endAt() : window.until();
        PendingStaffInvitation invitation = pending.findByEventIdAndEmailHash(eventId, emailHash).orElse(null);
        if (invitation == null) {
            invitation = new PendingStaffInvitation(eventId, emailHash, PARTNER_ROLE, partnerId, expiresAt);
        } else {
            invitation.renew(PARTNER_ROLE, partnerId, expiresAt);
        }
        pending.save(invitation);
        log.info("event=STAFF_INVITATION_PENDING partnerId={} invitationId={} eventId={} expiresAt={}",
                partnerId, invitation.getId(), eventId, expiresAt);
        if (outbox != null) {
            outbox.publishStaffInvitationPending(invitation.getId().toString(), eventId, email,
                    PARTNER_ROLE.name(), window.title(), window.startAt(), expiresAt);
        }
        return invitation.getId();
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

    record StaffWindow(Instant from, Instant until, String title, Instant startAt, Instant endAt) {}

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
        return new StaffWindow(from, until, details.title(), startAt, endAt);
    }

    private OutboxService outbox;
    private EventDetailsClient events;
    private PendingStaffInvitationRepository pending;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPending(PendingStaffInvitationRepository value) { this.pending = value; }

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

    /**
     * Les noms affiches d'un lot de comptes (H2, correction de la liste d'equipe).
     *
     * <p><strong>Le defaut corrige.</strong> {@code PartnerTicketController
     * .staffResponse} appelait {@code /api/v1/users/{id}} avec
     * {@code UUID.fromString(x.getUserId())}. Or {@code user_id} d'une affectation
     * est un identifiant de COMPTE -- numerique en production (« 5 », « 57 ») --,
     * pas un identifiant de profil : {@code UUID.fromString("57")} levait
     * {@code IllegalArgumentException}, avalee par le {@code catch
     * (RuntimeException ignored)}, et la liste affichait donc l'identifiant brut a
     * la place du nom. Pour TOUS les membres, depuis toujours. Et cette methode-ci
     * portait la meme erreur sous une autre forme -- l'identifiant passe en
     * {@code @PathVariable UUID} ne se liait pas, donc 400 -- mais plus personne
     * ne l'appelait depuis T2-D 5.1.</p>
     *
     * <p>La bonne route existait deja : {@code GET /internal/users/display-names}
     * (CP 8.2) prend des identifiants de COMPTE et ne rend que le nom. Elle prend
     * un LOT, donc une liste de dix membres fait un appel et non dix.</p>
     *
     * <p>Un nom introuvable n'est pas une erreur : la cle est simplement absente
     * de la table, et l'appelant decide quoi afficher. Un appel qui echoue rend
     * une table vide -- un nom est un confort, son absence ne doit pas faire
     * disparaitre la liste de l'equipe.</p>
     */
    public Map<String, String> displayNames(java.util.Collection<String> authUserIds) {
        if (authUserIds == null || authUserIds.isEmpty()) {
            return Map.of();
        }
        java.util.List<String> requested = authUserIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .limit(100)
                .toList();
        if (requested.isEmpty() || internalToken == null || internalToken.isBlank()) {
            return Map.of();
        }
        try {
            java.util.List<?> rows = users.get()
                    .uri(uriBuilder -> {
                        uriBuilder.path("/internal/users/display-names");
                        requested.forEach(id -> uriBuilder.queryParam("authUserIds", id));
                        return uriBuilder.build();
                    })
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(java.util.List.class);
            if (rows == null) {
                return Map.of();
            }
            Map<String, String> names = new java.util.LinkedHashMap<>();
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)) {
                    continue;
                }
                String id = Objects.toString(entry.get("authUserId"), null);
                String name = Objects.toString(entry.get("displayName"), null);
                if (id != null && name != null && !name.isBlank()) {
                    names.put(id, name);
                }
            }
            return names;
        } catch (RuntimeException failure) {
            log.warn("event=STAFF_DISPLAY_NAMES_UNAVAILABLE count={} reason={}",
                    requested.size(), failure.getClass().getSimpleName());
            return Map.of();
        }
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    /** Aucun compte ne porte ce « @identifiant » (H2 1.4). */
    public static class StaffHandleNotFoundException extends RuntimeException {
        StaffHandleNotFoundException() {
            super("Aucun compte ne porte cet identifiant");
        }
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
