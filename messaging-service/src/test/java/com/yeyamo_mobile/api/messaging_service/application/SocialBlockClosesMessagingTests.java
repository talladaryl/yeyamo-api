package com.yeyamo_mobile.api.messaging_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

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
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.SendMessage;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.domain.MessageType;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.PartnerIdentityClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.SocialBlockClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationBlockRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationMemberRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.DirectConversationRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.MessageIdempotencyRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.MessageRepository;

/**
 * T2-A 2.2. Un blocage entre comptes ferme AUSSI la messagerie.
 *
 * <p><strong>L'incoherence mesuree en production.</strong> auth 55 bloque auth 5
 * depuis le 8 decembre : l'abonnement etait bien refuse, et les deux comptes
 * continuaient pourtant de s'ecrire. Le blocage dans un groupe
 * ({@code ConversationBlockEntity}) est une autre regle et ne disait rien de
 * celle-ci ; messaging-service n'avait AUCUN moyen de connaitre le blocage entre
 * comptes.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : rien
 * n'interrogeait user-service, et les trois gestes passaient.</p>
 */
@SpringBootTest
class SocialBlockClosesMessagingTests {

    private static final String FIVE = "5";
    private static final String FIFTY_FIVE = "55";
    private static final String THIRD = "57";

    @Autowired private MessagingApplicationService service;
    @Autowired private ConversationRepository conversations;
    @Autowired private ConversationMemberRepository members;
    @Autowired private ConversationBlockRepository blocks;
    @Autowired private MessageRepository messages;
    @Autowired private MessageIdempotencyRepository idempotency;
    @Autowired private DirectConversationRepository directConversations;

