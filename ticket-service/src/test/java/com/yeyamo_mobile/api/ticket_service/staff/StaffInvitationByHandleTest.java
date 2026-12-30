package com.yeyamo_mobile.api.ticket_service.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;

/**
 * H2 1.4 - Inviter un membre d'equipe par son « @identifiant ».
 *
 * <p><strong>Ce qui manquait.</strong> L'equipe ne pouvait etre invitee que par
 * ADRESSE E-MAIL ({@code POST /staff/by-email}, T2-D 5.1). Un organisateur qui
 * connait son controleur sur YeYamo devait donc lui demander son adresse -- qu'il
 * n'a souvent pas, et qu'il n'a pas a connaitre -- alors que le @identifiant est
 * public et deja affiche sur le profil.</p>
 *
 * <p><strong>Ce qui est verifie ici.</strong> Le role accorde, la fenetre de
 * validite (qui doit suivre l'evenement, pas durer un an), le « @ » de tete
 * tolere, l'identifiant inconnu refuse explicitement, et la limite de recherches
 * qui s'applique avant tout appel sortant.</p>
 */
class StaffInvitationByHandleTest {

    /*
     * Les dates sont RELATIVES a maintenant, et non figees.
     *
     * <p>Elles valaient « 2026-12-29T18:00:00Z » et « 2026-12-29T23:00:00Z ».
     * Ces tests ont donc vecu un jour : le 30/12, l'evenement etait passe, et
     * l'invitation expirait au lieu d'attendre. Sept verifications sont tombees
     * d'un coup, sans qu'une seule ligne de code ait change.</p>
     *
     * <p>Une date de test qui se perime est un faux rouge qui finit par etre
     * ignore. Les deux bornes suivent desormais l'horloge, en gardant le meme
     * ecart de cinq heures.</p>
     */
    private static final Instant START = Instant.now().plus(Duration.ofDays(2));
    private static final Instant END = START.plus(Duration.ofHours(5));

    private final TicketManagementService tickets = mock(TicketManagementService.class);
    private final StaffLookupAttemptRepository attempts = mock(StaffLookupAttemptRepository.class);

    @Test
    @DisplayName("Le role accorde est le controle des billets, et rien d'autre")
    void theGrantedRoleIsTheScannerRole() {
        Recording service = service("@scanneur-officiel", "auth-77");

        service.inviteByHandle("partner-1", "@scanneur-officiel", "event-1");

        verify(tickets).assign(eq("event-1"), eq("partner-1"), eq("auth-77"),
                eq(StaffRole.ACCESS_CONTROLLER), any(), any());
    }

    /**
     * La fenetre suit l'evenement : c'est le defaut corrige par T2-C 6.2, et il ne
     * doit pas revenir par ce nouveau chemin.
     */
    @Test
    @DisplayName("La fenetre va de trois heures avant le debut a six heures apres la fin")
    void theWindowFollowsTheEvent() {
        Recording service = service("scanneur-officiel", "auth-77");

        service.inviteByHandle("partner-1", "scanneur-officiel", "event-1");

        assertEquals(START.minus(StaffInvitationService.DOORS_OPEN_BEFORE_START), service.from,
                "le droit commence a l'ouverture des portes");
        assertEquals(END.plus(StaffInvitationService.GRACE_AFTER_END), service.until,
                "et s'eteint de lui-meme apres l'evenement");
        assertEquals(Duration.ofHours(14), Duration.between(service.from, service.until),
                "soit la duree de l'evenement plus les deux marges, et non un an");
    }

    @Test
    @DisplayName("Le « @ » de tete est tolere")
    void theLeadingAtSignIsAccepted() {
        Recording withAt = service("@scanneur-officiel", "auth-77");
        withAt.inviteByHandle("partner-1", "@scanneur-officiel", "event-1");
        assertEquals("scanneur-officiel", withAt.askedFor,
                "l'index ne porte pas le @ : il doit etre retire avant la recherche");

        Recording withoutAt = service("scanneur-officiel", "auth-77");
        withoutAt.inviteByHandle("partner-1", "scanneur-officiel", "event-1");
        assertEquals("scanneur-officiel", withoutAt.askedFor);
    }

