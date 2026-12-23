package com.yeyamo_mobile.api.messaging_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.CreateConversation;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.ConversationView;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.domain.MemberStatus;
import com.yeyamo_mobile.api.messaging_service.domain.MessageType;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.PartnerIdentityClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.*;
import com.yeyamo_mobile.api.messaging_service.infrastructure.websocket.WebSocketAuthorizationService;

/**
 * Quitter un groupe, en retirer quelqu'un, l'y bloquer (C6c G1 et G2).
 *
 * <p>Ce que ces tests fixent, et qui n'existait pas : le createur d'un groupe
 * pouvait seulement se voir refuser le depart ({@code OWNER_CANNOT_LEAVE}),
 * aucun endpoint ne transferait la propriete, et aucun message systeme n'etait
 * ecrit. Ils fixent aussi la frontiere des droits -- qui peut retirer, qui ne
 * peut pas -- et le fait qu'une personne retiree ou bloquee ne recoit plus rien
 * du groupe, abonnement WebSocket compris.</p>
 */
@SpringBootTest
class GroupMembershipTests {

    private static final String OWNER = "owner-1";
    private static final String ADMIN = "admin-1";
    private static final String MEMBER = "member-1";
    private static final String LATECOMER = "member-2";

    @Autowired private MessagingApplicationService service;
    @Autowired private ConversationRepository conversations;
    @Autowired private ConversationMemberRepository members;
    @Autowired private ConversationBlockRepository blocks;
    @Autowired private MessageRepository messages;
    @Autowired private MessageIdempotencyRepository idempotency;
    @Autowired private DirectConversationRepository directConversations;
    @Autowired private WebSocketAuthorizationService webSocketAuthorization;

    @MockitoBean private PartnerIdentityClient partnerIdentityClient;

    /**
     * T2-A 2.2. Le blocage entre comptes, interroge chez user-service.
     *
     * <p>Une doublure qui ne refuse rien : ces tests portent sur la messagerie,
     * pas sur le blocage -- celui-la a les siens
     * (`SocialBlockClosesMessagingTests`). Sans cette doublure, le client reel
     * refuserait tout, faute de jeton de service interne en test.</p>
     */
    @MockitoBean private com.yeyamo_mobile.api.messaging_service.infrastructure.client.SocialBlockClient socialBlocks;
    @MockitoBean private MessagingEventPort events;
    @MockitoBean private KafkaTemplate<String, String> kafkaTemplate;
    @MockitoBean private SimpMessagingTemplate simpMessagingTemplate;

    @BeforeEach
    void setUp() {
        idempotency.deleteAll();
        messages.deleteAll();
        blocks.deleteAll();
        members.deleteAll();
        directConversations.deleteAll();
        conversations.deleteAll();
    }

    /** Un groupe : son createur, un administrateur, puis deux membres. */
    private UUID group() {
        ConversationView view = service.create(OWNER,
                new CreateConversation(ConversationType.GROUP, "Sortie à Kribi", Set.of(ADMIN, MEMBER)), "corr-1");
        UUID id = view.id();
        ConversationMemberEntity admin = members.findByConversationIdAndUserId(id, ADMIN).orElseThrow();
        admin.promote(MemberRole.ADMIN);
        members.save(admin);
        service.addMember(OWNER, id, LATECOMER, "corr-2");
        return id;
    }

    private MemberStatus statusOf(UUID id, String user) {
        return members.findByConversationIdAndUserId(id, user).orElseThrow().getStatus();
    }

    private List<String> systemBodies(UUID id) {
        return messages.findAll().stream()
                .filter(message -> message.getConversationId().equals(id))
                .filter(message -> message.getMessageType() == MessageType.SYSTEM)
                .map(MessageEntity::getBody)
                .toList();
    }

    // ---- G1 : quitter ----------------------------------------------------