    @MockitoBean private SocialBlockClient socialBlocks;
    @MockitoBean private PartnerIdentityClient partnerIdentityClient;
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
        reset(socialBlocks);
    }

    /** Le blocage reel : il refuse dans les DEUX sens, sans dire lequel bloque. */
    private void blockedBetween(String one, String other) {
        doThrow(new MessagingException("MESSAGING_BLOCKED", "Vous ne pouvez pas échanger avec ce compte."))
                .when(socialBlocks).requireNotBlocked(one, other);
        doThrow(new MessagingException("MESSAGING_BLOCKED", "Vous ne pouvez pas échanger avec ce compte."))
                .when(socialBlocks).requireNotBlocked(other, one);
    }

    private UUID directBetween(String one, String other) {
        doNothing().when(socialBlocks).requireNotBlocked(any(), any());
        ConversationView view = service.create(one,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(other)), "corr");
        reset(socialBlocks);
        return view.id();
    }

    @Test
    @DisplayName("ouvrir une conversation est refusé, dans un sens comme dans l'autre")
    void openingADirectConversationIsRefusedInBothDirections() {
        blockedBetween(FIVE, FIFTY_FIVE);

        assertThatThrownBy(() -> service.create(FIVE,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(FIFTY_FIVE)), "corr"))
                .isInstanceOf(MessagingException.class)
                .hasMessage("Vous ne pouvez pas échanger avec ce compte.");

        assertThatThrownBy(() -> service.create(FIFTY_FIVE,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(FIVE)), "corr"))
                .isInstanceOf(MessagingException.class);

        assertThat(conversations.findAll()).isEmpty();
    }

    @Test
    @DisplayName("envoyer un message dans une conversation déjà ouverte est refusé")
    void sendingInAnAlreadyOpenConversationIsRefused() {
        UUID conversation = directBetween(FIVE, FIFTY_FIVE);
        blockedBetween(FIVE, FIFTY_FIVE);

        assertThatThrownBy(() -> service.send(FIVE, conversation,
                new SendMessage("client-1", MessageType.TEXT, "Bonjour", null, null), "corr"))
                .isInstanceOf(MessagingException.class)
                .hasMessage("Vous ne pouvez pas échanger avec ce compte.");

        assertThatThrownBy(() -> service.send(FIFTY_FIVE, conversation,
                new SendMessage("client-2", MessageType.TEXT, "Bonjour", null, null), "corr"))
                .isInstanceOf(MessagingException.class);

        assertThat(messages.findAll()).isEmpty();
    }

    @Test
    @DisplayName("la conversation existante reste LISIBLE : seule l'écriture est fermée")
    void theExistingConversationStaysReadable() {
        UUID conversation = directBetween(FIVE, FIFTY_FIVE);
        service.send(FIVE, conversation, new SendMessage("client-0", MessageType.TEXT, "Avant", null, null), "corr");
        blockedBetween(FIVE, FIFTY_FIVE);

        assertThatCode(() -> service.get(FIVE, conversation)).doesNotThrowAnyException();
        assertThat(service.messages(FIVE, conversation, null, 50).items()).hasSize(1);
    }

    @Test
    @DisplayName("ajouter dans un groupe quelqu'un qu'on ne peut pas joindre est refusé")
    void addingABlockedAccountToAGroupIsRefused() {
        doNothing().when(socialBlocks).requireNotBlocked(any(), any());
        UUID group = service.create(FIVE,
                new CreateConversation(ConversationType.GROUP, "Sortie à Kribi", Set.of(THIRD)), "corr").id();
        reset(socialBlocks);
        blockedBetween(FIVE, FIFTY_FIVE);

        assertThatThrownBy(() -> service.addMember(FIVE, group, FIFTY_FIVE, "corr"))
                .isInstanceOf(MessagingException.class)
                .hasMessage("Vous ne pouvez pas échanger avec ce compte.");

        assertThat(members.findByConversationIdAndUserId(group, FIFTY_FIVE)).isEmpty();
    }

    @Test
    @DisplayName("sans blocage, tout passe comme avant")
    void withoutABlockEverythingStillWorks() {
        doNothing().when(socialBlocks).requireNotBlocked(any(), any());

        UUID conversation = service.create(FIVE,
                new CreateConversation(ConversationType.DIRECT, null, Set.of(FIFTY_FIVE)), "corr").id();
        service.send(FIVE, conversation,
                new SendMessage("client-1", MessageType.TEXT, "Bonjour", null, null), "corr");

        assertThat(messages.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("une vérification impossible refuse l'envoi, elle ne l'autorise pas")
    void anUnavailableCheckRefusesTheSend() {
        UUID conversation = directBetween(FIVE, FIFTY_FIVE);
        doThrow(new MessagingException("BLOCKS_UNAVAILABLE",
                "La vérification des blocages est momentanément indisponible"))
                .when(socialBlocks).requireNotBlocked(any(), any());

        assertThatThrownBy(() -> service.send(FIVE, conversation,
                new SendMessage("client-1", MessageType.TEXT, "Bonjour", null, null), "corr"))
                .isInstanceOf(MessagingException.class);

        assertThat(messages.findAll()).isEmpty();
    }

    @Test
    @DisplayName("un message de groupe n'interroge pas le blocage entre comptes")
    void aGroupMessageDoesNotConsultTheAccountBlock() {
        doNothing().when(socialBlocks).requireNotBlocked(any(), any());
        UUID group = service.create(FIVE,
                new CreateConversation(ConversationType.GROUP, "Sortie à Kribi", Set.of(THIRD)), "corr").id();
        reset(socialBlocks);
        // Aucune doublure : si l'envoi l'interrogeait, Mockito rendrait un refus nul
        // et le test passerait quand meme -- c'est pourquoi on verifie l'ABSENCE
        // d'appel plutot que son resultat.
        service.send(FIVE, group, new SendMessage("client-1", MessageType.TEXT, "Bonjour", null, null), "corr");

        org.mockito.Mockito.verify(socialBlocks, org.mockito.Mockito.never())
                .requireNotBlocked(any(), any());
        assertThat(messages.findAll()).hasSize(1);
    }
}
