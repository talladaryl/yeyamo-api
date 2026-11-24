package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.domain.MemberStatus;
import com.yeyamo_mobile.api.messaging_service.domain.MessageType;

/**
 * Le filtrage par expéditeur et par membre, exécuté contre une vraie base.
 *
 * <p>{@code AccountLifecycleServiceTests} porte sur les transitions ; celui-ci
 * porte sur le SQL réellement produit par Hibernate pour les cinq lectures que
 * le mobile appelle : les messages, leur pagination, le compte des non-lus, la
 * liste des membres et {@code memberCount}.</p>
 *
 * <p><strong>Ce qu'il ne couvre pas.</strong> Le schéma vient d'Hibernate et
 * non de Flyway ({@code spring.flyway.enabled=false},
 * {@code ddl-auto=create-drop}) : la migration V4 n'est pas jouée ici.</p>
 */
@DataJpaTest
class MessagingAuthorFilteringJpaTest {

    private static final String MASKED_USER = "user-masked";
    private static final String VISIBLE_USER = "user-visible";
    private static final UUID CONVERSATION = UUID.randomUUID();

    @Autowired
    private MessageRepository messages;

    @Autowired
    private ConversationMemberRepository members;

    @Autowired
    private DeactivatedAuthorRepository authors;

    private UUID maskedMessageId;
    private UUID visibleMessageId;

    @BeforeEach
    void setup() {
        member(MASKED_USER);
        member(VISIBLE_USER);
        maskedMessageId = message(MASKED_USER, "Message du compte en attente");
        visibleMessageId = message(VISIBLE_USER, "Message ordinaire");
    }

    @Test
    void aMaskedSenderDisappearsFromTheConversation() {
        mask(MASKED_USER);

        assertThat(ids(messages.findByConversationIdOrderBySentAtDescIdDesc(
                CONVERSATION, PageRequest.of(0, 50)).getContent())).containsExactly(visibleMessageId);
    }

    @Test
    void aMessageSentAfterTheDeactivationIsHiddenToo() {
        mask(MASKED_USER);

        // Le jeton d'accès reste valide jusqu'à trente minutes : la personne
        // peut encore écrire après l'événement.
        UUID late = message(MASKED_USER, "Écrit après la désactivation");

        assertThat(ids(messages.findByConversationIdOrderBySentAtDescIdDesc(
                CONVERSATION, PageRequest.of(0, 50)).getContent()))
                .containsExactly(visibleMessageId)
                .doesNotContain(late);
    }

    @Test
    void thePaginatedReadHidesTheSameMessages() {
        mask(MASKED_USER);

        // La pagination doit cacher exactement ce que cache la première page,
        // sinon un défilement ferait réapparaître le message.
        assertThat(ids(messages.findByConversationIdBeforeCursor(
                CONVERSATION, Instant.now().plusSeconds(60), null, PageRequest.of(0, 50)).getContent()))
                .containsExactly(visibleMessageId);
    }

    @Test
    void aHiddenMessageIsNotCountedAsUnread() {
        mask(MASKED_USER);

        List<Object[]> unread = messages.countUnreadForViewer(
                VISIBLE_USER, MemberStatus.ACTIVE, List.of(CONVERSATION));

        // Le message du compte masqué est invisible : il ne doit pas gonfler la
        // pastille de non-lus.
        assertThat(unread).isEmpty();
    }

    @Test
    void aMaskedMemberLeavesTheListAndTheCount() {
        mask(MASKED_USER);

        assertThat(members.findByConversationId(CONVERSATION))
                .extracting(ConversationMemberEntity::getUserId)
                .containsExactly(VISIBLE_USER);
        // memberCount doit suivre la liste, sinon l'écran annonce deux membres
        // et n'en affiche qu'un.
        assertThat(members.countByConversationIdAndStatus(CONVERSATION, MemberStatus.ACTIVE)).isEqualTo(1);
        assertThat(members.countActiveByConversationIds(List.of(CONVERSATION), MemberStatus.ACTIVE))
                .singleElement()
                .satisfies(row -> assertThat(row[1]).isEqualTo(1L));
    }

    @Test
    void erasureBringsTheMessagesBackAndRemovesTheMembership() {
        mask(MASKED_USER);

        // À l'effacement : masked repasse à faux, et l'appartenance part.
        DeactivatedAuthorEntity row = authors.findById(MASKED_USER).orElseThrow();
        row.setMasked(false);
        row.setErased(true);
        authors.saveAndFlush(row);
        members.deleteByUserId(MASKED_USER);

        assertThat(ids(messages.findByConversationIdOrderBySentAtDescIdDesc(
                CONVERSATION, PageRequest.of(0, 50)).getContent()))
                .containsExactlyInAnyOrder(maskedMessageId, visibleMessageId);
        assertThat(members.countByConversationIdAndStatus(CONVERSATION, MemberStatus.ACTIVE)).isEqualTo(1);
    }

    @Test
    void anUntouchedDatabaseHidesNothing() {
        assertThat(ids(messages.findByConversationIdOrderBySentAtDescIdDesc(
                CONVERSATION, PageRequest.of(0, 50)).getContent()))
                .containsExactlyInAnyOrder(maskedMessageId, visibleMessageId);
        assertThat(members.countByConversationIdAndStatus(CONVERSATION, MemberStatus.ACTIVE)).isEqualTo(2);
    }

    @Test
    void theOwnConversationsOfAMaskedAccountAreStillListed() {
        mask(MASKED_USER);

        // findByUserId ne filtre pas : la personne doit continuer de voir ses
        // conversations pendant le délai de grâce, pour que la réactivation
        // soit compréhensible.
        assertThat(members.findByUserId(MASKED_USER))
                .extracting(ConversationMemberEntity::getConversationId)
                .containsExactly(CONVERSATION);
    }

    // ---- outillage --------------------------------------------------------

    private void mask(String userId) {
        authors.saveAndFlush(new DeactivatedAuthorEntity(userId, true, false, Instant.now()));
    }

    /** Les deux entites exposent des fabriques, pas des mutateurs. */
    private void member(String userId) {
        members.saveAndFlush(ConversationMemberEntity.active(CONVERSATION, userId, MemberRole.MEMBER));
    }

    private UUID message(String senderId, String body) {
        return messages.saveAndFlush(MessageEntity.create(CONVERSATION, senderId,
                UUID.randomUUID().toString(), MessageType.TEXT, body, List.of(), null)).getId();
    }

    private List<UUID> ids(List<MessageEntity> rows) {
        return rows.stream().map(MessageEntity::getId).toList();
    }
}