    /**
     * Un identifiant inconnu est dit INTROUVABLE -- contrairement a une adresse.
     *
     * <p>Un @identifiant est public : le refus ne revele rien que le profil
     * n'affiche deja. Et il n'y a rien a garder pour plus tard, un identifiant
     * n'existant que s'il a deja un compte.</p>
     */
    @Test
    @DisplayName("Un identifiant que personne ne porte est refuse explicitement")
    void anUnknownHandleIsRefused() {
        Recording service = service("scanneur-officiel", null);

        assertThrows(StaffInvitationService.StaffHandleNotFoundException.class,
                () -> service.inviteByHandle("partner-1", "scanneur-officiel", "event-1"));

        verify(tickets, never()).assign(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    @DisplayName("Un identifiant vide ne declenche aucune recherche")
    void anEmptyHandleLooksUpNothing() {
        Recording service = service("", null);

        assertThrows(StaffInvitationService.StaffHandleNotFoundException.class,
                () -> service.inviteByHandle("partner-1", "   ", "event-1"));

        assertNull(service.askedFor, "rien ne doit partir vers user-service");
    }

    /** La limite de recherches s'applique AVANT tout appel sortant. */
    @Test
    @DisplayName("Au-dela de vingt recherches par heure, l'invitation est refusee")
    void lookupsAreRateLimitedHereToo() {
        when(attempts.countSince(anyString(), any(Instant.class)))
                .thenReturn((long) StaffInvitationService.LOOKUPS_PER_HOUR);
        Recording service = service("scanneur-officiel", "auth-77");

        var refused = assertThrows(StaffInvitationService.StaffLookupRateLimitedException.class,
                () -> service.inviteByHandle("partner-1", "scanneur-officiel", "event-1"));

        assertEquals(StaffInvitationService.LOOKUPS_PER_HOUR, refused.getLimit());
        assertNull(service.askedFor, "la limite doit precéder la recherche");
        verify(attempts, never()).save(any());
        verify(tickets, never()).assign(anyString(), anyString(), anyString(), any(), any(), any());
    }

    // ---- doublures -------------------------------------------------------

    /**
     * Le service, avec sa recherche remplacee.
     *
     * <p>Le constructeur fabrique ses propres {@code RestClient} a partir d'URL :
     * rien ne peut etre injecte, d'ou cette sous-classe.</p>
     */
    private class Recording extends StaffInvitationService {
        private final String known;
        private final String authUserId;
        String askedFor;
        Instant from;
        Instant until;

        Recording(String known, String authUserId) {
            super(tickets, attempts, "http://auth", "http://users", "jeton-de-test");
            this.known = known;
            this.authUserId = authUserId;
        }

        @Override
        String lookupByHandle(String handle) {
            String trimmed = handle == null ? "" : handle.trim().replaceFirst("^@", "");
            if (trimmed.isBlank()) {
                return null;
            }
            askedFor = trimmed;
            return trimmed.equals(known.replaceFirst("^@", "")) ? authUserId : null;
        }
    }

    private Recording service(String known, String authUserId) {
        Recording service = new Recording(known, authUserId);
        service.setEvents(new EventDetailsClient("http://event-service", "jeton") {
            @Override
            public EventDetails require(String eventId) {
                return new EventDetails(UUID.randomUUID(), 100, "partner-1", "owner-1",
                        START, END, "CM", "Concert au Palais", null, "Palais des sports", "PUBLISHED",
                        null);
            }
        });
        when(tickets.assign(anyString(), anyString(), anyString(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    service.from = invocation.getArgument(4);
                    service.until = invocation.getArgument(5);
                    EventStaffAssignmentEntity assignment = new EventStaffAssignmentEntity();
                    assignment.setId(UUID.randomUUID());
                    return assignment;
                });
        return service;
    }

    /** Conserve : la liste sert a documenter ce que le partenaire ne peut PAS accorder. */
    @Test
    @DisplayName("Les autres roles restent hors de portee du partenaire")
    void theOtherRolesStayOutOfReach() {
        List<StaffRole> forbidden = new ArrayList<>(
                List.of(StaffRole.EVENT_MANAGER, StaffRole.CASHIER, StaffRole.SUPERVISOR));
        Recording service = service("scanneur-officiel", "auth-77");
        for (StaffRole role : forbidden) {
            assertThrows(StaffInvitationService.StaffRoleForbiddenException.class,
                    () -> service.requirePartnerRole(role));
        }
    }
}
