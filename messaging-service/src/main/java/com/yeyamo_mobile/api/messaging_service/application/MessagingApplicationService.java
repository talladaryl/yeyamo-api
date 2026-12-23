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
    /** T2-A 2.2. LA regle de blocage entre comptes, lue a sa source. */
    private final com.yeyamo_mobile.api.messaging_service.infrastructure.client.SocialBlockClient socialBlocks;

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
        this(conversations, members, direct, messages, idempotency, events, null, null, groupMax, messageMax, attachmentMax, editMinutes);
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
            /*
             * T2-A 2.2. Le blocage entre comptes, lu chez user-service.
             *
             * <p>Facultatif pour que les tests unitaires et les montages
             * autonomes continuent de construire ce service sans client HTTP.
             * Absent, aucune verification n'a lieu -- c'est le comportement
             * d'avant, et jamais celui de la production, ou le composant est
             * toujours la.</p>
             */
            @Autowired(required = false) com.yeyamo_mobile.api.messaging_service.infrastructure.client.SocialBlockClient socialBlocks,
            @Value("${messaging.group.max-members:100}") int groupMax,
            @Value("${messaging.message.max-length:4000}") int messageMax,
            @Value("${messaging.message.max-attachments:10}") int attachmentMax,
            @Value("${messaging.message.edit-window-minutes:15}") int editMinutes) {
        this.socialBlocks = socialBlocks;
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
            /*
             * T2-A 2.2. Un blocage reel ferme AUSSI la messagerie.
             *
             * <p>Avant la resolution de la conversation existante : ouvrir une
             * conversation deja creee avant le blocage reviendrait a la rouvrir
             * malgre lui. La conversation reste LISIBLE -- `get` ne verifie
             * rien -- mais elle ne s'ouvre plus depuis un profil.</p>
             */
            requireNotBlocked(actor, participants.iterator().next());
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

    /**
     * Les comptes bloques dans une conversation (C6c G2).
     *
     * <p>Injecte par mutateur et {@code required = false} : deux constructeurs de
     * cette classe existent deja et plusieurs tests les appellent
     * positionnellement. Absent, le blocage par groupe est simplement inactif --
     * jamais contourne : les trois operations qui en dependent refusent.</p>
     */
    private ConversationBlockRepository blocks;

    @Autowired(required = false)
    public void setBlocks(ConversationBlockRepository value) { this.blocks = value; }

    /**
     * Les messages caches par « Supprimer pour moi » (C6c G4).
     *
     * <p>Injecte par mutateur, comme {@code blocks} : deux constructeurs publics
     * existent et des tests les appellent positionnellement. Absent, « supprimer
     * pour moi » refuse -- jamais ne fait semblant.</p>
     */
    private MessageHiddenForRepository hidden;

    @Autowired(required = false)
    public void setHidden(MessageHiddenForRepository value) { this.hidden = value; }

    /** La fenetre de modification et de suppression pour tous (C6c G4) : 60 secondes. */
    @Value("${messaging.message.edit-window-seconds:60}")
    private int editSeconds = 60;

    /** Trois epingles par conversation (C6c G4). */
    static final int MAX_PINNED_MESSAGES = 3;

    /** Les libelles des messages systeme. {@code {member}} est remplace par le mobile. */
    static final String MEMBER_LEFT = "{member} a quitté le groupe";
    static final String MEMBER_REMOVED = "{member} a été retiré du groupe";
    static final String MEMBER_BLOCKED = "{member} a été bloqué dans ce groupe";
    static final String SEND_POLICY_ADMINS = "Seuls les administrateurs peuvent envoyer des messages";
    static final String SEND_POLICY_ALL = "Tous les membres peuvent envoyer des messages";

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
        // C6c G2. Bloque dans CE groupe : ni retour, ni reajout par un tiers.
        if (blocks != null && blocks.existsByConversationIdAndUserId(id, user)) {
            throw error("MEMBER_BLOCKED_IN_CONVERSATION", "This account is blocked in this conversation");
        }
        // T2-A 2.2. Et un blocage ENTRE COMPTES : on n'ajoute pas dans son groupe
        // quelqu'un avec qui on ne peut pas echanger.
        requireNotBlocked(actor, user);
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

    /**
     * Retire un membre du groupe (C6c G2).
     *
     * <p>Trois refus, tous cotes serveur : il faut etre proprietaire ou
     * administrateur, le proprietaire ne peut etre retire par personne, et on ne
     * se retire pas soi-meme -- pour cela, « Quitter le groupe » existe, et il
     * transfere la propriete au passage. Sans ce dernier refus, un
     * administrateur se retirant lui-meme contournait tout le chemin de depart.</p>
     *
     * <p>Une personne retiree peut etre reinvitee : son appartenance passe a
     * REMOVED, aucun blocage n'est pose.</p>
     */
    public void removeMember(String actor, UUID id, String user, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        requireGroupAdministration(id, actor, user);
        ConversationMemberEntity target = activeMember(id, user);
        if (target.getRole() == MemberRole.OWNER) {
            throw error("OWNER_CANNOT_BE_REMOVED", "Conversation owner cannot be removed");
        }
        target.leave(MemberStatus.REMOVED);
        members.save(target);
        systemMessage(c, user, MEMBER_REMOVED, correlation);
        events.publish("messaging.member.removed", id.toString(), actor, correlation, List.of(user), Map.of("conversationId", id, "userId", user, "actorId", actor), Map.of("conversationId", id, "userId", user));
        log.info("event=MEMBER_REMOVED actorId={} conversationId={} targetId={} correlationId={}", actor, id, user, correlation);
    }

    /**
     * Le droit d'agir sur un AUTRE membre du groupe (C6c G2).
     *
     * <p>Un seul endroit pour les deux actions -- retirer et bloquer -- afin
     * qu'elles ne puissent pas diverger.</p>
     */
    private void requireGroupAdministration(UUID id, String actor, String target) {
        ConversationMemberEntity admin = activeMember(id, actor);
        if (admin.getRole() != MemberRole.OWNER && admin.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
        if (actor.equals(target)) {
            throw error("FORBIDDEN", "Use leave to exit a conversation");
        }
    }

    /**
     * Bloque un compte DANS ce groupe : il en sort et ne peut plus y revenir
     * (C6c G2).
     *
     * <p>Sans rapport avec le blocage entre comptes de user-service : celui-ci ne
     * vaut que pour cette conversation, et l'autre ne vaut pas ici.</p>
     *
     * <p>Rejouable : bloquer deux fois laisse le meme etat et n'ecrit qu'un seul
     * message systeme, parce que le second appel sort avant.</p>
     */
    public void blockMember(String actor, UUID id, String user, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        requireGroupAdministration(id, actor, user);
        ConversationBlockRepository store = requireBlockStore();
        if (c.getOwnerId().equals(user)) {
            throw error("OWNER_CANNOT_BE_REMOVED", "Conversation owner cannot be blocked");
        }
        if (store.existsByConversationIdAndUserId(id, user)) return;
        members.findByConversationIdAndUserId(id, user)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .ifPresent(member -> { member.leave(MemberStatus.REMOVED); members.save(member); });
        store.save(ConversationBlockEntity.of(id, user, actor));
        systemMessage(c, user, MEMBER_BLOCKED, correlation);
        events.publish("messaging.member.blocked", id.toString(), actor, correlation, List.of(user), Map.of("conversationId", id, "userId", user, "actorId", actor), Map.of("conversationId", id, "userId", user));
        log.info("event=MEMBER_BLOCKED actorId={} conversationId={} targetId={} correlationId={}", actor, id, user, correlation);
    }

    /** Leve le blocage. La personne peut etre reinvitee, elle ne revient pas seule. */
    public void unblockMember(String actor, UUID id, String user, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        requireGroupAdministration(id, actor, user);
        ConversationBlockRepository store = requireBlockStore();
        if (!store.existsByConversationIdAndUserId(id, user)) return;
        store.deleteByConversationIdAndUserId(id, user);
        events.publish("messaging.member.unblocked", id.toString(), actor, correlation, List.of(user), Map.of("conversationId", id, "userId", user, "actorId", actor), Map.of("conversationId", id, "userId", user));
        log.info("event=MEMBER_UNBLOCKED actorId={} conversationId={} targetId={} correlationId={}", actor, id, user, correlation);
    }

    /** La liste des comptes bloques, pour la section « Membres bloques ». */
    @Transactional(readOnly = true)
    public List<BlockedMemberView> blockedMembers(String actor, UUID id) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        ConversationMemberEntity admin = activeMember(id, actor);
        if (admin.getRole() != MemberRole.OWNER && admin.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
        return requireBlockStore().findByConversationId(id).stream()
                .map(BlockedMemberView::from)
                .toList();
    }

    /**
     * Le depot des blocages, ou un refus bruyant.
     *
     * <p>Jamais de repli silencieux : sans ce depot, « bloquer » semblerait
     * reussir alors que la personne pourrait revenir.</p>
     */
    private ConversationBlockRepository requireBlockStore() {
        if (blocks == null) throw error("BLOCKS_UNAVAILABLE", "Member blocking is unavailable");
        return blocks;
    }

    /**
     * Quitter une conversation (C6c G1).
     *
     * <p>Avant cette phase, le createur d'un groupe ne pouvait PAS partir :
     * {@code OWNER_CANNOT_LEAVE} lui demandait de transferer la propriete, et
     * aucun endpoint ne permettait de le faire. Le transfert est donc automatique
     * et fait ici : au plus ancien administrateur, sinon au plus ancien membre.
     * Quand il ne reste plus personne, le groupe est archive -- rien n'est
     * supprime, mais plus aucune appartenance active ne donne acces a ses
     * messages.</p>
     *
     * <p>Le message systeme part AVANT le transfert et apres le depart : ses
     * destinataires sont donc exactement les membres restants, ce que « chez les
     * autres » demande.</p>
     */
    public void leave(String actor, UUID id, String correlation) {
        ConversationEntity c = conversation(id);
        ConversationMemberEntity member = activeMember(id, actor);
        boolean wasOwner = member.getRole() == MemberRole.OWNER;
        member.leave(MemberStatus.LEFT);
        members.save(member);
        if (c.getType() == ConversationType.GROUP) {
            systemMessage(c, actor, MEMBER_LEFT, correlation);
            handOverOrArchive(c, actor, wasOwner, correlation);
        }
        events.publish("messaging.member.left", id.toString(), actor, correlation, recipientIds(id, actor), Map.of("conversationId", id, "userId", actor), Map.of("conversationId", id, "userId", actor));
        log.info("event=MEMBER_LEFT actorId={} conversationId={} wasOwner={} correlationId={}", actor, id, wasOwner, correlation);
    }

    /**
     * Ce qu'il advient du groupe apres un depart : un nouveau proprietaire, ou
     * l'archivage.
     *
     * <p>L'ordre de succession est l'anciennete : le plus ancien administrateur
     * d'abord, parce qu'il a deja le droit d'administrer, et a defaut le plus
     * ancien membre. Jamais un tirage au sort, pour que le resultat soit le meme
     * quel que soit l'ordre de lecture de la base.</p>
     */
    private void handOverOrArchive(ConversationEntity c, String leaver, boolean wasOwner, String correlation) {
        List<ConversationMemberEntity> remaining = members.findByConversationId(c.getId()).stream()
                .filter(m -> m.getStatus() == MemberStatus.ACTIVE)
                .filter(m -> !m.getUserId().equals(leaver))
                .sorted(Comparator.comparing(ConversationMemberEntity::getJoinedAt)
                        .thenComparing(ConversationMemberEntity::getUserId))
                .toList();
        if (remaining.isEmpty()) {
            c.archive();
            conversations.save(c);
            log.info("event=CONVERSATION_ARCHIVED conversationId={} reason=NO_ACTIVE_MEMBER correlationId={}", c.getId(), correlation);
            return;
        }
        if (!wasOwner) return;
        ConversationMemberEntity heir = remaining.stream()
                .filter(m -> m.getRole() == MemberRole.ADMIN)
                .findFirst()
                .orElse(remaining.get(0));
        heir.promote(MemberRole.OWNER);
        members.save(heir);
        c.transferOwnership(heir.getUserId());
        conversations.save(c);
        events.publish("messaging.owner.transferred", c.getId().toString(), leaver, correlation,
                recipientIds(c.getId(), leaver),
                Map.of("conversationId", c.getId(), "userId", heir.getUserId(), "previousOwnerId", leaver),
                Map.of("conversationId", c.getId(), "userId", heir.getUserId()));
        log.info("event=CONVERSATION_OWNER_TRANSFERRED conversationId={} from={} to={} correlationId={}", c.getId(), leaver, heir.getUserId(), correlation);
    }

    /**
     * Ecrit un message systeme dans la conversation (C6c G1 et G2).
     *
     * <p>Le corps porte le jeton {@code {member}} et non un nom : messaging-service
     * ne connait que des identifiants d'authentification, les noms d'affichage
     * vivant dans social-service. Le mobile remplace le jeton par le nom qu'il a
     * deja resolu pour la liste des membres, et retombe sur « Un membre » sinon.
     * Le concerne est porte par {@code senderId}, comme pour tout message.</p>
     */
    private void systemMessage(ConversationEntity c, String subject, String template, String correlation) {
        MessageEntity saved = messages.save(MessageEntity.create(c.getId(), subject,
                "system-" + UUID.randomUUID(), MessageType.SYSTEM, template, List.of(), null));
        c.message(saved.getId(), preview(saved), saved.getSentAt());
        conversations.save(c);
        MessageView view = MessageView.from(saved);
        events.publish("messaging.message.sent", c.getId().toString(), subject, correlation,
                recipientIds(c.getId(), subject), messagePayload(view), view);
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
        /*
         * C6c G3. Le controle de la restriction vient APRES le rejeu et AVANT
         * toute ecriture : un message deja ecrit reste rendu tel quel, meme si le
         * groupe a ete restreint entre-temps -- le resultat voulu est deja
         * atteint -- et aucun message nouveau ne s'ecrit sans le droit d'ecrire.
         */
        requireSendAllowed(id, actor);
        requireNotBlockedInDirect(id, actor);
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
        /*
         * C6c G4. « Supprimer pour moi » : ces messages ne sont pas servis A CETTE
         * personne, et restent intacts pour les autres. Le filtre est applique
         * apres la requete : la fenetre de pagination garde sa taille, et le
         * curseur reste celui du serveur -- deux lecteurs d'une meme conversation
         * tournent donc les pages de la meme facon.
         */
        Set<UUID> hiddenIds = hidden == null || slice.getContent().isEmpty()
                ? Set.of()
                : Set.copyOf(hidden.hiddenAmong(actor, slice.getContent().stream().map(MessageEntity::getId).toList()));
        List<MessageView> items = slice.getContent().stream()
                .filter(message -> !hiddenIds.contains(message.getId()))
                .map(message -> MessageView.from(message, ReplyPreview.from(replyTargets.get(message.getReplyToMessageId())))).toList();
        // Le curseur vient de la TRANCHE et non des elements visibles : sinon, une
        // page entierement cachee rendrait un curseur nul et arreterait la
        // pagination avant la fin de l'historique.
        List<MessageEntity> page = slice.getContent();
        Instant next = page.isEmpty() ? null : page.get(page.size() - 1).getSentAt();
        UUID nextId = page.isEmpty() ? null : page.get(page.size() - 1).getId();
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
        requireWithinWindow(stored, "EDIT_WINDOW_EXPIRED", "Message edit window expired");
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
        requireWithinWindow(stored, "DELETE_WINDOW_EXPIRED", "Message delete window expired");
        stored.delete();
        messages.save(stored);
        events.publish("messaging.message.deleted", stored.getConversationId().toString(), actor, correlation, recipientIds(stored.getConversationId(), actor), Map.of("conversationId", stored.getConversationId(), "messageId", messageId, "senderId", actor), MessageView.from(stored));
    }

    /**
     * Retire la conversation de SA liste (C6 0.1).
     *
     * <p>Pour soi seul : rien n'est supprime, les autres membres ne voient rien,
     * et la conversation revient des qu'un message posterieur arrive. C'est la
     * difference avec « Quitter le groupe », qui met fin a l'appartenance.</p>
     *
     * <p>Rejouable : effacer deux fois ne fait que repousser le repere.</p>
     */
    public void clearForMe(String actor, UUID id, String correlation) {
        ConversationMemberEntity member = members.findByConversationIdAndUserId(id, actor)
                .orElseThrow(() -> error("FORBIDDEN", "Not a member of this conversation"));
        member.clear();
        members.save(member);
        log.info("event=CONVERSATION_CLEARED_FOR_SELF actorId={} conversationId={} correlationId={}", actor, id, correlation);
    }

    // ---- C6c G3 et G4 : restriction d'envoi, epingles, transfert ----------

    /**
     * Qui peut ecrire ici (C6c G3).
     *
     * <p>La regle est appliquee par le serveur, a l'ecriture, et pas seulement
     * refletee par l'interface. Il n'y a qu'un chemin d'ecriture :
     * {@code POST /conversations/{id}/messages}. Le WebSocket de ce service est
     * en LECTURE seule -- aucun {@code @MessageMapping} n'existe, le courtier ne
     * sert que {@code /queue} -- donc il n'offre aucun contournement.</p>
     */
    /**
     * Refuse l'echange quand un blocage entre comptes s'applique (T2-A 2.2).
     *
     * <p>Sans effet quand le client n'est pas configure : les tests unitaires et
     * les montages autonomes construisent ce service sans client HTTP. En
     * production il est toujours present.</p>
     */
    private void requireNotBlocked(String oneUserId, String otherUserId) {
        if (socialBlocks == null) return;
        socialBlocks.requireNotBlocked(oneUserId, otherUserId);
    }

    /**
     * Le meme refus, applique a l'autre participant d'une conversation DIRECTE
     * (T2-A 2.2).
     *
     * <p>Seules les conversations directes sont concernees : on ne bloque pas un
     * groupe, et verifier chacun de ses cent membres a chaque message ferait de
     * l'envoi une requete a cent allers-retours. Un membre bloque dans un groupe
     * releve de {@code MEMBER_BLOCKED_IN_CONVERSATION}, qui est une autre
     * regle.</p>
     *
     * <p>Appele APRES {@code requireSendAllowed} et APRES le rejeu
     * d'idempotence : un message deja ecrit reste rendu tel quel, et aucun
     * message nouveau ne part vers un compte bloque.</p>
     */
    private void requireNotBlockedInDirect(UUID id, String actor) {
        if (socialBlocks == null) return;
        ConversationEntity c = conversation(id);
        if (c.getType() != ConversationType.DIRECT) return;
        members.findByConversationId(id).stream()
                .filter(member -> !member.getUserId().equals(actor))
                .map(ConversationMemberEntity::getUserId)
                .findFirst()
                .ifPresent(other -> socialBlocks.requireNotBlocked(actor, other));
    }

    private ConversationMemberEntity requireSendAllowed(UUID id, String actor) {
        ConversationMemberEntity member = activeMember(id, actor);
        ConversationEntity c = conversation(id);
        if (c.getType() == ConversationType.GROUP
                && c.getSendPolicy() == SendPolicy.ADMINS_ONLY
                && member.getRole() != MemberRole.OWNER
                && member.getRole() != MemberRole.ADMIN) {
            throw error("SEND_RESTRICTED", "Only administrators can send messages in this conversation");
        }
        return member;
    }

    /**
     * Change qui peut ecrire (C6c G3). Createur et administrateurs seulement.
     *
     * <p>Un message systeme marque chaque changement : la restriction se voit
     * dans le fil de la conversation, pas seulement dans un reglage.</p>
     */
    public ConversationView setSendPolicy(String actor, UUID id, SendPolicy policy, String correlation) {
        ConversationEntity c = conversation(id);
        ensureGroup(c);
        ConversationMemberEntity admin = activeMember(id, actor);
        if (admin.getRole() != MemberRole.OWNER && admin.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
        SendPolicy next = policy == null ? SendPolicy.ALL_MEMBERS : policy;
        if (c.getSendPolicy() == next) return ConversationView.from(c, members.findByConversationId(id));
        c.sendPolicy(next);
        conversations.save(c);
        systemMessage(c, actor, next == SendPolicy.ADMINS_ONLY ? SEND_POLICY_ADMINS : SEND_POLICY_ALL, correlation);
        events.publish("messaging.conversation.send_policy_changed", id.toString(), actor, correlation,
                recipientIds(id, actor),
                Map.of("conversationId", id, "sendPolicy", next.name(), "actorId", actor),
                Map.of("conversationId", id, "sendPolicy", next.name()));
        log.info("event=SEND_POLICY_CHANGED actorId={} conversationId={} policy={} correlationId={}", actor, id, next, correlation);
        return ConversationView.from(c, members.findByConversationId(id));
    }

    /**
     * La fenetre de soixante secondes, mesuree par l'horloge du SERVEUR (C6c G4).
     *
     * <p>A partir de {@code sentAt}, jamais d'une date envoyee par le client :
     * l'horloge d'un telephone peut etre fausse de plusieurs minutes, et c'est
     * exactement ce que cette regle ne doit pas suivre.</p>
     */
    private void requireWithinWindow(MessageEntity message, String code, String reason) {
        if (message.getSentAt().plusSeconds(editSeconds).isBefore(Instant.now())) {
            throw error(code, reason);
        }
    }

    /**
     * Supprime un message POUR SOI (C6c G4).
     *
     * <p>Toujours disponible, sans delai et sans condition d'auteur : rien n'est
     * retire aux autres, le message reste intact. C'est l'inverse de
     * {@code delete}, qui efface le contenu pour tout le monde.</p>
     */
    public void hideForMe(String actor, UUID messageId, String correlation) {
        MessageEntity stored = message(messageId);
        activeMember(stored.getConversationId(), actor);
        if (hidden == null) throw error("HIDE_UNAVAILABLE", "Hiding a message is unavailable");
        if (hidden.existsByMessageIdAndUserId(messageId, actor)) return;
        hidden.save(MessageHiddenForEntity.of(messageId, actor));
        log.info("event=MESSAGE_HIDDEN_FOR_SELF actorId={} messageId={} correlationId={}", actor, messageId, correlation);
    }

    /**
     * Epingle un message (C6c G4).
     *
     * <p>Dans un groupe : le createur et les administrateurs. Dans une
     * conversation directe : les deux personnes -- il n'y a pas
     * d'administrateur, et la conversation leur appartient autant.</p>
     *
     * <p>Trois au plus. La quatrieme est refusee par {@code PIN_LIMIT_REACHED},
     * sauf si l'appelant demande explicitement le remplacement du plus ancien :
     * la confirmation appartient a l'interface, la decision au serveur.</p>
     */
    public MessageView pin(String actor, UUID messageId, boolean replaceOldest, String correlation) {
        MessageEntity stored = message(messageId);
        UUID id = stored.getConversationId();
        requirePinRights(id, actor);
        if (stored.getPinnedAt() != null) return MessageView.from(stored);
        List<MessageEntity> pinned = messages.findPinned(id);
        if (pinned.size() >= MAX_PINNED_MESSAGES) {
            if (!replaceOldest) {
                throw error("PIN_LIMIT_REACHED", "Vous pouvez épingler 3 messages au maximum.");
            }
            MessageEntity oldest = pinned.get(pinned.size() - 1);
            oldest.unpin();
            messages.save(oldest);
            events.publish("messaging.message.unpinned", id.toString(), actor, correlation, recipientIds(id, actor),
                    Map.of("conversationId", id, "messageId", oldest.getId()),
                    Map.of("conversationId", id, "messageId", oldest.getId()));
        }
        stored.pin(actor);
        messages.save(stored);
        MessageView view = MessageView.from(stored);
        events.publish("messaging.message.pinned", id.toString(), actor, correlation, recipientIds(id, actor),
                messagePayload(view), view);
        log.info("event=MESSAGE_PINNED actorId={} conversationId={} messageId={} correlationId={}", actor, id, messageId, correlation);
        return view;
    }

    /** Retire l'epingle. Rejouable : un message non epingle est rendu tel quel. */
    public MessageView unpin(String actor, UUID messageId, String correlation) {
        MessageEntity stored = message(messageId);
        UUID id = stored.getConversationId();
        requirePinRights(id, actor);
        if (stored.getPinnedAt() == null) return MessageView.from(stored);
        stored.unpin();
        messages.save(stored);
        MessageView view = MessageView.from(stored);
        events.publish("messaging.message.unpinned", id.toString(), actor, correlation, recipientIds(id, actor),
                Map.of("conversationId", id, "messageId", messageId),
                Map.of("conversationId", id, "messageId", messageId));
        return view;
    }

    /** Les messages epingles, pour le bandeau en haut de la conversation. */
    @Transactional(readOnly = true)
    public List<MessageView> pinnedMessages(String actor, UUID id) {
        activeMember(id, actor);
        return messages.findPinned(id).stream().map(MessageView::from).toList();
    }

    private void requirePinRights(UUID id, String actor) {
        ConversationEntity c = conversation(id);
        ConversationMemberEntity member = activeMember(id, actor);
        if (c.getType() == ConversationType.GROUP
                && member.getRole() != MemberRole.OWNER
                && member.getRole() != MemberRole.ADMIN) {
            throw error("FORBIDDEN", "Administrator role required");
        }
    }

    /**
     * Transfere un message vers une ou plusieurs conversations (C6c G4).
     *
     * <p>Le texte et les MEMES identifiants de media sont recopies : aucun
     * fichier n'est renvoye. La copie porte {@code forwardedFromMessageId}, d'ou
     * la mention « Transfere ».</p>
     *
     * <p>Chaque destination est verifiee : il faut y etre membre actif et avoir
     * le droit d'y ecrire. Une destination restreinte refuse avec
     * {@code SEND_RESTRICTED}, comme un envoi ordinaire -- rien n'est transfere
     * nulle part dans ce cas, la transaction etant commune.</p>
     */
    public List<MessageView> forward(String actor, UUID messageId, List<UUID> targets, String correlation) {
        MessageEntity source = message(messageId);
        activeMember(source.getConversationId(), actor);
        if (source.getDeletedAt() != null) {
            throw error("MESSAGE_DELETED", "A deleted message cannot be forwarded");
        }
        if (targets == null || targets.isEmpty()) {
            throw error("INVALID_TARGETS", "At least one destination is required");
        }
        List<MessageView> created = new ArrayList<>();
        for (UUID target : targets.stream().filter(Objects::nonNull).distinct().toList()) {
            requireSendAllowed(target, actor);
            MessageEntity copy = messages.save(MessageEntity.create(target, actor,
                    "forward-" + UUID.randomUUID(), source.getMessageType(), source.getBody(),
                    List.copyOf(source.getAttachmentIds() == null ? List.of() : source.getAttachmentIds()), null));
            copy.forwardedFrom(source.getId());
            messages.save(copy);
            ConversationEntity targetConversation = conversation(target);
            targetConversation.message(copy.getId(), preview(copy), copy.getSentAt());
            conversations.save(targetConversation);
            MessageView view = MessageView.from(copy);
            created.add(view);
            events.publish("messaging.message.sent", target.toString(), actor, correlation,
                    recipientIds(target, actor), messagePayload(view), view);
        }
        log.info("event=MESSAGE_FORWARDED actorId={} messageId={} targets={} correlationId={}", actor, messageId, created.size(), correlation);
        return created;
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

    /**
     * La charge utile de {@code messaging.message.sent}.
     *
     * <p>CP 8.3 : {@code conversationType} et {@code conversationTitle} sont
     * AJOUTES. notification-service doit pouvoir ecrire « Daryl a ecrit dans
     * &lt;nom du groupe&gt; », et rien dans l'evenement ne disait jusqu'ici s'il
     * s'agissait d'un groupe, ni comment il s'appelle. Le porter dans
     * l'evenement evite un appel de plus a chaque message -- c'est la source qui
     * sait, au moment ou elle sait.</p>
     *
     * <p>Le titre n'est renseigne que pour un GROUPE : une conversation a deux
     * n'en a pas, et son nom est celui de l'autre personne, que le destinataire
     * connait deja.</p>
     */
    private Map<String, Object> messagePayload(MessageView m) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("conversationId", m.conversationId());
        p.put("messageId", m.id());
        p.put("senderId", m.senderId());
        p.put("messageType", m.type());
        p.put("bodyPreview", m.body() == null ? "" : m.body().substring(0, Math.min(120, m.body().length())));
        p.put("attachmentIds", m.attachmentIds());
        p.put("sentAt", m.sentAt());
        conversations.findById(m.conversationId()).ifPresent(conversation -> {
            p.put("conversationType", conversation.getType().name());
            if (conversation.getType() == ConversationType.GROUP && conversation.getTitle() != null) {
                p.put("conversationTitle", conversation.getTitle());
            }
        });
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
