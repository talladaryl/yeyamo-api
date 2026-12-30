package com.yeyamo_mobile.api.ticket_service.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.staff.PendingStaffInvitationTests.MemoryInvitations;
import com.yeyamo_mobile.api.ticket_service.staff.PendingStaffInvitationTests.RecordingTickets;

/**
 * H2 1.4 - Une invitation ne se consomme que sur une adresse PROUVEE.
 *
 * <p><strong>La faille.</strong> {@link PendingStaffInvitationConsumer} accorde
 * un droit de controle d'acces ({@code ACCESS_CONTROLLER}) sur la seule foi
 * d'une adresse portee par {@code user.created}. Or, sur le chemin adresse +
 * mot de passe, auth-service emet cet evenement A L'INSCRIPTION
 * ({@code AuthService:204}), AVANT meme d'envoyer le code de verification
 * ({@code :205}) : le compte est {@code PENDING} et personne n'a prouve que
 * l'adresse lui appartient.</p>
 *
 * <p><strong>Ce que cela permettait.</strong> Soit une organisatrice qui invite
 * {@code scanneur@exemple.test} a controler les entrees de son concert. Il
 * suffisait a un tiers de s'inscrire avec cette adresse -- sans jamais recevoir
 * ni saisir le code, puisqu'il n'a pas la boite -- pour que :</p>
 * <ol>
 *   <li>l'invitation soit CONSOMMEE a son profit, donc</li>
 *   <li>le vrai invite, en s'inscrivant ensuite, ne trouve plus rien, et</li>
 *   <li>un droit de scan dormant existe sur l'evenement, au nom de quelqu'un que
 *       l'organisatrice n'a jamais invite.</li>
 * </ol>
 *
 * <p>Le droit ne donne pas acces a la caisse ni aux recettes, mais il laisse
 * valider ou refuser des billets a l'entree : c'est une elevation de privilege
 * (STRIDE : E), obtenue par usurpation d'identite (S), et elle prive le vrai
 * invite de son acces (D).</p>
 *
 * <p><strong>La regle.</strong> Deux declencheurs, et deux seulement : un
 * {@code user.created} qui porte {@code emailVerified = true} (le chemin OAuth,
 * ou le fournisseur a deja prouve l'adresse), ou un {@code user.email_verified}
 * (le chemin par code, quand la preuve arrive). Rien d'autre. La moitie
 * emettrice de cette preuve est {@code EmailProofIsPublishedTest} cote
 * auth-service.</p>
 */
class InvitationNotConsumedBeforeEmailVerificationTest {

    private static final String EMAIL = "scanneur@exemple.test";
    private static final String EVENT = "event-1";
    private static final String PARTNER = "partner-1";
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

    // ---- le coeur de la regle --------------------------------------------

    /**
     * L'assertion qui etait ROUGE : l'inscription non verifiee consommait
     * l'invitation.
     */
    @Test
    @DisplayName("Un compte cree sans adresse verifiee ne consomme PAS l'invitation")
    void anUnverifiedAccountDoesNotConsumeTheInvitation() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();

        consumer(invitations, tickets).consume(userCreated("auth-99", EMAIL, false));

