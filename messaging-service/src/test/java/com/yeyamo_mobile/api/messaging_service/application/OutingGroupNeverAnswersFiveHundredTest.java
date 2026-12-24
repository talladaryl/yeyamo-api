package com.yeyamo_mobile.api.messaging_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.EventParticipantsClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkRepository;

/**
 * T2-C 1.2 — C4 : {@code GET /messaging/outings/{id}/group} rendait 500 par intermittence.
 *
 * <p><strong>La cause.</strong> {@code resolveForMember} appelait
 * {@code reconcile} <b>depuis l'interieur de son propre {@code catch}</b>. Une
 * exception levee la n'est plus rattrapee par ce {@code catch} : elle remontait
 * jusqu'au controleur, ou aucun gestionnaire ne la connait — donc 500. C'est ce
 * qui explique l'intermittence mesuree : a 13:41 et 13:44 l'appelant etait
 * membre actif, le {@code try} reussissait et rendait 200 ; a 21:14 un appelant
 * NON membre est entre dans le chemin de reconciliation.</p>
 *
 * <p><strong>Causes ecartees par les donnees de production.</strong> La
 * conversation du groupe existe (type GROUP, trois membres ACTIVE, soit le
 * {@code registered_count} de l'activite), donc ni lien casse ni conversation
 * disparue ; {@code conversation_id} est {@code NOT NULL} en base, donc pas de
 * lien sans conversation ; et {@code EventParticipantsClient.fetch} ne leve
 * jamais, il rattrape {@code Exception}.</p>
 */
class OutingGroupNeverAnswersFiveHundredTest {

    private final OutingGroupLinkRepository links = mock(OutingGroupLinkRepository.class);
    private final MessagingApplicationService conversations = mock(MessagingApplicationService.class);
    private final EventParticipantsClient participants = mock(EventParticipantsClient.class);

    private final UUID outingId = UUID.randomUUID();
    private final UUID groupId = UUID.randomUUID();
    private OutingGroupLinkEntity link;

    private static final String OWNER = "owner-1";
    private static final String INTRUDER = "intruder-1";

    @BeforeEach
    void linkExists() {
        link = OutingGroupLinkEntity.create(outingId, groupId, OWNER);
        when(links.findById(outingId)).thenReturn(Optional.of(link));
    }

    private OutingGroupAccessService service() {
        return new OutingGroupAccessService(links, conversations, participants);
    }

    /**
     * Le cas exact du 500 : un non-membre, et la reconciliation qui echoue.
     *
     * <p>Avant le correctif, l'exception de {@code addMemberWithRole} s'echappait
     * du {@code catch} et sortait telle quelle. Ici elle est absorbee, et c'est le
     * refus d'origine — 403 — qui est rendu.</p>
     */
    @Test
    void aFailingReconciliationNeverEscapesTheRefusal() {
        when(conversations.get(INTRUDER, groupId)).thenThrow(notAMember());
        when(participants.fetch(outingId))
                .thenReturn(Optional.of(new EventParticipantsClient.Participants(
                        outingId.toString(), OWNER, List.of(INTRUDER))));
        doThrow(new IllegalStateException("la base refuse l'ecriture"))
                .when(conversations).addMemberWithRole(any(), any(), any(), any(), any());

        MessagingException refused = assertThrows(MessagingException.class,
                () -> service().resolveForMember(INTRUDER, outingId));

        assertEquals("FORBIDDEN", refused.getCode());
    }

    /** Une panne d'infrastructure n'est NI un refus de droit NI une absence : 503. */
    @Test
    void anInfrastructureFailureBecomesServiceUnavailableNotFiveHundred() {
        when(conversations.get(OWNER, groupId))
                .thenThrow(new org.springframework.dao.CannotAcquireLockException("verrou"));
        when(participants.fetch(outingId)).thenReturn(Optional.empty());

        MessagingException refused = assertThrows(MessagingException.class,
                () -> service().resolveForMember(OWNER, outingId));

        assertEquals("GROUP_UNAVAILABLE", refused.getCode());
        // Le message ne doit pas faire passer une panne pour une interdiction.
        assertFalse(refused.getMessage().toLowerCase(java.util.Locale.ROOT).contains("autoris"));
    }

    /** Un refus de messagerie est relance tel quel : 403 reste 403, 404 reste 404. */
    @Test
    void aMessagingRefusalIsRethrownUnchanged() {
        when(conversations.get(OWNER, groupId)).thenThrow(new MessagingException("CONVERSATION_NOT_FOUND", "x"));
        when(participants.fetch(outingId)).thenReturn(Optional.empty());

        assertEquals("CONVERSATION_NOT_FOUND",
                assertThrows(MessagingException.class, () -> service().resolveForMember(OWNER, outingId)).getCode());
    }

    /**
     * Le chemin nominal : un membre actif obtient son groupe.
     *
     * <p>T2-C, decision de Daryl : le roster est desormais lu AVANT la
     * conversation, pour refuser le groupe d'un evenement. C'est un appel interne
     * de plus sur ce chemin, assume -- la route n'est ouverte que lorsqu'une
     * personne demande son groupe. Le roster reste muet ici, ce qui vaut « type
     * inconnu », et l'acces n'est donc pas refuse.</p>
     */
    @Test
    void anActiveMemberStillGetsTheGroup() {
        var view = mock(MessagingDtos.ConversationView.class);
        when(view.id()).thenReturn(groupId);
        when(participants.fetch(outingId)).thenReturn(Optional.empty());
        when(conversations.get(OWNER, groupId)).thenReturn(view);

        assertSame(view, service().resolveForMember(OWNER, outingId));
    }

    /**
     * R-c3 : deux lignes OWNER, l'une LEFT apres un transfert de propriete.
     *
     * <p>La sortie du test 2 en porte deux. Le refus pour un compte etranger doit
     * rester un 403 franc, sans que la ligne LEFT ne le transforme en autre
     * chose.</p>
     */
    @Test
    void aLeftOwnerRowDoesNotTurnTheRefusalIntoSomethingElse() {
        when(conversations.get(INTRUDER, groupId)).thenThrow(notAMember());
        when(participants.fetch(outingId))
                .thenReturn(Optional.of(new EventParticipantsClient.Participants(
                        outingId.toString(), OWNER, List.of())));

        assertEquals("FORBIDDEN",
                assertThrows(MessagingException.class,
                        () -> service().resolveForMember(INTRUDER, outingId)).getCode());
        verify(conversations, never()).addMemberWithRole(any(), any(), any(), any(), any());
    }

    private static MessagingException notAMember() {
        return new MessagingException("FORBIDDEN", "User is not an active conversation member");
    }

    /** Le role OWNER reste celui de l'organisateur reconcilie. */
    @Test
    void theOrganiserIsReconciledAsOwner() {
        var view = mock(MessagingDtos.ConversationView.class);
        when(conversations.get(OWNER, groupId)).thenThrow(notAMember()).thenReturn(view);
        when(participants.fetch(outingId))
                .thenReturn(Optional.of(new EventParticipantsClient.Participants(
                        outingId.toString(), OWNER, List.of())));

        assertSame(view, service().resolveForMember(OWNER, outingId));
        verify(conversations).addMemberWithRole(OWNER, groupId, OWNER, MemberRole.OWNER, null);
    }
}
