package com.yeyamo_mobile.api.ticket_service.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;

/**
 * T2-D 5.1 - Inviter quelqu'un qui n'a pas encore de compte.
 *
 * <p><strong>Ce qui ne marchait pas.</strong> {@code StaffInvitationService}
 * levait {@code StaffAccountNotFoundException} des qu'aucun compte ne portait
 * l'adresse. Deux consequences : un organisateur ne pouvait pas inviter son
 * equipe avant qu'elle s'inscrive, et la reponse DISAIT a qui la demandait si
 * une adresse a un compte YeYamo -- essayer des adresses en serie donnait la
 * liste des comptes.</p>
 *
 * <p>Ce qui est verifie ici : la reponse est la meme dans les deux cas,
 * l'invitation est gardee, elle devient une affectation quand le compte arrive,
 * elle expire avec l'evenement, et l'adresse n'est jamais conservee.</p>
 */
class PendingStaffInvitationTests {

    private static final String EMAIL = "Scanneur@Exemple.Test";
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

    // ---- l'adresse : normalisation et empreinte -------------------------

    @Test
    @DisplayName("L'adresse est normalisee avant d'etre empreintee")
    void theAddressIsNormalisedBeforeBeingHashed() {
        assertEquals(InvitedEmail.hash("scanneur@exemple.test"), InvitedEmail.hash("  Scanneur@Exemple.TEST  "),
                "casse et espaces ne doivent pas changer l'empreinte");
        assertNotEquals(InvitedEmail.hash("a@exemple.test"), InvitedEmail.hash("b@exemple.test"));
        assertEquals(64, InvitedEmail.hash(EMAIL).length(), "SHA-256 en hexadecimal : 64 caracteres");
    }

    /**
     * Une adresse vide ne doit JAMAIS produire une empreinte qui correspondrait.
     *
     * <p>Sans cela, un compte cree sans adresse apparierait toutes les
     * invitations dont l'empreinte serait celle de la chaine vide.</p>
     */
    @Test
    @DisplayName("Une adresse vide ne produit aucune empreinte")
    void anEmptyAddressProducesNoHash() {
        assertEquals("", InvitedEmail.hash(null));
        assertEquals("", InvitedEmail.hash("   "));
    }

    /**
     * Les points et le « + » ne sont PAS retires.
     *
     * <p>Gmail les ignore, d'autres hebergeurs non : les normaliser ferait
     * correspondre deux adresses que leur fournisseur distingue, et deux
     * personnes differentes pourraient alors recevoir la meme invitation. Mieux
     * vaut ne pas correspondre que correspondre a tort.</p>
     */
    @Test
    @DisplayName("Les points et le « + » ne sont pas normalises")
    void dotsAndPlusAreNotNormalised() {
        assertNotEquals(InvitedEmail.hash("jean.dupont@exemple.test"),
                InvitedEmail.hash("jeandupont@exemple.test"));
        assertNotEquals(InvitedEmail.hash("jean+equipe@exemple.test"),
                InvitedEmail.hash("jean@exemple.test"));
    }

    // ---- l'invitation ne garde pas l'adresse -----------------------------

    @Test
    @DisplayName("L'invitation ne conserve que l'empreinte, jamais l'adresse")
    void theInvitationKeepsOnlyTheHash() {
        PendingStaffInvitation invitation = new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END);

