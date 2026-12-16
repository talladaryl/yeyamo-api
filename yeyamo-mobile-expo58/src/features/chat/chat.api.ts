import { apiDelete, apiGet, apiPatch, apiPost, apiPut, type YeyamoApiRequestConfig } from '@/services/api/client';
import { createIdempotencyKey, fallbackUser, mediaContentUrl, toPaginatedResponse } from '@/services/api/contracts';
import type { EntityId, PaginatedResponse, UserSummary } from '@/types/api.types';
import { socialApi, type ContentAuthorIdentity } from '@/features/social/social.api';
import { traceMessageRuntime } from '@/features/social/social.runtime-trace';
import type { BlockedGroupMember, ChatMessage, Conversation, MessageReply, SendMessagePayload } from './types';

interface BackendConversation {
  id: string;
  type: 'DIRECT' | 'GROUP';
  title: string | null;
  updatedAt: string;
  lastMessagePreview: string | null;
  lastMessageAt: string | null;
  memberIds?: string[];
  unreadCount?: number;
  /** Active members counted server-side; not the length of a possibly partial list. */
  memberCount?: number;
}

interface BackendConversationView extends BackendConversation {
  members?: { userId: string }[];
}

type BackendConversationPayload = BackendConversation & {
  members?: { userId: string; role?: 'OWNER' | 'ADMIN' | 'MEMBER' }[];
  ownerId?: string | null;
  /** C6c G3 : ajout de champ, absent d'un serveur antérieur. */
  sendPolicy?: 'ALL_MEMBERS' | 'ADMINS_ONLY';
};

interface BackendReplyPreview {
  id: string;
  senderId: string;
  body: string | null;
  type: 'TEXT' | 'MEDIA' | 'MIXED' | 'SYSTEM';
  sentAt: string;
  deleted: boolean;
}

export interface BackendMessage {
  id: string;
  conversationId: string;
  senderId: string;
  type: 'TEXT' | 'MEDIA' | 'MIXED' | 'SYSTEM';
  body: string | null;
  attachmentIds: string[];
  replyToMessageId?: string | null;
  replyTo?: BackendReplyPreview | null;
  sentAt: string;
  deletedAt: string | null;
  /** C6c G4 : ajouts de champs de messaging-service, jamais obligatoires. */
  editedAt?: string | null;
  pinnedAt?: string | null;
  pinnedBy?: string | null;
  forwardedFromMessageId?: string | null;
}

interface BackendMessageSlice {
  items: BackendMessage[];
  nextBefore: string | null;
  nextBeforeId: string | null;
  hasNext: boolean;
}

type IdentityByAuthId = Map<string, ContentAuthorIdentity>;

function messagingRequestConfig(correlationId: string, stage: string): YeyamoApiRequestConfig {
  return {
    headers: { 'X-Correlation-ID': correlationId },
    yeyamoTrace: { flow: 'messaging', stage },
  };
}

function messageType(type: BackendMessage['type']): ChatMessage['type'] {
  return type === 'TEXT' || type === 'SYSTEM' ? 'text' : 'file';
}

function userForAuthId(authUserId: string, identities: IdentityByAuthId): UserSummary {
  const identity = identities.get(authUserId);
  if (!identity) return { ...fallbackUser(authUserId, 'Compte indisponible'), account_state: 'UNAVAILABLE' };
  const state = identity.accountState ?? 'ACTIVE';
  return {
    ...fallbackUser(identity.authUserId, identity.displayName),
    profile_id: identity.profileId,
    // Un compte supprime garde ses messages -- ils appartiennent a la
    // conversation des autres -- mais n'a plus de photo ni de profil (X5).
    avatar_url: state === 'DELETED' ? null : identity.avatarUrl,
    account_state: state,
    // C5 K2. Le badge suit le nom, y compris dans une conversation.
    certified: state === 'ACTIVE' && identity.certified === true,
  };
}

function memberIds(conversation: BackendConversationPayload): string[] {
  return conversation.memberIds ?? conversation.members?.map((member) => member.userId) ?? [];
}

function mapReply(reply: BackendReplyPreview | null | undefined, identities: IdentityByAuthId): MessageReply | null {
  if (!reply) return null;
  return {
    id: reply.id,
    sender: userForAuthId(reply.senderId, identities),
    body: reply.deleted ? 'Message supprimé' : reply.body ?? '',
    type: messageType(reply.type),
    created_at: reply.sentAt,
    deleted: reply.deleted,
  };
}

