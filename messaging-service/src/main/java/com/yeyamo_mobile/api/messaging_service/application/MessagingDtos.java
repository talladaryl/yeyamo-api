package com.yeyamo_mobile.api.messaging_service.application;

import java.time.Instant;
import java.util.*;
import com.yeyamo_mobile.api.messaging_service.domain.*;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.*;

public final class MessagingDtos {
    private MessagingDtos() {}

    public record CreateConversation(ConversationType type, String title, Set<String> participantIds) {}

    public record SendMessage(String clientMessageId, MessageType type, String body, List<UUID> attachmentIds, UUID replyToMessageId) {}

    public record ConversationView(UUID id, ConversationType type, String title, String ownerId, Instant createdAt, Instant updatedAt, UUID lastMessageId, String lastMessagePreview, Instant lastMessageAt, List<MemberView> members, int memberCount, com.yeyamo_mobile.api.messaging_service.domain.SendPolicy sendPolicy, Instant archivedAt) {
        /**
         * Members are ordered OWNER first, then by arrival, so the mobile group
         * screen can show the administrator at the top without re-sorting, and
         * {@code memberCount} is the size of that active list.
         *
         * <p>Prefer {@link #from(ConversationEntity, List, long)} where a
         * counted total is available: this overload derives the count from the
         * list it is given, which is only correct when that list is complete.</p>
         */
        public static ConversationView from(ConversationEntity c, List<ConversationMemberEntity> members) {
            List<MemberView> active = activeOrdered(members);
            return from(c, members, active.size());
        }

        public static ConversationView from(ConversationEntity c, List<ConversationMemberEntity> members, long memberCount) {
            return new ConversationView(c.getId(), c.getType(), c.getTitle(), c.getOwnerId(), c.getCreatedAt(), c.getUpdatedAt(), c.getLastMessageId(), c.getLastMessagePreview(), c.getLastMessageAt(), activeOrdered(members), (int) memberCount, c.getSendPolicy(), c.getArchivedAt());
        }

        private static List<MemberView> activeOrdered(List<ConversationMemberEntity> members) {
            return members.stream()
                    .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                    .sorted(java.util.Comparator
                            .comparing((ConversationMemberEntity member) -> member.getRole() == MemberRole.OWNER ? 0 : 1)
                            .thenComparing(ConversationMemberEntity::getJoinedAt,
                                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                    .map(MemberView::from)
                    .toList();
        }
    }

    /** Persistence projection for the current viewer; member details are batch-enriched by the service. */
    public record InboxConversationRow(UUID id, ConversationType type, String title, MemberRole role, Instant updatedAt, String lastMessagePreview, Instant lastMessageAt) {}

    /** Inbox contract deliberately carries auth-subject member ids for one mobile identity-batch resolution. */
    public record ConversationSummary(UUID id, ConversationType type, String title, MemberRole role, Instant updatedAt, String lastMessagePreview, Instant lastMessageAt, List<String> memberIds, long unreadCount, int memberCount) {}

    public record MemberView(String userId, MemberRole role, MemberStatus status, Instant joinedAt, Instant leftAt, UUID lastReadMessageId, Instant lastReadAt) {
        public static MemberView from(ConversationMemberEntity m) {
            return new MemberView(m.getUserId(), m.getRole(), m.getStatus(), m.getJoinedAt(), m.getLeftAt(), m.getLastReadMessageId(), m.getLastReadAt());
        }
    }

    /**
     * Un compte bloque dans une conversation (C6c G2).
     *
     * <p>Seuls des identifiants : les noms et les photos sont resolus par le
     * mobile, comme pour les membres.</p>
     */
    public record BlockedMemberView(String userId, String blockedBy, Instant blockedAt) {
        public static BlockedMemberView from(com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationBlockEntity entity) {
            return new BlockedMemberView(entity.getUserId(), entity.getBlockedBy(), entity.getBlockedAt());
        }
    }

    public record ReplyPreview(UUID id, String senderId, String body, MessageType type, Instant sentAt, boolean deleted) {
        public static ReplyPreview from(MessageEntity message) {
            if (message == null) return null;
            return new ReplyPreview(message.getId(), message.getSenderId(), message.getDeletedAt() == null ? message.getBody() : null, message.getMessageType(), message.getSentAt(), message.getDeletedAt() != null);
        }
    }

    /**
     * Un message. Les trois derniers champs sont des AJOUTS de C6c G4 :
     * l'epingle, qui l'a posee, et le message d'origine d'un transfert.
     */
    public record MessageView(UUID id, UUID conversationId, String senderId, String clientMessageId, MessageType type, String body, List<UUID> attachmentIds, UUID replyToMessageId, ReplyPreview replyTo, Instant sentAt, Instant editedAt, Instant deletedAt, Instant pinnedAt, String pinnedBy, UUID forwardedFromMessageId) {
        public static MessageView from(MessageEntity m) {
            return from(m, null);
        }
        public static MessageView from(MessageEntity m, ReplyPreview replyTo) {
            return new MessageView(m.getId(), m.getConversationId(), m.getSenderId(), m.getClientMessageId(), m.getMessageType(), m.getBody(), m.getAttachmentIds(), m.getReplyToMessageId(), replyTo, m.getSentAt(), m.getEditedAt(), m.getDeletedAt(), m.getPinnedAt(), m.getPinnedBy(), m.getForwardedFromMessageId());
        }
    }

    public record MessageSlice(List<MessageView> items, Instant nextBefore, UUID nextBeforeId, boolean hasNext) {}
}