        String hash = invitation.getEmailHash();
        assertEquals(InvitedEmail.hash(EMAIL), hash);
        // Aucun champ de l'entite ne porte l'adresse en clair.
        for (var field : PendingStaffInvitation.class.getDeclaredFields()) {
            assertNotEquals("email", field.getName(),
                    "l'entite ne doit pas porter de colonne d'adresse");
        }
        assertFalse(hash.contains("@"), "une empreinte ne ressemble jamais a une adresse");
    }

    // ---- la reponse est la meme dans les deux cas ------------------------

    /**
     * Le coeur de la regle : rien dans la reponse ne distingue les deux chemins.
     *
     * <p>C'est l'assertion qui etait rouge : le chemin « compte absent » levait
     * une exception, donc la reponse etait un 404 la ou l'autre rendait 200.</p>
     */
    @Test
    @DisplayName("La reponse est identique, que le compte existe ou non")
    void theAnswerIsTheSameWhetherTheAccountExistsOrNot() {
        var withAccount = com.yeyamo_mobile.api.ticket_service.interfaces.rest.PartnerTicketController
                .StaffByEmailResponse.sent(EVENT, StaffRole.ACCESS_CONTROLLER);
        var withoutAccount = com.yeyamo_mobile.api.ticket_service.interfaces.rest.PartnerTicketController
                .StaffByEmailResponse.sent(EVENT, StaffRole.ACCESS_CONTROLLER, UUID.randomUUID());

        assertEquals(withAccount, withoutAccount, "les deux reponses doivent etre indistinguables");
        assertNull(withAccount.assignmentId(), "l'identifiant d'affectation dirait que le compte existe");
        assertNull(withAccount.displayName(), "le nom affiche aussi");
        assertEquals("SENT", withAccount.status());
    }

    // ---- la consommation a la creation du compte -------------------------

    @Test
    @DisplayName("A la creation du compte, l'invitation devient une affectation")
    void theInvitationBecomesAnAssignmentWhenTheAccountIsCreated() {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END));
        RecordingTickets tickets = new RecordingTickets();

        int applied = consumer(invitations, tickets).apply("auth-42", "scanneur@exemple.test");

        assertEquals(1, applied);
        assertEquals(1, tickets.assignments.size());
        RecordingTickets.Assignment assignment = tickets.assignments.get(0);
        assertEquals("auth-42", assignment.userId());
        assertEquals(StaffRole.ACCESS_CONTROLLER, assignment.role());
        // La fenetre de T2-C : debut moins trois heures, fin plus six heures.
        assertEquals(START.minus(Duration.ofHours(3)), assignment.from());
        assertEquals(END.plus(Duration.ofHours(6)), assignment.until());
        assertEquals(PendingStaffInvitation.Status.CONSUMED,
                invitations.stored.values().iterator().next().getStatus());
    }

    /** Rejoue : l'evenement repasse, et rien n'est affecte une seconde fois. */
    @Test
    @DisplayName("Un evenement rejoue ne cree pas une seconde affectation")
    void replayingTheEventDoesNotAssignTwice() {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END));
        RecordingTickets tickets = new RecordingTickets();
        PendingStaffInvitationConsumer consumer = consumer(invitations, tickets);

        consumer.apply("auth-42", EMAIL);
        consumer.apply("auth-42", EMAIL);

        assertEquals(1, tickets.assignments.size(), "la seconde passe ne doit rien ajouter");
    }

    /** Une adresse qui ne correspond a aucune invitation ne declenche rien. */
    @Test
    @DisplayName("Une adresse sans invitation ne declenche rien")
    void anAddressWithoutInvitationDoesNothing() {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END));
        RecordingTickets tickets = new RecordingTickets();

        assertEquals(0, consumer(invitations, tickets).apply("auth-9", "quelqu-un-dautre@exemple.test"));
        assertTrue(tickets.assignments.isEmpty());
    }

    /**
     * Une invitation dont l'evenement est passe ne donne rien.
     *
     * <p>Et sa ligne passe en {@code EXPIRED}, pour que la question ne se repose
     * pas a chaque inscription.</p>
     */
    @Test
    @DisplayName("Une invitation expiree ne devient pas une affectation")
    void anExpiredInvitationGrantsNothing() {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, Instant.now().minus(Duration.ofDays(1))));
        RecordingTickets tickets = new RecordingTickets();

        assertEquals(0, consumer(invitations, tickets).apply("auth-42", EMAIL));
        assertTrue(tickets.assignments.isEmpty());
        assertEquals(PendingStaffInvitation.Status.EXPIRED,
                invitations.stored.values().iterator().next().getStatus());
    }

    /**
     * Sans les dates de l'evenement, rien n'est accorde et l'invitation ATTEND.
     *
     * <p>Un droit de controle sans date de fin serait pire qu'un droit retarde,
     * et l'inscription du compte ne doit pas echouer pour autant.</p>
     */
    @Test
    @DisplayName("Sans les dates de l'evenement, l'invitation reste en attente")
    void withoutEventDatesTheInvitationWaits() {
        MemoryInvitations invitations = new MemoryInvitations();
        invitations.save(new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END));
        RecordingTickets tickets = new RecordingTickets();

        PendingStaffInvitationConsumer consumer = new PendingStaffInvitationConsumer(
                new ObjectMapper(), invitations, tickets, null, null);

        assertEquals(0, consumer.apply("auth-42", EMAIL));
        assertTrue(tickets.assignments.isEmpty());
        assertEquals(PendingStaffInvitation.Status.PENDING,
                invitations.stored.values().iterator().next().getStatus(),
                "elle doit rester en attente, pas expirer");
    }

    /** Le cycle de vie de l'invitation, verifie sur l'entite elle-meme. */
    @Test
    @DisplayName("Une invitation ne se consomme qu'une fois")
    void anInvitationIsConsumedOnlyOnce() {
        PendingStaffInvitation invitation = new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END);

        assertTrue(invitation.usableAt(START));
        assertTrue(invitation.consume("auth-42", START));
        assertFalse(invitation.consume("auth-99", START), "la seconde consommation doit etre refusee");
        assertEquals("auth-42", invitation.getConsumedAuthUserId());
        assertFalse(invitation.usableAt(START));
    }

    /**
     * L'expiration est la FIN de l'evenement, pas la fin de la fenetre de controle.
     *
     * <p>Celle-ci court six heures de plus : creer un compte a ce moment-la
     * donnerait un droit de scan sur une soiree deja finie.</p>
     */
    @Test
    @DisplayName("L'expiration est la fin de l'evenement, pas la fin de la fenetre")
    void theExpiryIsTheEventEndNotTheWindowEnd() {
        PendingStaffInvitation invitation = new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END);

        assertEquals(END, invitation.getExpiresAt());
        assertFalse(invitation.usableAt(END.plus(Duration.ofHours(3))),
                "trois heures apres la fin, l'invitation ne vaut plus rien");
    }

    /** Apres la fin de l'evenement, elle n'est plus utilisable. */
    @Test
    @DisplayName("Une invitation n'est plus utilisable apres sa date d'expiration")
    void anInvitationIsNotUsableAfterItsExpiry() {
        PendingStaffInvitation invitation = new PendingStaffInvitation(EVENT, InvitedEmail.hash(EMAIL),
                StaffRole.ACCESS_CONTROLLER, PARTNER, END);

        assertTrue(invitation.usableAt(END.minus(Duration.ofHours(1))));
        assertFalse(invitation.usableAt(END.plus(Duration.ofHours(1))));
    }

    // ---- doublures -------------------------------------------------------

    private PendingStaffInvitationConsumer consumer(MemoryInvitations invitations, RecordingTickets tickets) {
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

    /**
     * Un depot en memoire qui applique la MEME regle que la vraie requete.
     *
     * <p>Visible dans le paquet : {@code InvitationNotConsumedBeforeEmailVerificationTest}
     * (H2 1.4) s'en sert, plutot que de recopier trente lignes de depot.</p>
     */
    static class MemoryInvitations implements PendingStaffInvitationRepository {
        final Map<UUID, PendingStaffInvitation> stored = new LinkedHashMap<>();

        @Override
        public Optional<PendingStaffInvitation> findByEventIdAndEmailHash(String eventId, String emailHash) {
            return stored.values().stream()
                    .filter(invitation -> invitation.getEventId().equals(eventId))
                    .filter(invitation -> invitation.getEmailHash().equals(emailHash))
                    .findFirst();
        }

        @Override
        public List<PendingStaffInvitation> findByEmailHashAndStatus(String emailHash,
                PendingStaffInvitation.Status status) {
            return stored.values().stream()
                    .filter(invitation -> invitation.getEmailHash().equals(emailHash))
                    .filter(invitation -> invitation.getStatus() == status)
                    .toList();
        }

        @Override
        public <S extends PendingStaffInvitation> S save(S entity) {
            stored.put(entity.getId(), entity);
            return entity;
        }

        // ---- le reste de JpaRepository n'est pas utilise ici ----
        @Override public List<PendingStaffInvitation> findAll() { return List.copyOf(stored.values()); }
        @Override public List<PendingStaffInvitation> findAll(org.springframework.data.domain.Sort sort) { return findAll(); }
        @Override public org.springframework.data.domain.Page<PendingStaffInvitation> findAll(org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public List<PendingStaffInvitation> findAllById(Iterable<UUID> ids) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> List<S> saveAll(Iterable<S> entities) { entities.forEach(this::save); return List.of(); }
        @Override public Optional<PendingStaffInvitation> findById(UUID id) { return Optional.ofNullable(stored.get(id)); }
        @Override public boolean existsById(UUID id) { return stored.containsKey(id); }
        @Override public long count() { return stored.size(); }
        @Override public void deleteById(UUID id) { stored.remove(id); }
        @Override public void delete(PendingStaffInvitation entity) { stored.remove(entity.getId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) { ids.forEach(stored::remove); }
        @Override public void deleteAll(Iterable<? extends PendingStaffInvitation> entities) { entities.forEach(this::delete); }
        @Override public void deleteAll() { stored.clear(); }
        @Override public void flush() { }
        @Override public <S extends PendingStaffInvitation> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends PendingStaffInvitation> List<S> saveAllAndFlush(Iterable<S> entities) { return saveAll(entities); }
        @Override public void deleteAllInBatch(Iterable<PendingStaffInvitation> entities) { deleteAll(entities); }
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) { deleteAllById(ids); }
        @Override public void deleteAllInBatch() { deleteAll(); }
        @Override public PendingStaffInvitation getOne(UUID id) { throw new UnsupportedOperationException(); }
        @Override public PendingStaffInvitation getById(UUID id) { throw new UnsupportedOperationException(); }
        @Override public PendingStaffInvitation getReferenceById(UUID id) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> Optional<S> findOne(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> List<S> findAll(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> List<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Sort sort) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> org.springframework.data.domain.Page<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> long count(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation> boolean exists(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends PendingStaffInvitation, R> R findBy(org.springframework.data.domain.Example<S> example, java.util.function.Function<org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { throw new UnsupportedOperationException(); }
    }

    /** Un service de billetterie qui note ce qu'on lui demande d'affecter. */
    static class RecordingTickets extends TicketManagementService {
        record Assignment(String eventId, String partnerId, String userId, StaffRole role,
                Instant from, Instant until) { }

        final List<Assignment> assignments = new ArrayList<>();

        RecordingTickets() {
            super(null, null, null);
        }

        @Override
        public EventStaffAssignmentEntity assign(String eventId, String partnerId, String userId,
                StaffRole role, Instant validFrom, Instant validUntil) {
            assignments.add(new Assignment(eventId, partnerId, userId, role, validFrom, validUntil));
            EventStaffAssignmentEntity entity = new EventStaffAssignmentEntity();
            entity.setId(UUID.randomUUID());
            return entity;
        }
    }
}