/**
 * Le nom dans un message système (C6c G1).
 *
 * <p>messaging-service ne connaît que des identifiants d'authentification : les
 * noms d'affichage vivent dans social-service. Ses messages système portent donc
 * le jeton `{member}`, et le concerné est l'expéditeur du message. Le nom est
 * remplacé ici, où les identités sont déjà résolues ; faute de nom, « Un
 * membre » — jamais le jeton brut, jamais un identifiant technique.</p>
 */
function fillSystemMessage(body: string, sender: UserSummary): string {
  if (!body.includes('{member}')) return body;
  // Le nom n'est utilisé que si le compte est VRAIMENT résolu : sinon
  // `userForAuthId` rend « Compte indisponible » ou « Compte supprimé », et
  // « Compte indisponible a quitté le groupe » ne veut rien dire.
  const state = sender.account_state ?? 'ACTIVE';
  const name = state === 'ACTIVE' ? sender.display_name?.trim() : null;
  return body.replace('{member}', name ? name : 'Un membre');
}

export function mapBackendMessage(message: BackendMessage, identities: IdentityByAuthId = new Map()): ChatMessage {
  const sender = userForAuthId(message.senderId, identities);
  return {
    id: message.id,
    conversation_id: message.conversationId,
    sender,
    body: message.deletedAt
      ? 'Message supprimé'
      : message.type === 'SYSTEM'
        ? fillSystemMessage(message.body ?? '', sender)
        : message.body ?? '',
    message_type: message.type === 'SYSTEM' ? 'system' : 'text',
    type: messageType(message.type),
    media_url: null,
    attachments: message.attachmentIds.map((id) => ({
      id,
      type: 'file',
      name: `Pièce jointe ${id}`,
      url: mediaContentUrl(id),
      size: 0,
    })),
    reply_to: mapReply(message.replyTo, identities),
    read_at: null,
    created_at: message.sentAt,
    // C6c G4 : épingle, transfert, correction et suppression pour tous.
    pinned_at: message.pinnedAt ?? null,
    forwarded_from_message_id: message.forwardedFromMessageId ?? null,
    edited_at: message.editedAt ?? null,
    deleted: Boolean(message.deletedAt),
  };
}

function mapConversation(
  conversation: BackendConversationPayload,
  viewerAuthUserId: string,
  identities: IdentityByAuthId,
): Conversation {
  const activeMemberIds = memberIds(conversation);
  const peerAuthUserId = activeMemberIds.find((memberId) => memberId !== viewerAuthUserId);
  const participants = activeMemberIds
    .filter((memberId) => memberId !== viewerAuthUserId)
    .map((memberId) => userForAuthId(memberId, identities));
  // Kept in the order the server sent: OWNER first, then by arrival.
  const allMembers = activeMemberIds.map((memberId) => userForAuthId(memberId, identities));
  const participant = conversation.type === 'DIRECT'
    ? userForAuthId(peerAuthUserId ?? 'unavailable', identities)
    : null;
  const lastMessage: ChatMessage | null = conversation.lastMessageAt
    ? {
        id: `${conversation.id}-last`,
        conversation_id: conversation.id,
        sender: fallbackUser('system', 'Yeyamo'),
        body: conversation.lastMessagePreview ?? '',
        message_type: 'text',
        type: 'text',
        media_url: null,
        attachments: [],
        read_at: null,
        created_at: conversation.lastMessageAt,
      }
    : null;
  return {
    id: conversation.id,
    type: conversation.type === 'GROUP' ? 'group' : 'user',
    is_pinned: false,
    participant,
    participants,
    group_name: conversation.title ?? undefined,
    last_message: lastMessage,
    unread_count: conversation.unreadCount ?? 0,
    updated_at: conversation.updatedAt,
    // The server counts every active member. `participants` excludes the
    // viewer, so its length is always one short for a group.
    member_count: conversation.memberCount,
    owner_id: conversation.ownerId ?? undefined,
    // C6c G3. Absent vaut « tous les membres » : un serveur antérieur à cette
    // phase ne restreint rien, et l'interface ne doit rien inventer.
    send_policy: conversation.sendPolicy ?? 'ALL_MEMBERS',
    member_roles: conversation.members
      ? Object.fromEntries(conversation.members.map((member) => [member.userId, member.role ?? 'MEMBER']))
      : undefined,
    members: allMembers,
  };
}

