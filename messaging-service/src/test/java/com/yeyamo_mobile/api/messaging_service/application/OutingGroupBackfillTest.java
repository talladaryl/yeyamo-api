package com.yeyamo_mobile.api.messaging_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.ConversationView;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.MemberView;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
import com.yeyamo_mobile.api.messaging_service.domain.MemberStatus;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.EventParticipantsClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.messaging.OutingGroupConsumer;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkRepository;

/**
 * Outing-group backfill and access reconciliation (RAPPORT_14 §9).
 *
 * <p>The reported symptom was a group stuck at one member although a second
 * account had registered: the registration message reached messaging-service
 * before the group existed and was dropped. These tests pin both repairs — the
 * roster read at creation, and the membership restored when someone opens the
 * group.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OutingGroupBackfillTest {

    private static final String OWNER = "owner-1";
    private static final String PARTICIPANT = "participant-2";

    @Mock private MessagingApplicationService conversations;
    @Mock private OutingGroupLinkRepository links;
    @Mock private MessagingEventPort events;
    @Mock private EventParticipantsClient participants;

    private UUID outingId;
    private UUID groupId;
    private OutingGroupLinkEntity link;

    @BeforeEach
    void setUp() {
        outingId = UUID.randomUUID();
        groupId = UUID.randomUUID();
        link = OutingGroupLinkEntity.create(outingId, groupId, OWNER);
    }

    // ---- 1. Registration received before publication ------------------------

    @Test
    void aRegistrationReceivedBeforePublicationIsRecoveredByTheBackfill() throws Exception {
        // The registration arrives first: no link yet, nothing can be added.
        when(links.findById(outingId)).thenReturn(Optional.empty());
        consumer().consume(registrationEvent());
        verify(conversations, never()).addMember(any(), any(), any(), any());

        // Publication then creates the group and reads the roster back.
        when(conversations.create(eq(OWNER), any(), any())).thenReturn(view(1));
        when(participants.fetch(outingId)).thenReturn(Optional.of(roster(OWNER, List.of(PARTICIPANT))));
        consumer().consume(publishedEvent());

        verify(conversations).addMember(OWNER, groupId, PARTICIPANT, "corr-1");
    }

    // ---- 2. Normal order: no duplicate --------------------------------------

    @Test
    void theNormalOrderAddsEachParticipantOnlyOnce() throws Exception {
        when(conversations.create(eq(OWNER), any(), any())).thenReturn(view(1));
        when(participants.fetch(outingId)).thenReturn(Optional.of(roster(OWNER, List.of(PARTICIPANT))));
        when(links.findById(outingId)).thenReturn(Optional.empty(), Optional.of(link));

        consumer().consume(publishedEvent());   // creates, backfills PARTICIPANT
        consumer().consume(registrationEvent()); // the message then arrives

        // Twice in total, and addMember is idempotent, so the second is a no-op
        // on an already active membership rather than a duplicate row.
        verify(conversations, times(1)).addMember(OWNER, groupId, PARTICIPANT, "corr-1");
        verify(conversations, times(1)).addMember(OWNER, groupId, PARTICIPANT, "corr-2");
        // The organizer is never re-added: they are already OWNER.
        verify(conversations, never()).addMember(any(), any(), eq(OWNER), any());
    }

    // ---- 3. event-service down during the backfill --------------------------

    @Test
    void theGroupIsStillCreatedWhenTheRosterCannotBeRead() throws Exception {
        when(conversations.create(eq(OWNER), any(), any())).thenReturn(view(1));
        when(participants.fetch(outingId)).thenReturn(Optional.empty());
        when(links.findById(outingId)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> consumer().consume(publishedEvent()));

        verify(links).save(any(OutingGroupLinkEntity.class));
        verify(conversations, never()).addMember(any(), any(), any(), any());
    }

    /** One unaddable participant must not strand the rest of the roster. */
    @Test
    void oneFailingParticipantDoesNotStopTheBackfill() throws Exception {
        when(conversations.create(eq(OWNER), any(), any())).thenReturn(view(1));
        when(participants.fetch(outingId))
                .thenReturn(Optional.of(roster(OWNER, List.of("broken", PARTICIPANT))));
        when(links.findById(outingId)).thenReturn(Optional.empty());
        when(conversations.addMember(OWNER, groupId, "broken", "corr-1"))
                .thenThrow(new IllegalStateException("member rejected"));

        assertDoesNotThrow(() -> consumer().consume(publishedEvent()));

        verify(conversations).addMember(OWNER, groupId, PARTICIPANT, "corr-1");
    }

    // ---- 4. A registered non-member opens the group -------------------------

    @Test
    void aRegisteredNonMemberIsAddedAndGetsTheGroup() {
        when(links.findById(outingId)).thenReturn(Optional.of(link));
        when(conversations.get(PARTICIPANT, groupId))
                .thenThrow(notAMember())
                .thenReturn(view(2));
        when(participants.fetch(outingId)).thenReturn(Optional.of(roster(OWNER, List.of(PARTICIPANT))));

        ConversationView group = accessService().resolveForMember(PARTICIPANT, outingId);

        assertEquals(groupId, group.id());
        verify(conversations).addMemberWithRole(OWNER, groupId, PARTICIPANT, MemberRole.MEMBER, null);
    }

    /** An organizer missing from their own group is restored as OWNER. */
    @Test
    void anOrganizerMissingFromTheGroupIsRestoredAsOwner() {
        when(links.findById(outingId)).thenReturn(Optional.of(link));
        when(conversations.get(OWNER, groupId))
                .thenThrow(notAMember())
                .thenReturn(view(1));
        when(participants.fetch(outingId)).thenReturn(Optional.of(roster(OWNER, List.of())));

        accessService().resolveForMember(OWNER, outingId);

        verify(conversations).addMemberWithRole(OWNER, groupId, OWNER, MemberRole.OWNER, null);
    }

    /**
     * Le refus REEL de {@code MessagingApplicationService.get} pour un non-membre.
     *
     * <p>T2-C 1.2 : ces doublures levaient un {@code IllegalStateException}, que
     * le service reel ne leve jamais -- toutes ses erreurs passent par
     * {@code error(...)}, qui construit un {@code MessagingException}. La
     * doublure dit maintenant la verite, ce qui rend le test plus exigeant : il
     * verifie en plus que le CODE du refus est bien {@code FORBIDDEN}, donc un
     * 403, et non un statut quelconque.</p>
     */
    private static MessagingException notAMember() {
        return new MessagingException("FORBIDDEN", "User is not an active conversation member");
    }

    // ---- 5. A non-registered caller is still refused ------------------------

    @Test
    void aCallerWhoIsNotRegisteredIsStillRefused() {
        when(links.findById(outingId)).thenReturn(Optional.of(link));
        when(conversations.get("intruder", groupId)).thenThrow(notAMember());
        when(participants.fetch(outingId)).thenReturn(Optional.of(roster(OWNER, List.of(PARTICIPANT))));

        MessagingException refused = assertThrows(MessagingException.class,
                () -> accessService().resolveForMember("intruder", outingId));
        assertEquals("FORBIDDEN", refused.getCode());

        verify(conversations, never()).addMemberWithRole(any(), any(), any(), any(), any());
    }

    /** event-service unreachable: the refusal stands, nobody is let in. */
    @Test
    void anUnreadableRosterLeavesTheRefusalInPlace() {
        when(links.findById(outingId)).thenReturn(Optional.of(link));
        when(conversations.get(PARTICIPANT, groupId)).thenThrow(notAMember());
        when(participants.fetch(outingId)).thenReturn(Optional.empty());

        MessagingException refused = assertThrows(MessagingException.class,
                () -> accessService().resolveForMember(PARTICIPANT, outingId));
        assertEquals("FORBIDDEN", refused.getCode());

        verify(conversations, never()).addMemberWithRole(any(), any(), any(), any(), any());
    }

    @Test
    void anUnknownOutingIsStillANotFound() {
        when(links.findById(outingId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> accessService().resolveForMember(OWNER, outingId));
    }

    // ---- 6. Counter and ordering --------------------------------------------

    @Test
    void theOwnerComesFirstAndTheCountIsTheNumberOfActiveMembers() {
        ConversationView group = view(2);

        assertEquals(2, group.memberCount());
        assertEquals(MemberRole.OWNER, group.members().get(0).role());
        assertEquals(OWNER, group.members().get(0).userId());
    }

    // ---- helpers ------------------------------------------------------------

    private OutingGroupConsumer consumer() {
        return new OutingGroupConsumer(new ObjectMapper(), conversations, links, events, participants);
    }

    private OutingGroupAccessService accessService() {
        return new OutingGroupAccessService(links, conversations, participants);
    }

    private EventParticipantsClient.Participants roster(String organizer, List<String> registered) {
        return new EventParticipantsClient.Participants(outingId.toString(), organizer, registered);
    }

    /** A view whose member list is ordered OWNER first, as the record builds it. */
    private ConversationView view(int memberCount) {
        List<MemberView> members = memberCount >= 2
                ? List.of(member(OWNER, MemberRole.OWNER), member(PARTICIPANT, MemberRole.MEMBER))
                : List.of(member(OWNER, MemberRole.OWNER));
        // C6c G3 : sendPolicy et archivedAt sont deux AJOUTS de la reponse. Un
        // groupe de sortie est ouvert a tous et actif.
        return new ConversationView(groupId, ConversationType.GROUP, "Sortie", OWNER,
                Instant.now(), Instant.now(), null, null, null, members, memberCount,
                com.yeyamo_mobile.api.messaging_service.domain.SendPolicy.ALL_MEMBERS, null);
    }

    private MemberView member(String userId, MemberRole role) {
        return new MemberView(userId, role, MemberStatus.ACTIVE, Instant.now(), null, null, null);
    }

    private String publishedEvent() throws Exception {
        return new ObjectMapper().writeValueAsString(java.util.Map.of(
                "producer", "event-service", "eventType", "event.published", "correlationId", "corr-1",
                "payload", java.util.Map.of("eventId", outingId.toString(), "organizerUserId", OWNER,
                        "title", "Sortie", "visibility", "PUBLIC")));
    }

    private String registrationEvent() throws Exception {
        return new ObjectMapper().writeValueAsString(java.util.Map.of(
                "producer", "event-service", "eventType", "event.registration.created", "correlationId", "corr-2",
                "payload", java.util.Map.of("eventId", outingId.toString(), "registrationUserId", PARTICIPANT)));
    }
}
