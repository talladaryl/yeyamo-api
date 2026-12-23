package com.yeyamo_mobile.api.messaging_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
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

import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.ConversationView;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.CreateConversation;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.MessageView;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.SendMessage;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.domain.MessageType;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
import com.yeyamo_mobile.api.messaging_service.domain.SendPolicy;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.PartnerIdentityClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.*;

import jakarta.persistence.EntityManager;

/**
 * La restriction d'envoi et les actions sur un message (C6c G3 et G4).
 *
 * <p>La regle des soixante secondes est mesuree par l'horloge du SERVEUR a
 * partir de {@code sentAt}. Ces tests la verifient en VIEILLISSANT le message en
 * base -- 59 puis 61 secondes -- plutot qu'en attendant une minute : c'est la
 * seule facon de prouver la borne sans suite lente, et cela porte bien sur le
 * champ que le serveur lit.</p>
 */
@SpringBootTest
class MessageActionsTests {

    private static final String OWNER = "owner-1";
    private static final String ADMIN = "admin-1";
    private static final String MEMBER = "member-1";

    @Autowired private MessagingApplicationService service;
    @Autowired private ConversationRepository conversations;
    @Autowired private ConversationMemberRepository members;
    @Autowired private ConversationBlockRepository blocks;
    @Autowired private MessageRepository messages;
    @Autowired private MessageHiddenForRepository hidden;
    @Autowired private MessageIdempotencyRepository idempotency;
    @Autowired private DirectConversationRepository directConversations;
    @Autowired private EntityManager entityManager;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactions;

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
        hidden.deleteAll();
        idempotency.deleteAll();
        messages.deleteAll();
        blocks.deleteAll();
        members.deleteAll();
        directConversations.deleteAll();
        conversations.deleteAll();
    }

    private UUID group() {
        ConversationView view = service.create(OWNER,
                new CreateConversation(ConversationType.GROUP, "Sortie à Kribi", Set.of(ADMIN, MEMBER)), "corr-1");
        ConversationMemberEntity admin = members.findByConversationIdAndUserId(view.id(), ADMIN).orElseThrow();
        admin.promote(MemberRole.ADMIN);
        members.save(admin);
        return view.id();
    }

    private MessageView say(String actor, UUID conversationId, String body) {
        return service.send(actor, conversationId,
                new SendMessage(UUID.randomUUID().toString(), MessageType.TEXT, body, List.of(), null), "corr-send");
    }

    /**
     * Vieillit un message : l'horloge du serveur ne bouge pas, le message si.
     *
     * <p>Par {@code TransactionTemplate} et non par {@code @Transactional} : une
     * methode annotee et appelee depuis la MEME classe n'est pas interceptee par
     * le proxy de Spring, et l'ecriture echouerait sans transaction.</p>
     */
    void age(UUID messageId, long seconds) {
        transactions.executeWithoutResult(status -> {
            entityManager.createQuery("update MessageEntity m set m.sentAt = :sentAt where m.id = :id")
                    .setParameter("sentAt", Instant.now().minusSeconds(seconds))
                    .setParameter("id", messageId)
                    .executeUpdate();
            entityManager.flush();
            entityManager.clear();
        });
    }

    // ---- G3 : qui peut envoyer --------------------------------------------

    @Test
    @DisplayName("Par défaut, tout le monde écrit")
    void everyoneWritesByDefault() {
        UUID id = group();

        assertThat(conversations.findById(id).orElseThrow().getSendPolicy()).isEqualTo(SendPolicy.ALL_MEMBERS);
        assertThat(say(MEMBER, id, "Bonjour")).isNotNull();
    }

    @Test
    @DisplayName("Administrateurs uniquement : un membre reçoit SEND_RESTRICTED")
    void restrictedGroupRefusesPlainMembers() {
        UUID id = group();

        service.setSendPolicy(OWNER, id, SendPolicy.ADMINS_ONLY, "corr-2");

        assertThatThrownBy(() -> say(MEMBER, id, "Bonjour"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("SEND_RESTRICTED");
        // Le createur et les administrateurs continuent d'ecrire.
        assertThat(say(OWNER, id, "Annonce")).isNotNull();
        assertThat(say(ADMIN, id, "Précision")).isNotNull();
    }

    @Test
    @DisplayName("Le changement laisse un message système, et revenir en arrière aussi")
    void everyChangeLeavesASystemMessage() {
        UUID id = group();

        service.setSendPolicy(OWNER, id, SendPolicy.ADMINS_ONLY, "corr-2");
        service.setSendPolicy(OWNER, id, SendPolicy.ALL_MEMBERS, "corr-3");

        assertThat(messages.findAll().stream()
                .filter(message -> message.getMessageType() == MessageType.SYSTEM)
                .map(MessageEntity::getBody).toList())
                .containsExactly("Seuls les administrateurs peuvent envoyer des messages",
                        "Tous les membres peuvent envoyer des messages");
    }

    @Test
    @DisplayName("Un membre ordinaire ne change pas le réglage")
    void aPlainMemberCannotChangeThePolicy() {
        UUID id = group();

        assertThatThrownBy(() -> service.setSendPolicy(MEMBER, id, SendPolicy.ADMINS_ONLY, "corr-2"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThat(conversations.findById(id).orElseThrow().getSendPolicy()).isEqualTo(SendPolicy.ALL_MEMBERS);
    }

    @Test
    @DisplayName("Redemander le même réglage n'écrit rien")
    void askingForTheSamePolicyChangesNothing() {
        UUID id = group();

        service.setSendPolicy(OWNER, id, SendPolicy.ALL_MEMBERS, "corr-2");

        assertThat(messages.findAll()).isEmpty();
    }

    // ---- G4 : les soixante secondes ---------------------------------------

    @Test
    @DisplayName("Modifier : accepté à 59 secondes, refusé à 61")
    void editingIsAllowedForSixtySeconds() {
        UUID id = group();
        MessageView first = say(MEMBER, id, "Première version");
        age(first.id(), 59);

        assertThat(service.edit(MEMBER, first.id(), "Corrigée", "corr-2").body()).isEqualTo("Corrigée");
        assertThat(messages.findById(first.id()).orElseThrow().getEditedAt()).isNotNull();

        MessageView second = say(MEMBER, id, "Autre message");
        age(second.id(), 61);

        assertThatThrownBy(() -> service.edit(MEMBER, second.id(), "Trop tard", "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("EDIT_WINDOW_EXPIRED");
        assertThat(messages.findById(second.id()).orElseThrow().getBody()).isEqualTo("Autre message");
    }

    @Test
    @DisplayName("Supprimer pour tous : accepté à 59 secondes, refusé à 61")
    void deletingForEveryoneIsAllowedForSixtySeconds() {
        UUID id = group();
        MessageView first = say(MEMBER, id, "À retirer");
        age(first.id(), 59);

        service.delete(MEMBER, first.id(), "corr-2");

        MessageEntity deleted = messages.findById(first.id()).orElseThrow();
        assertThat(deleted.getDeletedAt()).isNotNull();
        // Contenu efface et medias detaches, cote serveur.
        assertThat(deleted.getBody()).isNull();
        assertThat(deleted.getAttachmentIds()).isEmpty();

        MessageView second = say(MEMBER, id, "Trop tard");
        age(second.id(), 61);

        assertThatThrownBy(() -> service.delete(MEMBER, second.id(), "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("DELETE_WINDOW_EXPIRED");
        assertThat(messages.findById(second.id()).orElseThrow().getDeletedAt()).isNull();
    }

    @Test
    @DisplayName("Un autre compte ne modifie ni ne supprime pour tous, même dans le délai")
    void someoneElseCanNeitherEditNorDelete() {
        UUID id = group();
        MessageView message = say(MEMBER, id, "Mon message");

        assertThatThrownBy(() -> service.edit(ADMIN, message.id(), "Détourné", "corr-2"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThatThrownBy(() -> service.delete(OWNER, message.id(), "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");
        assertThat(messages.findById(message.id()).orElseThrow().getBody()).isEqualTo("Mon message");
    }

    @Test
    @DisplayName("Supprimer pour moi : toujours possible, et seulement pour moi")
    void hidingForOneselfIsAlwaysPossible() {
        UUID id = group();
        MessageView message = say(MEMBER, id, "Message d'un autre");
        age(message.id(), 3600);

        // Hors delai, sur le message de quelqu'un d'autre : accepte quand meme.
        service.hideForMe(OWNER, message.id(), "corr-2");

        assertThat(service.messages(OWNER, id, null, null, 50).items()).isEmpty();
        // Pour les autres, rien n'a change.
        assertThat(service.messages(ADMIN, id, null, null, 50).items())
                .extracting(MessageView::body).containsExactly("Message d'un autre");
        // Et le message lui-meme est intact.
        assertThat(messages.findById(message.id()).orElseThrow().getBody()).isEqualTo("Message d'un autre");
    }

    // ---- G4 : epingles -----------------------------------------------------

    @Test
    @DisplayName("Trois épingles au maximum ; la quatrième remplace la plus ancienne sur demande")
    void threePinsAtMost() {
        UUID id = group();
        MessageView first = say(OWNER, id, "Un");
        MessageView second = say(OWNER, id, "Deux");
        MessageView third = say(OWNER, id, "Trois");
        MessageView fourth = say(OWNER, id, "Quatre");
        service.pin(OWNER, first.id(), false, "corr-2");
        service.pin(OWNER, second.id(), false, "corr-3");
        service.pin(OWNER, third.id(), false, "corr-4");

        assertThatThrownBy(() -> service.pin(OWNER, fourth.id(), false, "corr-5"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("PIN_LIMIT_REACHED");
        assertThat(service.pinnedMessages(OWNER, id)).hasSize(3);

        // Apres confirmation cote interface, le plus ancien laisse la place.
        service.pin(OWNER, fourth.id(), true, "corr-6");

        List<UUID> pinned = service.pinnedMessages(OWNER, id).stream().map(MessageView::id).toList();
        assertThat(pinned).hasSize(3).contains(fourth.id()).doesNotContain(first.id());
        // Le plus recemment epingle en tete : c'est lui que montre le bandeau.
        assertThat(pinned.get(0)).isEqualTo(fourth.id());
    }

    @Test
    @DisplayName("Dans un groupe, seuls le créateur et les administrateurs épinglent")
    void onlyAdministratorsPinInAGroup() {
        UUID id = group();
        MessageView message = say(MEMBER, id, "Important");

        assertThatThrownBy(() -> service.pin(MEMBER, message.id(), false, "corr-2"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("FORBIDDEN");

        assertThat(service.pin(ADMIN, message.id(), false, "corr-3").pinnedAt()).isNotNull();
        service.unpin(OWNER, message.id(), "corr-4");
        assertThat(service.pinnedMessages(OWNER, id)).isEmpty();
    }

    @Test
    @DisplayName("Dans une conversation directe, les deux personnes épinglent")
    void bothSidesPinInADirectConversation() {
        ConversationView direct = service.create(MEMBER,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(OWNER)), "corr-1");
        MessageView message = say(MEMBER, direct.id(), "À retenir");

        // Le destinataire n'est ni createur ni administrateur, et c'est voulu :
        // une conversation directe leur appartient autant l'un qu'a l'autre.
        assertThat(service.pin(OWNER, message.id(), false, "corr-2").pinnedAt()).isNotNull();
    }

    // ---- G4 : transfert ----------------------------------------------------

    @Test
    @DisplayName("Transférer recopie le texte et les MÊMES médias, avec la mention")
    void forwardingCopiesTheSameMedia() {
        UUID source = group();
        UUID media = UUID.randomUUID();
        MessageView original = service.send(OWNER, source,
                new SendMessage(UUID.randomUUID().toString(), MessageType.MIXED, "Regarde", List.of(media), null), "corr-2");
        ConversationView target = service.create(OWNER,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(MEMBER)), "corr-3");

        List<MessageView> copies = service.forward(OWNER, original.id(), List.of(target.id()), "corr-4");

        assertThat(copies).hasSize(1);
        assertThat(copies.get(0).attachmentIds()).containsExactly(media);
        assertThat(copies.get(0).body()).isEqualTo("Regarde");
        assertThat(copies.get(0).forwardedFromMessageId()).isEqualTo(original.id());
        assertThat(copies.get(0).conversationId()).isEqualTo(target.id());
        // L'original n'a pas bouge.
        assertThat(messages.findById(original.id()).orElseThrow().getAttachmentIds()).containsExactly(media);
    }

    @Test
    @DisplayName("Transférer vers une conversation où l'on ne peut pas écrire est refusé")
    void forwardingIntoARestrictedConversationIsRefused() {
        UUID source = group();
        MessageView original = say(MEMBER, source, "Un mot");
        UUID restricted = group();
        service.setSendPolicy(OWNER, restricted, SendPolicy.ADMINS_ONLY, "corr-2");

        assertThatThrownBy(() -> service.forward(MEMBER, original.id(), List.of(restricted), "corr-3"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("SEND_RESTRICTED");
        // Rien n'a ete ecrit dans la destination.
        assertThat(messages.findAll().stream()
                .filter(message -> message.getConversationId().equals(restricted))
                .filter(message -> message.getMessageType() != MessageType.SYSTEM).toList()).isEmpty();
    }

    @Test
    @DisplayName("Un message supprimé ne se transfère pas")
    void aDeletedMessageCannotBeForwarded() {
        UUID source = group();
        MessageView original = say(OWNER, source, "À retirer");
        ConversationView target = service.create(OWNER,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(MEMBER)), "corr-2");
        service.delete(OWNER, original.id(), "corr-3");

        assertThatThrownBy(() -> service.forward(OWNER, original.id(), List.of(target.id()), "corr-4"))
                .isInstanceOf(MessagingException.class)
                .extracting(error -> ((MessagingException) error).getCode())
                .isEqualTo("MESSAGE_DELETED");
    }
}