async function resolveIdentities(authUserIds: string[], context: string): Promise<IdentityByAuthId> {
  const requested = [...new Set(authUserIds.filter(Boolean))];
  if (!requested.length) return new Map();
  traceMessageRuntime('MESSAGE_PARTICIPANTS_REQUEST', { context, requestedCount: requested.length });
  try {
    const identities = await socialApi.resolveMessagingIdentities(requested);
    const byAuthId = new Map(identities.map((identity) => [identity.authUserId, identity]));
    traceMessageRuntime('MESSAGE_PARTICIPANTS_RESOLVED', {
      context,
      requestedCount: requested.length,
      resolvedCount: byAuthId.size,
      unresolvedCount: requested.length - byAuthId.size,
    });
    if (requested.length > byAuthId.size) {
      traceMessageRuntime('MESSAGE_PARTICIPANT_UNRESOLVED', {
        context,
        unresolvedCount: requested.length - byAuthId.size,
      });
    }
    return byAuthId;
  } catch {
    // A social profile lookup must not make already-authorized messaging unavailable.
    traceMessageRuntime('MESSAGE_PARTICIPANTS_ERROR', { context, requestedCount: requested.length });
    return new Map();
  }
}

export const chatApi = {
  getConversations: async (viewerAuthUserId: string): Promise<PaginatedResponse<Conversation>> => {
    traceMessageRuntime('MESSAGE_INBOX_REQUEST', { viewerId: viewerAuthUserId });
    const conversations = await apiGet<BackendConversation[]>('/messaging/conversations');
    const identities = await resolveIdentities(
      conversations.flatMap((conversation) => memberIds(conversation).filter((memberId) => memberId !== viewerAuthUserId)),
      'inbox',
    );
    const mapped = conversations.map((conversation) => mapConversation(conversation, viewerAuthUserId, identities));
    traceMessageRuntime('MESSAGE_INBOX_RESPONSE', { viewerId: viewerAuthUserId, conversationCount: mapped.length });
    return toPaginatedResponse(mapped, 0, Math.max(1, mapped.length));
  },

  getMessages: async (
    conversationId: EntityId,
    before?: string,
  ): Promise<PaginatedResponse<ChatMessage>> => {
    const query = new URLSearchParams({ limit: '50' });
    if (before) {
      const [beforeTimestamp, beforeId] = before.split('|', 2);
      query.set('before', beforeTimestamp);
      if (beforeId) query.set('beforeId', beforeId);
    }
    traceMessageRuntime('MESSAGE_HISTORY_REQUEST', { conversationId: String(conversationId), hasCursor: Boolean(before) });
    const response = await apiGet<BackendMessageSlice>(
      `/messaging/conversations/${conversationId}/messages?${query}`,
    );
    const identities = await resolveIdentities(
      response.items.flatMap((message) => [message.senderId, message.replyTo?.senderId ?? '']),
      'history',
    );
    const result = toPaginatedResponse(
      response.items.map((message) => mapBackendMessage(message, identities)),
      0,
      50,
      response.hasNext,
    );
    result.links.next = response.nextBefore
      ? `${response.nextBefore}${response.nextBeforeId ? `|${response.nextBeforeId}` : ''}`
      : null;
    traceMessageRuntime('MESSAGE_HISTORY_RESPONSE', {
      conversationId: String(conversationId),
      messageCount: result.data.length,
      hasNext: response.hasNext,
    });
    return result;
  },

  getOutingGroup: async (outingId: EntityId, viewerAuthUserId: string): Promise<{ data: Conversation }> => {
    const correlationId = createIdempotencyKey();
    traceMessageRuntime('OUTING_GROUP_RESOLVE_REQUEST', { outingId: String(outingId), viewerAuthUserId, correlationId });
    const conversation = await apiGet<BackendConversationView>(
      `/messaging/outings/${encodeURIComponent(String(outingId))}/group`,
      messagingRequestConfig(correlationId, 'OUTING_GROUP_RESOLVE'),
    );
    const identities = await resolveIdentities(memberIds(conversation), 'outing-group');
    const mapped = mapConversation(conversation, viewerAuthUserId, identities);
    traceMessageRuntime('OUTING_GROUP_RESOLVE_RESPONSE', { outingId: String(outingId), conversationId: String(mapped.id), correlationId });
    return { data: mapped };
  },

  sendMessage: async (payload: SendMessagePayload): Promise<{ data: ChatMessage }> => {
    const correlationId = createIdempotencyKey();
    // The caller may retain this key while retrying an ambiguous network
    // response, allowing the backend idempotency table to return the first send.
    const clientMessageId = payload.client_message_id ?? createIdempotencyKey();
    traceMessageRuntime('MESSAGE_SEND_REQUEST', {
      conversationId: String(payload.conversation_id),
      hasReply: Boolean(payload.reply_to_message_id),
      type: payload.type ?? 'text',
      correlationId,
    });
    const message = await apiPost<BackendMessage>(
      `/messaging/conversations/${payload.conversation_id}/messages`,
      {
        clientMessageId,
        type: (payload.type ?? 'text') === 'text' ? 'TEXT' : 'MEDIA',
        body: payload.body,
        attachmentIds: [],
        replyToMessageId: payload.reply_to_message_id ?? null,
      },
      messagingRequestConfig(correlationId, 'MESSAGE_SEND'),
    );
    traceMessageRuntime('MESSAGE_SEND_RESPONSE', {
      conversationId: String(payload.conversation_id),
      messageId: message.id,
      hasReply: Boolean(message.replyToMessageId),
      correlationId,
    });
    return { data: mapBackendMessage(message) };
  },

  markRead: async (conversationId: EntityId, messageId: EntityId): Promise<void> => {
    traceMessageRuntime('MESSAGE_MARK_READ_REQUEST', { conversationId: String(conversationId), messageId: String(messageId) });
    await apiPost<void>(`/messaging/conversations/${conversationId}/read/${messageId}`);
    traceMessageRuntime('MESSAGE_MARK_READ_RESPONSE', { conversationId: String(conversationId), messageId: String(messageId) });
  },

  createConversation: async (recipientAuthUserId: string, viewerAuthUserId: string): Promise<{ data: Conversation }> => {
    traceMessageRuntime('MESSAGE_DIRECT_RESOLVE_REQUEST', { recipientAuthUserId });
    const conversation = await apiPost<BackendConversationView>(
      '/messaging/conversations',
      { type: 'DIRECT', title: null, participantIds: [recipientAuthUserId] },
    );
    const identities = await resolveIdentities([recipientAuthUserId], 'direct-create');
    const mapped = mapConversation(conversation, viewerAuthUserId, identities);
    traceMessageRuntime('MESSAGE_DIRECT_RESOLVE_RESPONSE', { conversationId: String(mapped.id), recipientAuthUserId });
    return { data: mapped };
  },

  /**
   * Quitter une conversation (C6c G1).
   *
   * <p>L'endpoint existait depuis le début (`POST /conversations/{id}/leave`) ;
   * c'est le mobile qui ne l'appelait jamais. Le serveur transfère la propriété
   * d'un groupe quand son créateur part, et archive le groupe quand il ne reste
   * plus personne.</p>
   */
  leaveConversation: async (conversationId: EntityId): Promise<void> => {
    const correlationId = createIdempotencyKey();
    traceMessageRuntime('CONVERSATION_LEAVE_REQUEST', { conversationId: String(conversationId), correlationId });
    await apiPost<void>(
      `/messaging/conversations/${conversationId}/leave`,
      undefined,
      messagingRequestConfig(correlationId, 'CONVERSATION_LEAVE'),
    );
    traceMessageRuntime('CONVERSATION_LEAVE_RESPONSE', { conversationId: String(conversationId), correlationId });
  },

  /** Retire un membre du groupe. Réinvitation possible (C6c G2). */
  removeMember: async (conversationId: EntityId, userAuthId: string): Promise<void> => {
    await apiDelete<void>(`/messaging/conversations/${conversationId}/members/${encodeURIComponent(userAuthId)}`);
  },

  /** Bloque un compte DANS ce groupe : il en sort et ne peut plus y revenir (C6c G2). */
  blockMember: async (conversationId: EntityId, userAuthId: string): Promise<void> => {
    await apiPut<void>(`/messaging/conversations/${conversationId}/members/${encodeURIComponent(userAuthId)}/block`);
  },

  unblockMember: async (conversationId: EntityId, userAuthId: string): Promise<void> => {
    await apiDelete<void>(`/messaging/conversations/${conversationId}/members/${encodeURIComponent(userAuthId)}/block`);
  },

  /** Les comptes bloqués dans ce groupe, avec leur identité résolue (C6c G2). */
  blockedMembers: async (conversationId: EntityId): Promise<BlockedGroupMember[]> => {
    const rows = await apiGet<{ userId: string; blockedBy: string; blockedAt: string }[]>(
      `/messaging/conversations/${conversationId}/blocks`,
    );
    if (!rows.length) return [];
    const identities = await resolveIdentities(rows.map((row) => row.userId), 'group-blocks');
    return rows.map((row) => ({
      auth_user_id: row.userId,
      blocked_at: row.blockedAt,
      user: userForAuthId(row.userId, identities),
    }));
  },

  /**
   * Retire la conversation de SA liste (C6 0.1).
   *
   * <p>Pour soi seul : les autres membres ne voient rien, et la conversation
   * revient dès qu'un nouveau message arrive. Quitter un groupe est une autre
   * action, que l'écran enchaîne derrière celle-ci sous « Quitter et
   * supprimer ».</p>
   */
  clearConversation: async (conversationId: EntityId): Promise<void> => {
    const correlationId = createIdempotencyKey();
    traceMessageRuntime('CONVERSATION_CLEAR_REQUEST', { conversationId: String(conversationId), correlationId });
    await apiPost<void>(
      `/messaging/conversations/${conversationId}/clear`,
      undefined,
      messagingRequestConfig(correlationId, 'CONVERSATION_CLEAR'),
    );
    traceMessageRuntime('CONVERSATION_CLEAR_RESPONSE', { conversationId: String(conversationId), correlationId });
  },

  /** Qui peut écrire dans ce groupe (C6c G3). Créateur et administrateurs. */
  setSendPolicy: async (conversationId: EntityId, policy: 'ALL_MEMBERS' | 'ADMINS_ONLY'): Promise<void> => {
    await apiPatch<unknown>(`/messaging/conversations/${conversationId}/send-policy`, { policy });
  },

  /** Les messages épinglés, pour le bandeau en haut de la conversation (C6c G4). */
  pinnedMessages: async (conversationId: EntityId): Promise<ChatMessage[]> => {
    const rows = await apiGet<BackendMessage[]>(`/messaging/conversations/${conversationId}/pins`);
    if (!rows.length) return [];
    const identities = await resolveIdentities(rows.map((row) => row.senderId), 'conversation-pins');
    return rows.map((row) => mapBackendMessage(row, identities));
  },

  /**
   * Épingle un message (C6c G4).
   *
   * <p>`replaceOldest` n'est envoyé qu'après confirmation : sans lui, le serveur
   * refuse la quatrième avec 409 `PIN_LIMIT_REACHED`, et c'est voulu — la
   * décision de remplacer appartient à la personne.</p>
   */
  pinMessage: async (messageId: EntityId, replaceOldest = false): Promise<void> => {
    await apiPut<unknown>(`/messaging/messages/${messageId}/pin?replaceOldest=${replaceOldest ? 'true' : 'false'}`);
  },

  unpinMessage: async (messageId: EntityId): Promise<void> => {
    await apiDelete<unknown>(`/messaging/messages/${messageId}/pin`);
  },

  /** Supprime un message pour soi seul (C6c G4). Toujours possible. */
  hideMessage: async (messageId: EntityId): Promise<void> => {
    await apiPost<void>(`/messaging/messages/${messageId}/hide`);
  },

  /** Modifie son propre message, dans les 60 secondes (C6c G4). */
  editMessage: async (messageId: EntityId, body: string): Promise<ChatMessage> => {
    const updated = await apiPatch<BackendMessage>(`/messaging/messages/${messageId}`, { body });
    const identities = await resolveIdentities([updated.senderId], 'message-edit');
    return mapBackendMessage(updated, identities);
  },

  /** Supprime son propre message pour tous, dans les 60 secondes (C6c G4). */
  deleteMessageForEveryone: async (messageId: EntityId): Promise<void> => {
    await apiDelete<void>(`/messaging/messages/${messageId}`);
  },

  /**
   * Transfère un message vers une ou plusieurs conversations (C6c G4).
   *
   * <p>Le serveur recopie le texte et les MÊMES identifiants de média : aucun
   * fichier n'est renvoyé. Une destination où l'envoi est restreint fait échouer
   * tout le transfert, avec `SEND_RESTRICTED`.</p>
   */
  forwardMessage: async (messageId: EntityId, conversationIds: EntityId[]): Promise<ChatMessage[]> => {
    const copies = await apiPost<BackendMessage[]>(
      `/messaging/messages/${messageId}/forward`,
      { conversationIds: conversationIds.map(String) },
    );
    return copies.map((copy) => mapBackendMessage(copy));
  },

  contactPartner: async (partnerId: EntityId, viewerAuthUserId: string): Promise<{ data: Conversation }> => {
    const conversation = await apiPost<BackendConversationView>(
      `/messaging/conversations/partner/${encodeURIComponent(String(partnerId))}`,
    );
    return { data: mapConversation(conversation, viewerAuthUserId, new Map()) };
  },
};
