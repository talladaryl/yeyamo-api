package com.yeyamo_mobile.api.messaging_service.application;

import static com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.*;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.*;

@Service
@Transactional
public class MessagingApplicationService {
    private static final Logger log = LoggerFactory.getLogger(MessagingApplicationService.class);
    private final ConversationRepository conversations;
    private final ConversationMemberRepository members;
    private final DirectConversationRepository direct;
    private final MessageRepository messages;
    private final MessageIdempotencyRepository idempotency;
    private final MessagingEventPort events;
    private final com.yeyamo_mobile.api.messaging_service.infrastructure.client.PartnerIdentityClient partnerIdentityClient;
    private final int groupMax;
    private final int messageMax;
    private final int attachmentMax;
    private final int editMinutes;

    public MessagingApplicationService(
            ConversationRepository conversations,
            ConversationMemberRepository members,
            DirectConversationRepository direct,
            MessageRepository messages,
            MessageIdempotencyRepository idempotency,
            MessagingEventPort events,
            @Value("${messaging.group.max-members:100}") int groupMax,
            @Value("${messaging.message.max-length:4000}") int messageMax,
            @Value("${messaging.message.max-attachments:10}") int attachmentMax,
            @Value("${messaging.message.edit-window-minutes:15}") int editMinutes) {
        this(conversations, members, direct, messages, idempotency, events, null, groupMax, messageMax, attachmentMax, editMinutes);
    }

    @Autowired
    public MessagingApplicationService(
            ConversationRepository conversations,
            ConversationMemberRepository members,
            DirectConversationRepository direct,
            MessageRepository messages,
            MessageIdempotencyRepository idempotency,
            MessagingEventPort events,
            @Autowired(required = false) com.yeyamo_mobile.api.messaging_service.infrastructure.client.PartnerIdentityClient partnerIdentityClient,
            @Value("${messaging.group.max-members:100}") int groupMax,
            @Value("${messaging.message.max-length:4000}") int messageMax,
            @Value("${messaging.message.max-attachments:10}") int attachmentMax,
            @Value("${messaging.message.edit-window-minutes:15}") int editMinutes) {
        this.conversations = conversations;
        this.members = members;
        this.direct = direct;
        this.messages = messages;
        this.idempotency = idempotency;
        this.events = events;
        this.partnerIdentityClient = partnerIdentityClient;
        this.groupMax = groupMax;
        this.messageMax = messageMax;
        this.attachmentMax = attachmentMax;
        this.editMinutes = editMinutes;
    }

    public ConversationView createPartnerConversation(String actor, UUID partnerId, String correlation) {
        if (partnerIdentityClient == null) {
            throw error("PARTNER_SERVICE_UNAVAILABLE", "Partner identity resolution is not configured");
        }
        String targetUserId = partnerIdentityClient.resolveUserId(partnerId);
        return create(actor, new CreateConversation(ConversationType.DIRECT, null, Set.of(targetUserId)), correlation);
    }

    public ConversationView createArtisanConversation(String actor, UUID artisanId, String correlation) {
        if (partnerIdentityClient == null) {
            throw error("PARTNER_SERVICE_UNAVAILABLE", "Artisan identity resolution is not configured");
        }
        String targetUserId = partnerIdentityClient.resolveUserId(artisanId);
        if (actor.equals(targetUserId)) {
            throw error("SELF_CONVERSATION_FORBIDDEN", "You cannot contact your own artisan profile");
        }
        return create(actor, new CreateConversation(ConversationType.DIRECT, null, Set.of(targetUserId)), correlation);
    }

