package com.yeyamo_mobile.api.messaging_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.messaging_service.infrastructure.client.EventParticipantsClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkRepository;

/**
 * T2-C — {@code GET /messaging/outings/{id}/group} refuse un EVENEMENT.
 *
 * <p>En V1 un evenement n'a pas de groupe de discussion. L'evenement de
 * partenaire du test 2 en a pourtant recu un, parce que
 * {@code OutingGroupConsumer} ne regardait que la visibilite. Ce groupe n'est
 * PAS supprime : il reste dans la messagerie de ses trois membres, joignable par
 * la route normale des conversations. C'est cette route-ci qui cesse de le
 * servir, pour qu'il n'existe aucun chemin ou un evenement se comporterait comme
 * une sortie.</p>
 */
class ATicketedEventHasNoGroupTest {

    private final OutingGroupLinkRepository links = mock(OutingGroupLinkRepository.class);
    private final MessagingApplicationService conversations = mock(MessagingApplicationService.class);
    private final EventParticipantsClient participants = mock(EventParticipantsClient.class);

    private final UUID activityId = UUID.randomUUID();
    private final UUID groupId = UUID.randomUUID();
    private static final String MEMBER = "member-1";

    @BeforeEach
    void linkExists() {
        when(links.findById(activityId))
                .thenReturn(Optional.of(OutingGroupLinkEntity.create(activityId, groupId, MEMBER)));
    }

    private OutingGroupAccessService service() {
        return new OutingGroupAccessService(links, conversations, participants);
    }

    private EventParticipantsClient.Participants roster(String kind) {
        return new EventParticipantsClient.Participants(activityId.toString(), MEMBER, List.of(MEMBER), kind);
    }

    /** Le cas de l'evenement du test 2 : un membre du groupe est refuse ici. */
    @Test
    void aTicketedEventAnswersNotFoundEvenToAGroupMember() {
        when(participants.fetch(activityId)).thenReturn(Optional.of(roster("EVENT")));

        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> service().resolveForMember(MEMBER, activityId));

        assertEquals(HttpStatus.NOT_FOUND, HttpStatus.valueOf(refused.getStatusCode().value()));
        assertTrue(String.valueOf(refused.getReason()).contains("pas de groupe de discussion"));
        // La conversation n'est meme pas lue : rien ne fuit d'un evenement par ici.
        verify(conversations, never()).get(any(), any());
    }

    /** Une sortie n'est pas affectee : son groupe est servi comme avant. */
    @Test
    void anOutingIsStillServed() {
        var view = mock(MessagingDtos.ConversationView.class);
        when(participants.fetch(activityId)).thenReturn(Optional.of(roster("OUTING")));
        when(conversations.get(MEMBER, groupId)).thenReturn(view);

        assertSame(view, service().resolveForMember(MEMBER, activityId));
    }

    /**
     * event-service muet : l'acces N'EST PAS refuse.
     *
     * <p>Priver les membres d'une vraie sortie de leur groupe parce qu'un service
     * est momentanement muet serait pire que de servir un groupe d'evenement une
     * minute de trop. Le refus n'est prononce que sur une reponse qui DIT
     * evenement.</p>
     */
    @Test
    void anUnreadableKindDoesNotLockAnyoneOut() {
        var view = mock(MessagingDtos.ConversationView.class);
        when(participants.fetch(activityId)).thenReturn(Optional.empty());
        when(conversations.get(MEMBER, groupId)).thenReturn(view);

        assertSame(view, service().resolveForMember(MEMBER, activityId));
    }

    /** Une activite d'avant T2-C, dont le roster ne porte pas le type. */
    @Test
    void anActivityWithoutAKindIsTreatedAsBefore() {
        var view = mock(MessagingDtos.ConversationView.class);
        when(participants.fetch(activityId)).thenReturn(Optional.of(roster(null)));
        when(conversations.get(MEMBER, groupId)).thenReturn(view);

        assertSame(view, service().resolveForMember(MEMBER, activityId));
    }

    /** Un lien absent reste un 404 d'une autre nature, avec son propre message. */
    @Test
    void anUnknownActivityKeepsItsOwnNotFound() {
        when(links.findById(activityId)).thenReturn(Optional.empty());

        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> service().resolveForMember(MEMBER, activityId));

        assertTrue(String.valueOf(refused.getReason()).contains("pas encore disponible"));
        verify(participants, never()).fetch(any());
    }
}