    @Test
    @DisplayName("Un membre quitte : il sort, et les autres voient « a quitté le groupe »")
    void aPlainMemberCanLeave() {
        UUID id = group();

        service.leave(MEMBER, id, "corr-3");

        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.LEFT);
        assertThat(systemBodies(id)).containsExactly("{member} a quitté le groupe");
        // Le message systeme porte le concerne comme expediteur : c'est ce qui
        // permet au mobile de remplacer {member} par son nom.
        assertThat(messages.findAll().stream()
                .filter(message -> message.getMessageType() == MessageType.SYSTEM)
                .findFirst().orElseThrow().getSenderId()).isEqualTo(MEMBER);
        // Le groupe garde son proprietaire : ce n'est pas lui qui est parti.
        assertThat(conversations.findById(id).orElseThrow().getOwnerId()).isEqualTo(OWNER);
        assertThat(conversations.findById(id).orElseThrow().getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("Le créateur quitte : la propriété passe à l'administrateur le plus ancien")
    void theOwnerLeavingHandsOverToTheOldestAdministrator() {
        UUID id = group();

        service.leave(OWNER, id, "corr-3");

        assertThat(statusOf(id, OWNER)).isEqualTo(MemberStatus.LEFT);
        assertThat(conversations.findById(id).orElseThrow().getOwnerId()).isEqualTo(ADMIN);
        assertThat(members.findByConversationIdAndUserId(id, ADMIN).orElseThrow().getRole())
                .isEqualTo(MemberRole.OWNER);
        assertThat(conversations.findById(id).orElseThrow().getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("Sans administrateur, la propriété passe au membre le plus ancien")
    void withoutAnAdministratorTheOldestMemberInherits() {
        UUID id = group();
        // L'administrateur redevient un membre ordinaire : il ne reste que des membres.
        ConversationMemberEntity admin = members.findByConversationIdAndUserId(id, ADMIN).orElseThrow();
        admin.promote(MemberRole.MEMBER);
        members.save(admin);

        service.leave(OWNER, id, "corr-3");

        String heir = conversations.findById(id).orElseThrow().getOwnerId();
        assertThat(heir).isIn(ADMIN, MEMBER);
        assertThat(members.findByConversationIdAndUserId(id, heir).orElseThrow().getRole())
                .isEqualTo(MemberRole.OWNER);
        // Le plus ancien, jamais un tirage : les trois premiers sont arrives
        // ensemble, le retardataire doit donc etre exclu de la succession.
        assertThat(heir).isNotEqualTo(LATECOMER);
    }

    @Test
    @DisplayName("Le dernier membre part : le groupe est archivé, rien n'est supprimé")
    void theLastMemberLeavingArchivesTheGroup() {
        UUID id = group();
        service.leave(ADMIN, id, "corr-3");
        service.leave(MEMBER, id, "corr-4");
        service.leave(LATECOMER, id, "corr-5");

        service.leave(OWNER, id, "corr-6");

        ConversationEntity archived = conversations.findById(id).orElseThrow();
        assertThat(archived.getArchivedAt()).isNotNull();
        // Les messages restent : archiver n'est pas supprimer.
        assertThat(messages.findAll().stream().filter(m -> m.getConversationId().equals(id)).toList())
                .isNotEmpty();
    }

    @Test
    @DisplayName("Quitter deux fois : la seconde fois, il n'est plus membre actif")
    void leavingTwiceIsRefusedTheSecondTime() {
        UUID id = group();
        service.leave(MEMBER, id, "corr-3");

        assertThatThrownBy(() -> service.leave(MEMBER, id, "corr-4"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
    }

    // ---- G2 : retirer ----------------------------------------------------

    @Test
    @DisplayName("Un administrateur retire un membre, et un message système le dit")
    void anAdministratorCanRemoveAMember() {
        UUID id = group();

        service.removeMember(ADMIN, id, MEMBER, "corr-3");

        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.REMOVED);
        assertThat(systemBodies(id)).containsExactly("{member} a été retiré du groupe");
    }

    @Test
    @DisplayName("Une personne retirée peut être réinvitée")
    void aRemovedMemberCanBeInvitedAgain() {
        UUID id = group();
        service.removeMember(OWNER, id, MEMBER, "corr-3");

        service.addMember(OWNER, id, MEMBER, "corr-4");

        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    @DisplayName("Un membre ordinaire ne retire personne : 403")
    void aPlainMemberCannotRemove() {
        UUID id = group();

        assertThatThrownBy(() -> service.removeMember(MEMBER, id, LATECOMER, "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThat(statusOf(id, LATECOMER)).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    @DisplayName("Personne ne retire le créateur, ni soi-même")
    void neitherTheOwnerNorOneselfCanBeRemoved() {
        UUID id = group();

        assertThatThrownBy(() -> service.removeMember(ADMIN, id, OWNER, "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("OWNER_CANNOT_BE_REMOVED");

        // Se retirer soi-meme contournerait « Quitter le groupe », qui transfere
        // la propriete au passage.
        assertThatThrownBy(() -> service.removeMember(ADMIN, id, ADMIN, "corr-4"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThat(statusOf(id, ADMIN)).isEqualTo(MemberStatus.ACTIVE);
    }

    // ---- G2 : bloquer ----------------------------------------------------

    @Test
    @DisplayName("Bloquer retire ET empêche le retour")
    void blockingRemovesAndPreventsReturn() {
        UUID id = group();

        service.blockMember(OWNER, id, MEMBER, "corr-3");

        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.REMOVED);
        assertThat(blocks.existsByConversationIdAndUserId(id, MEMBER)).isTrue();
        assertThat(systemBodies(id)).containsExactly("{member} a été bloqué dans ce groupe");

        // Ni par un tiers...
        assertThatThrownBy(() -> service.addMember(OWNER, id, MEMBER, "corr-4"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("MEMBER_BLOCKED_IN_CONVERSATION");
        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.REMOVED);
    }

    @Test
    @DisplayName("Débloquer rend la réinvitation possible, sans faire revenir seul")
    void unblockingAllowsInvitingAgain() {
        UUID id = group();
        service.blockMember(OWNER, id, MEMBER, "corr-3");

        service.unblockMember(OWNER, id, MEMBER, "corr-4");

        assertThat(blocks.existsByConversationIdAndUserId(id, MEMBER)).isFalse();
        // Deblocage n'est pas reintegration : il faut encore inviter.
        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.REMOVED);
        service.addMember(OWNER, id, MEMBER, "corr-5");
        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    @DisplayName("La liste des bloqués n'est lisible que par l'administration du groupe")
    void theBlockedListIsAdministrationOnly() {
        UUID id = group();
        service.blockMember(OWNER, id, MEMBER, "corr-3");

        assertThat(service.blockedMembers(ADMIN, id)).extracting(view -> view.userId()).containsExactly(MEMBER);
        assertThat(service.blockedMembers(ADMIN, id)).extracting(view -> view.blockedBy()).containsExactly(OWNER);

        assertThatThrownBy(() -> service.blockedMembers(LATECOMER, id))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
    }

    @Test
    @DisplayName("Le créateur ne peut être ni bloqué, ni se bloquer lui-même")
    void theOwnerCannotBeBlocked() {
        UUID id = group();

        assertThatThrownBy(() -> service.blockMember(ADMIN, id, OWNER, "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("OWNER_CANNOT_BE_REMOVED");
        assertThatThrownBy(() -> service.blockMember(ADMIN, id, ADMIN, "corr-4"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThat(blocks.findByConversationId(id)).isEmpty();
    }

    // ---- C6 0.1 : supprimer la conversation, pour soi seul ----------------

    @Test
    @DisplayName("Supprimer la conversation : elle quitte MA liste, et personne d'autre ne bouge")
    void clearingAConversationOnlyAffectsOneself() {
        UUID id = group();
        service.send(OWNER, id, new com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.SendMessage(
                UUID.randomUUID().toString(), com.yeyamo_mobile.api.messaging_service.domain.MessageType.TEXT,
                "Bonjour", List.of(), null), "corr-2");

        service.clearForMe(MEMBER, id, "corr-3");

        assertThat(service.list(MEMBER)).extracting(summary -> summary.id()).doesNotContain(id);
        // Les autres gardent la conversation, et l'appartenance est intacte.
        assertThat(service.list(ADMIN)).extracting(summary -> summary.id()).contains(id);
        assertThat(statusOf(id, MEMBER)).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    @DisplayName("Un nouveau message la fait revenir")
    void aNewMessageBringsItBack() {
        UUID id = group();
        service.clearForMe(MEMBER, id, "corr-2");
        assertThat(service.list(MEMBER)).isEmpty();

        service.send(OWNER, id, new com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.SendMessage(
                UUID.randomUUID().toString(), com.yeyamo_mobile.api.messaging_service.domain.MessageType.TEXT,
                "Toujours là ?", List.of(), null), "corr-3");

        assertThat(service.list(MEMBER)).extracting(summary -> summary.id()).contains(id);
    }

    @Test
    @DisplayName("Quitter puis supprimer : le groupe disparaît sans revenir")
    void leavingThenClearingKeepsItAway() {
        UUID id = group();

        service.leave(MEMBER, id, "corr-2");
        service.clearForMe(MEMBER, id, "corr-3");
        // Un message de plus ne le ramène pas : l'appartenance n'est plus active.
        service.send(OWNER, id, new com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.SendMessage(
                UUID.randomUUID().toString(), com.yeyamo_mobile.api.messaging_service.domain.MessageType.TEXT,
                "Sans vous", List.of(), null), "corr-4");

        assertThat(service.list(MEMBER)).isEmpty();
    }

    @Test
    @DisplayName("Une personne étrangère à la conversation ne peut rien effacer")
    void aStrangerCannotClear() {
        UUID id = group();

        assertThatThrownBy(() -> service.clearForMe("quelqu-un-dautre", id, "corr-2"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
    }

    // ---- G2 : plus aucun evenement apres le depart ------------------------

    @Test
    @DisplayName("Partie, retirée ou bloquée : plus aucun message ni abonnement WebSocket")
    void thoseWhoLeftReceiveNothingMore() {
        UUID id = group();
        String destination = "/user/queue/conversation." + id;
        assertThat(webSocketAuthorization.isAuthorizedToSubscribe(MEMBER, destination)).isTrue();

        service.leave(MEMBER, id, "corr-3");
        service.removeMember(OWNER, id, LATECOMER, "corr-4");
        service.blockMember(OWNER, id, ADMIN, "corr-5");

        // L'abonnement temps reel exige une appartenance ACTIVE.
        assertThat(webSocketAuthorization.isAuthorizedToSubscribe(MEMBER, destination)).isFalse();
        assertThat(webSocketAuthorization.isAuthorizedToSubscribe(LATECOMER, destination)).isFalse();
        assertThat(webSocketAuthorization.isAuthorizedToSubscribe(ADMIN, destination)).isFalse();
        // Et la lecture de l'historique aussi.
        assertThatThrownBy(() -> service.messages(MEMBER, id, null, null, 50))
                .isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> service.get(ADMIN, id))
                .isInstanceOf(MessagingException.class);
    }
}