    public ConversationView create(String actor, CreateConversation command, String correlation) {
        ConversationType type = Objects.requireNonNull(command.type(), "type");
        Set<String> participants = new LinkedHashSet<>(command.participantIds() == null ? Set.of() : command.participantIds());
        if (type == ConversationType.DIRECT && participants.contains(actor)) {
            throw error("SELF_CONVERSATION_FORBIDDEN", "You cannot create a direct conversation with yourself");
        }
        participants.remove(actor);
        if (type == ConversationType.DIRECT) {
            if (participants.size() != 1) {
                throw error("INVALID_DIRECT_MEMBERS", "Direct conversation requires exactly one other participant");
            }
            String pair = pair(actor, participants.iterator().next());
            var existing = direct.findById(pair);
            if (existing.isPresent()) {
                log.info("event=DIRECT_CONVERSATION_RESOLVED actorId={} conversationId={}", actor, existing.get().getConversationId());
                return get(actor, existing.get().getConversationId());
            }
        } else {
            if (command.title() == null || command.title().isBlank()) {
                throw error("GROUP_TITLE_REQUIRED", "Group title is required");
            }
            if (participants.size() + 1 > groupMax) {
                throw error("TOO_MANY_MEMBERS", "Group member limit exceeded");
            }
        }
        ConversationEntity conversation = conversations.save(ConversationEntity.create(type, normalizeTitle(type, command.title()), actor));
        List<ConversationMemberEntity> saved = new ArrayList<>();
        saved.add(members.save(ConversationMemberEntity.active(conversation.getId(), actor, MemberRole.OWNER)));
        for (String user : participants) {
            saved.add(members.save(ConversationMemberEntity.active(conversation.getId(), required(user, "participantId"), MemberRole.MEMBER)));
        }
        if (type == ConversationType.DIRECT) {
            direct.save(new DirectConversationEntity(pair(actor, participants.iterator().next()), conversation.getId()));
            log.info("event=DIRECT_CONVERSATION_CREATED actorId={} conversationId={}", actor, conversation.getId());
        }
        events.publish("messaging.conversation.created", conversation.getId().toString(), actor, correlation, participants, Map.of("conversationId", conversation.getId(), "conversationType", type.name(), "actorId", actor), ConversationView.from(conversation, saved));
        return ConversationView.from(conversation, saved);
    }