        assertTrue(tickets.assignments.isEmpty(), "aucun droit de controle ne doit etre accorde");
        assertEquals(PendingStaffInvitation.Status.PENDING, status(invitations),
                "l'invitation doit rester disponible pour le VRAI invite");
        assertEquals(null, invitations.stored.values().iterator().next().getConsumedAuthUserId());
    }

    /**
     * Un {@code user.created} SANS le champ ne consomme rien non plus.
     *
     * <p>Les evenements produits avant ce lot n'ont pas le champ. Absence de
     * preuve n'est pas preuve : on refuse, et l'organisateur peut renvoyer
     * l'invitation -- le compte existant est alors resolu directement par
     * {@link StaffInvitationService}, sans passer par ici.</p>
     */
    @Test
    @DisplayName("Un evenement sans le champ emailVerified ne consomme rien")
    void anEventWithoutTheFieldConsumesNothing() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();

        String legacy = "{\"eventType\":\"user.created\",\"payload\":{\"userId\":\"auth-99\",\"email\":\""
                + EMAIL + "\"}}";
        consumer(invitations, tickets).consume(legacy);

        assertTrue(tickets.assignments.isEmpty());
        assertEquals(PendingStaffInvitation.Status.PENDING, status(invitations));
    }

    // ---- les deux chemins qui, eux, doivent marcher ----------------------

    @Test
    @DisplayName("Un compte OAuth, adresse deja prouvee, consomme l'invitation")
    void anOauthAccountWithAProvenAddressConsumesTheInvitation() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();

        consumer(invitations, tickets).consume(userCreated("auth-99", EMAIL, true));

        assertEquals(1, tickets.assignments.size());
        assertEquals(StaffRole.ACCESS_CONTROLLER, tickets.assignments.get(0).role());
        assertEquals("auth-99", tickets.assignments.get(0).userId());
        assertEquals(PendingStaffInvitation.Status.CONSUMED, status(invitations));
    }

    @Test
    @DisplayName("La verification de l'adresse, plus tard, consomme l'invitation")
    void verifyingTheAddressLaterConsumesTheInvitation() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();
        PendingStaffInvitationConsumer consumer = consumer(invitations, tickets);

        // 1. l'inscription : rien.
        consumer.consume(userCreated("auth-99", EMAIL, false));
        assertTrue(tickets.assignments.isEmpty());

        // 2. le code saisi : le droit est accorde.
        consumer.consume(emailVerified("auth-99", EMAIL));

        assertEquals(1, tickets.assignments.size());
        assertEquals("auth-99", tickets.assignments.get(0).userId());
        assertEquals(PendingStaffInvitation.Status.CONSUMED, status(invitations));
    }

    /**
     * L'usurpateur ne prive pas le vrai invite : le scenario complet.
     *
     * <p>C'est la verification de bout en bout de la faille -- un tiers
     * s'inscrit avec l'adresse, puis le vrai invite verifie la sienne.</p>
     */
    @Test
    @DisplayName("Une inscription usurpee n'empeche pas le vrai invite d'obtenir son droit")
    void aStolenRegistrationDoesNotLockOutTheRealInvitee() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();
        PendingStaffInvitationConsumer consumer = consumer(invitations, tickets);

        // L'usurpateur s'inscrit avec l'adresse de quelqu'un d'autre.
        consumer.consume(userCreated("auth-usurpateur", EMAIL, false));
        // Le vrai invite s'inscrit a son tour, puis prouve son adresse.
        consumer.consume(userCreated("auth-invite", EMAIL, false));
        consumer.consume(emailVerified("auth-invite", EMAIL));

        assertEquals(1, tickets.assignments.size(), "un seul droit accorde");
        assertEquals("auth-invite", tickets.assignments.get(0).userId(),
                "et c'est celui de la personne qui a prouve l'adresse");
    }

    /** Un rejeu de la preuve ne cree pas un second droit. */
    @Test
    @DisplayName("Une preuve rejouee ne consomme pas une seconde fois")
    void areplayedProofDoesNotConsumeTwice() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();
        PendingStaffInvitationConsumer consumer = consumer(invitations, tickets);

        consumer.consume(emailVerified("auth-99", EMAIL));
        consumer.consume(emailVerified("auth-99", EMAIL));

        assertEquals(1, tickets.assignments.size());
        assertEquals(PendingStaffInvitation.Status.CONSUMED, status(invitations));
    }

    /** Les autres types d'evenements restent sans effet. */
    @Test
    @DisplayName("Aucun autre type d'evenement ne consomme une invitation")
    void noOtherEventTypeConsumesAnInvitation() throws Exception {
        MemoryInvitations invitations = invitationFor(EMAIL);
        RecordingTickets tickets = new RecordingTickets();
        PendingStaffInvitationConsumer consumer = consumer(invitations, tickets);

        for (String type : new String[] {"user.identity_backfill", "user.password_changed",
                "user.role_added", "user.deletion_requested"}) {
            consumer.consume("{\"eventType\":\"" + type + "\",\"payload\":{\"userId\":\"auth-99\",\"email\":\""
                    + EMAIL + "\",\"emailVerified\":true}}");
        }

        assertTrue(tickets.assignments.isEmpty(),
                "seuls user.created verifie et user.email_verified accordent un droit");
        assertEquals(PendingStaffInvitation.Status.PENDING, status(invitations));
    }

    // ---- outillage -------------------------------------------------------

    private static String userCreated(String authUserId, String email, boolean emailVerified) {
        return "{\"eventType\":\"user.created\",\"payload\":{\"userId\":\"" + authUserId
                + "\",\"email\":\"" + email + "\",\"emailVerified\":" + emailVerified + "}}";
    }

    private static String emailVerified(String authUserId, String email) {
        return "{\"eventType\":\"user.email_verified\",\"payload\":{\"userId\":\"" + authUserId
                + "\",\"email\":\"" + email + "\",\"emailVerified\":true,\"status\":\"ACTIVE\"}}";
    }

    private static MemoryInvitations invitationFor(String email) {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(email),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END));
        return invitations;
    }

    private static PendingStaffInvitation.Status status(MemoryInvitations invitations) {
        return invitations.stored.values().iterator().next().getStatus();
    }

    private static PendingStaffInvitationConsumer consumer(MemoryInvitations invitations,
            RecordingTickets tickets) {
        EventDetailsClient events = new EventDetailsClient("http://event-service", "jeton") {
            @Override
            public EventDetails require(String eventId) {
                return new EventDetails(UUID.randomUUID(), 100, PARTNER, "owner-1",
                        START, END, "CM", "Concert au Palais", null, "Palais des sports", "PUBLISHED",
                        null);
            }
        };
        return new PendingStaffInvitationConsumer(new ObjectMapper(), invitations, tickets, events, null);
    }
}