    @Transactional(readOnly = true)
    public ConversationView get(String actor, UUID id) {
        ConversationEntity c = conversation(id);
        activeMember(id, actor);
        return ConversationView.from(c, members.findByConversationId(id),
                members.countByConversationIdAndStatus(id, MemberStatus.ACTIVE));
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(String actor) {
        return enrichInbox(actor, members.findUserConversationSummaries(actor, MemberStatus.ACTIVE));
    }
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<ConversationSummary> page(String actor, org.springframework.data.domain.Pageable pageable) {
        var safe = org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), 100), org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "updatedAt"));
        var rows = members.findUserConversationSummaries(actor, MemberStatus.ACTIVE, safe);
        return new org.springframework.data.domain.PageImpl<>(enrichInbox(actor, rows.getContent()), safe, rows.getTotalElements());
    }

    public ConversationView addMember(String actor, UUID id, String user, String correlation) {
        return addMemberWithRole(actor, id, user, MemberRole.MEMBER, correlation);
    }

    /**
     * Adds a member with an explicit role, idempotently.
     *
     * <p>Used by the outing-group reconciliation, which has to be able to
     * restore an organizer as {@code OWNER} and not only as a plain member.
     * Re-running it on someone already active changes nothing and raises
     * nothing, so replaying a Kafka message or two clients opening the group at
     * once are both harmless.</p>
     */
    public ConversationView addMemberWithRole(String actor, UUID id, String user, MemberRole role, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        ConversationMemberEntity admin = activeMember(id, actor);
        if (admin.getRole() != MemberRole.OWNER && admin.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
        List<ConversationMemberEntity> current = members.findByConversationId(id);
        var existing = members.findByConversationIdAndUserId(id, user);
        if (existing.isPresent() && existing.get().getStatus() == MemberStatus.ACTIVE) {
            return ConversationView.from(c, current);
        }
        // Checked only when a member is really about to be added, so a
        // no-op re-add on a full group does not fail.
        if (current.stream().filter(x -> x.getStatus() == MemberStatus.ACTIVE).count() >= groupMax) {
            throw error("TOO_MANY_MEMBERS", "Group member limit exceeded");
        }
        ConversationMemberEntity added = members.save(ConversationMemberEntity.active(id, user, role));
        events.publish("messaging.member.added", id.toString(), actor, correlation, List.of(user), Map.of("conversationId", id, "userId", user, "actorId", actor), MemberView.from(added));
        return ConversationView.from(c, members.findByConversationId(id));
    }

    public void removeMember(String actor, UUID id, String user, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        ConversationMemberEntity admin = activeMember(id, actor);
        if (admin.getRole() != MemberRole.OWNER && admin.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
        ConversationMemberEntity target = activeMember(id, user);
        if (target.getRole() == MemberRole.OWNER) {
            throw error("OWNER_CANNOT_BE_REMOVED", "Conversation owner cannot be removed");
        }
        target.leave(MemberStatus.REMOVED);
        members.save(target);
        events.publish("messaging.member.removed", id.toString(), actor, correlation, List.of(user), Map.of("conversationId", id, "userId", user, "actorId", actor), Map.of("conversationId", id, "userId", user));
    }

    public void leave(String actor, UUID id, String correlation) {
        ConversationEntity c = conversation(id);
        ConversationMemberEntity member = activeMember(id, actor);
        if (member.getRole() == MemberRole.OWNER && c.getType() == ConversationType.GROUP) {
            throw error("OWNER_CANNOT_LEAVE", "Transfer ownership before leaving");
        }
        member.leave(MemberStatus.LEFT);
        members.save(member);
        events.publish("messaging.member.left", id.toString(), actor, correlation, recipientIds(id, actor), Map.of("conversationId", id, "userId", actor), Map.of("conversationId", id, "userId", actor));
    }

    public MessageView send(String actor, UUID id, SendMessage command, String correlation) {
        activeMember(id, actor);
        String client = required(command.clientMessageId(), "clientMessageId");
        var replay = idempotency.findBySenderIdAndClientMessageId(actor, client);
        if (replay.isPresent()) {
            MessageEntity existing = messages.findById(replay.get().getMessageId()).orElseThrow(() -> error("MESSAGE_NOT_FOUND", "Message replay target not found"));
            MessageView view = view(existing);
            events.publish("messaging.message.sent", id.toString(), actor, correlation, recipientIds(id, actor), messagePayload(view), view);
            return view;
        }
        validate(command);
        MessageEntity replyTarget = null;
        if (command.replyToMessageId() != null) {
            MessageEntity parent = message(command.replyToMessageId());
            if (!parent.getConversationId().equals(id)) {
                throw error("INVALID_REPLY", "Reply target belongs to another conversation");
            }
            replyTarget = parent;
        }
        MessageEntity saved = messages.save(MessageEntity.create(id, actor, client, command.type(), normalizeBody(command.body()), command.attachmentIds(), command.replyToMessageId()));
        idempotency.save(new MessageIdempotencyEntity(actor, client, saved.getId(), id));
        ConversationEntity conversation = conversation(id);
        conversation.message(saved.getId(), preview(saved), saved.getSentAt());
        conversations.save(conversation);
        MessageView view = MessageView.from(saved, ReplyPreview.from(replyTarget));
        log.info("event={} actorId={} conversationId={} messageId={} messageLength={} hasReply={}", replyTarget == null ? "MESSAGE_PERSISTED" : "MESSAGE_REPLY_PERSISTED", actor, id, saved.getId(), saved.getBody() == null ? 0 : saved.getBody().length(), replyTarget != null);
        events.publish("messaging.message.sent", id.toString(), actor, correlation, recipientIds(id, actor), messagePayload(view), view);
        log.info("event=MESSAGE_EVENT_PUBLISHED actorId={} conversationId={} messageId={} correlationId={}", actor, id, saved.getId(), correlation);
        return view;
    }

    @Transactional(readOnly = true)
    public MessageSlice messages(String actor, UUID id, Instant before, int limit) {
        return messages(actor, id, before, null, limit);
    }

    @Transactional(readOnly = true)
    public MessageSlice messages(String actor, UUID id, Instant before, UUID beforeId, int limit) {
        activeMember(id, actor);
        int size = Math.max(1, Math.min(limit, 100));
        var slice = before == null
                ? messages.findByConversationIdOrderBySentAtDescIdDesc(id, PageRequest.of(0, size))
                : messages.findByConversationIdBeforeCursor(id, before, beforeId, PageRequest.of(0, size));
        Map<UUID, MessageEntity> replyTargets = messages.findAllById(slice.getContent().stream().map(MessageEntity::getReplyToMessageId).filter(Objects::nonNull).distinct().toList()).stream().collect(java.util.stream.Collectors.toMap(MessageEntity::getId, java.util.function.Function.identity()));
        List<MessageView> items = slice.getContent().stream().map(message -> MessageView.from(message, ReplyPreview.from(replyTargets.get(message.getReplyToMessageId())))).toList();
        Instant next = items.isEmpty() ? null : items.get(items.size() - 1).sentAt();
        UUID nextId = items.isEmpty() ? null : items.get(items.size() - 1).id();
        log.info("event=MESSAGE_HISTORY_RESOLVED actorId={} conversationId={} count={} hasNext={}", actor, id, items.size(), slice.hasNext());
        return new MessageSlice(items, next, nextId, slice.hasNext());
    }

    public MessageView edit(String actor, UUID messageId, String body, String correlation) {
        MessageEntity stored = message(messageId);
        activeMember(stored.getConversationId(), actor);
        if (!stored.getSenderId().equals(actor)) {
            throw error("FORBIDDEN", "Only sender can edit message");
        }
        if (stored.getDeletedAt() != null) {
            throw error("MESSAGE_DELETED", "Deleted message cannot be edited");
        }
        if (stored.getSentAt().plus(Duration.ofMinutes(editMinutes)).isBefore(Instant.now())) {
            throw error("EDIT_WINDOW_EXPIRED", "Message edit window expired");
        }
        String normalized = normalizeBody(body);
        if (normalized == null) {
            throw error("EMPTY_MESSAGE", "Message body is required");
        }
        stored.edit(normalized);
        messages.save(stored);
        MessageView view = MessageView.from(stored);
        events.publish("messaging.message.edited", stored.getConversationId().toString(), actor, correlation, recipientIds(stored.getConversationId(), actor), messagePayload(view), view);
        return view;
    }

    public void delete(String actor, UUID messageId, String correlation) {
        MessageEntity stored = message(messageId);
        activeMember(stored.getConversationId(), actor);
        if (!stored.getSenderId().equals(actor)) {
            throw error("FORBIDDEN", "Only sender can delete message");
        }
        if (stored.getDeletedAt() != null) {
            return;
        }
        stored.delete();
        messages.save(stored);
        events.publish("messaging.message.deleted", stored.getConversationId().toString(), actor, correlation, recipientIds(stored.getConversationId(), actor), Map.of("conversationId", stored.getConversationId(), "messageId", messageId, "senderId", actor), MessageView.from(stored));
    }

    public void read(String actor, UUID id, UUID messageId, String correlation) {
        ConversationMemberEntity member = activeMember(id, actor);
        MessageEntity message = message(messageId);
        if (!message.getConversationId().equals(id)) {
            throw error("INVALID_MESSAGE", "Message belongs to another conversation");
        }
        member.read(messageId, Instant.now());
        members.save(member);
        log.info("event=CONVERSATION_MARKED_READ actorId={} conversationId={} messageId={}", actor, id, messageId);
        events.publish("messaging.message.read", id.toString(), actor, correlation, recipientIds(id, actor), Map.of("conversationId", id, "messageId", messageId, "readerId", actor), Map.of("conversationId", id, "messageId", messageId, "readerId", actor));
    }

    @Transactional(readOnly = true)
    public boolean isActiveMember(String user, UUID conversation) {
        return members.findByConversationIdAndUserId(conversation, user).filter(m -> m.getStatus() == MemberStatus.ACTIVE).isPresent();
    }

    private ConversationEntity conversation(UUID id) {
        return conversations.findById(id).orElseThrow(() -> error("CONVERSATION_NOT_FOUND", "Conversation not found"));
    }

    private MessageEntity message(UUID id) {
        return messages.findById(id).orElseThrow(() -> error("MESSAGE_NOT_FOUND", "Message not found"));
    }

    private ConversationMemberEntity activeMember(UUID id, String user) {
        return members.findByConversationIdAndUserId(id, user).filter(m -> m.getStatus() == MemberStatus.ACTIVE).orElseThrow(() -> error("FORBIDDEN", "User is not an active conversation member"));
    }

    private void ensureGroup(ConversationEntity c) {
        if (c.getType() != ConversationType.GROUP) {
            throw error("DIRECT_MEMBERS_IMMUTABLE", "Direct conversation membership cannot change");
        }
    }

    private List<String> recipientIds(UUID id, String excluded) {
        return members.findByConversationId(id).stream().filter(m -> m.getStatus() == MemberStatus.ACTIVE && !m.getUserId().equals(excluded)).map(ConversationMemberEntity::getUserId).toList();
    }

    private List<ConversationSummary> enrichInbox(String actor, List<InboxConversationRow> rows) {
        if (rows.isEmpty()) return List.of();
        List<UUID> ids = rows.stream().map(InboxConversationRow::id).toList();
        Map<UUID, List<String>> memberIds = members.findByConversationIdIn(ids).stream()
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .collect(java.util.stream.Collectors.groupingBy(ConversationMemberEntity::getConversationId, java.util.stream.Collectors.mapping(ConversationMemberEntity::getUserId, java.util.stream.Collectors.toList())));
        Map<UUID, Long> unread = messages.countUnreadForViewer(actor, MemberStatus.ACTIVE, ids).stream()
                .collect(java.util.stream.Collectors.toMap(row -> (UUID) row[0], row -> ((Number) row[1]).longValue()));
        log.info("event=CONVERSATION_PARTICIPANTS_RESOLVED actorId={} conversationCount={} participantCount={}", actor, rows.size(), memberIds.values().stream().mapToInt(List::size).sum());
        Map<UUID, Long> memberCounts = members.countActiveByConversationIds(ids, MemberStatus.ACTIVE).stream()
                .collect(java.util.stream.Collectors.toMap(row -> (UUID) row[0], row -> ((Number) row[1]).longValue()));
        return rows.stream().map(row -> new ConversationSummary(row.id(), row.type(), row.title(), row.role(), row.updatedAt(), row.lastMessagePreview(), row.lastMessageAt(), memberIds.getOrDefault(row.id(), List.of()), unread.getOrDefault(row.id(), 0L), memberCounts.getOrDefault(row.id(), 0L).intValue())).toList();
    }

    private MessageView view(MessageEntity message) {
        MessageEntity replyTarget = message.getReplyToMessageId() == null ? null : messages.findById(message.getReplyToMessageId()).orElse(null);
        return MessageView.from(message, ReplyPreview.from(replyTarget));
    }

    private void validate(SendMessage c) {
        if (c.type() == null || c.type() == MessageType.SYSTEM) {
            throw error("INVALID_MESSAGE_TYPE", "Client message type is invalid");
        }
        String body = normalizeBody(c.body());
        List<UUID> a = c.attachmentIds() == null ? List.of() : c.attachmentIds();
        if (a.size() > attachmentMax) {
            throw error("TOO_MANY_ATTACHMENTS", "Attachment limit exceeded");
        }
        if (body != null && body.length() > messageMax) {
            throw error("MESSAGE_TOO_LONG", "Message length exceeded");
        }
        if (c.type() == MessageType.TEXT && (body == null || !a.isEmpty()) || c.type() == MessageType.MEDIA && a.isEmpty() || c.type() == MessageType.MIXED && (body == null || a.isEmpty())) {
            throw error("INVALID_MESSAGE_CONTENT", "Message content does not match its type");
        }
    }

    private Map<String, Object> messagePayload(MessageView m) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("conversationId", m.conversationId());
        p.put("messageId", m.id());
        p.put("senderId", m.senderId());
        p.put("messageType", m.type());
        p.put("bodyPreview", m.body() == null ? "" : m.body().substring(0, Math.min(120, m.body().length())));
        p.put("attachmentIds", m.attachmentIds());
        p.put("sentAt", m.sentAt());
        return p;
    }

    private String preview(MessageEntity m) {
        if (m.getBody() != null) {
            return m.getBody().substring(0, Math.min(120, m.getBody().length()));
        }
        return "[Media]";
    }

    private String pair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "#" + b : b + "#" + a;
    }

    private String normalizeTitle(ConversationType t, String v) {
        if (t == ConversationType.DIRECT) {
            return null;
        }
        String x = required(v, "title").trim();
        return x.length() > 120 ? x.substring(0, 120) : x;
    }

    private String normalizeBody(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private String required(String v, String field) {
        if (v == null || v.isBlank()) {
            throw error("INVALID_REQUEST", field + " is required");
        }
        return v;
    }

    private MessagingException error(String c, String m) {
        return new MessagingException(c, m);
    }
}
