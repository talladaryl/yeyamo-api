import { useEffect } from 'react';
import { type InfiniteData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { traceMessageRuntime } from '@/features/social/social.runtime-trace';
import {
  MOCK_CONVERSATIONS,
  MOCK_USER,
  paginatedMessages,
} from '@/features/mock/mockData';
import { chatApi } from './chat.api';
import { chatSocket } from './chat.socket';
import { useChatStore } from './chat.store';
import type { PaginatedResponse, EntityId } from '@/types/api.types';
import type { ChatMessage, Conversation, SendMessagePayload } from './types';

const EMPTY_MESSAGES: ChatMessage[] = [];

type ChatMode = 'demo' | 'backend';

export const chatKeys = {
  inbox: (mode: ChatMode, viewerId: string) => ['messaging', mode, viewerId, 'conversations'] as const,
  outingGroup: (mode: ChatMode, viewerId: string, outingId: EntityId) =>
    ['messaging', mode, viewerId, 'outing', String(outingId), 'group'] as const,
  messages: (mode: ChatMode, viewerId: string, conversationId: EntityId) =>
    ['messaging', mode, viewerId, 'conversation', String(conversationId), 'messages'] as const,
  /** Les comptes bloqués dans un groupe (C6c G2). */
  blocks: (mode: ChatMode, viewerId: string, conversationId: EntityId) =>
    ['messaging', mode, viewerId, 'conversation', String(conversationId), 'blocks'] as const,
  /** Les messages épinglés d'une conversation (C6c G4). */
  pins: (mode: ChatMode, viewerId: string, conversationId: EntityId) =>
    ['messaging', mode, viewerId, 'conversation', String(conversationId), 'pins'] as const,
};

function useChatSession() {
  const sessionMode = useAuthStore((state) => state.sessionMode);
  const user = useAuthStore((state) => state.user);
  const mode: ChatMode = sessionMode?.startsWith('demo-') ? 'demo' : 'backend';
  return { mode, viewerId: user ? String(user.id) : '' };
}

export function useConversations() {
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useQuery({
    queryKey: chatKeys.inbox(mode, viewerId),
    enabled: isDemo || Boolean(viewerId),
    queryFn: () =>
      isDemo
        ? Promise.resolve({
            data: MOCK_CONVERSATIONS,
            meta: {
              current_page: 1,
              last_page: 1,
              per_page: MOCK_CONVERSATIONS.length,
              total: MOCK_CONVERSATIONS.length,
            },
            links: { first: null, last: null, prev: null, next: null },
          })
        : chatApi.getConversations(viewerId),
    select: (res) => res.data,
  });
}

/** Reads the durable outing-to-group association only for an authenticated
 * participant. A 403 is deliberately not retried or converted into a group. */
export function useOutingGroup(outingId: EntityId, enabled = true) {
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useQuery({
    queryKey: chatKeys.outingGroup(mode, viewerId, outingId),
    enabled: enabled && (isDemo || Boolean(viewerId)) && Boolean(outingId),
    queryFn: () => isDemo
      ? Promise.resolve(MOCK_CONVERSATIONS.find((conversation) => conversation.type === 'group') ?? MOCK_CONVERSATIONS[0])
      : chatApi.getOutingGroup(outingId, viewerId).then((result) => result.data),
    retry: (failureCount, error) => {
      const status = (error as { status?: number } | null)?.status;
      return status !== 403 && failureCount < 3;
    },
  });
}

/** Lazy resolver for a Feed CTA. It does no work while cards scroll and keeps
 * the inbox coherent before navigation enters the existing chat route. */
export function useResolveOutingGroup() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (outingId: EntityId) => isDemo
      ? Promise.resolve(MOCK_CONVERSATIONS.find((conversation) => conversation.type === 'group') ?? MOCK_CONVERSATIONS[0])
      : chatApi.getOutingGroup(outingId, viewerId).then((result) => result.data),
    onSuccess: (conversation, outingId) => {
      queryClient.setQueryData(chatKeys.outingGroup(mode, viewerId, outingId), conversation);
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
      // Opening the group can add the caller as a member server-side (the
      // access reconciliation), so the member count and the member list the
      // conversation screen already holds are stale from this point on.
      void queryClient.invalidateQueries({
        queryKey: ['messaging', mode, viewerId, 'conversation', String(conversation.id)],
      });
      void queryClient.invalidateQueries({
        queryKey: chatKeys.messages(mode, viewerId, conversation.id),
      });
    },
  });
}

export function useChatMessages(conversationId: EntityId) {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  const realtimeMessages = useChatStore(
    (s) => s.messages[String(conversationId)] ?? EMPTY_MESSAGES,
  );
  const latestRealtimeMessageId = realtimeMessages[realtimeMessages.length - 1]?.id;
  const queryKey = chatKeys.messages(mode, viewerId, conversationId);

  useEffect(() => {
    /*
     * C6c G4. Ce qui touche la conversation elle-même — restriction d'envoi,
     * arrivée, départ, retrait, blocage, changement de propriétaire — ne peut pas
     * être recousu depuis le seul message : la boîte de réception est relue, et
     * l'écran suit sans rechargement visible.
     */
    const unsubscribe = chatSocket.subscribeToConversation(conversationId, () => {
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
      void queryClient.invalidateQueries({ queryKey: chatKeys.pins(mode, viewerId, conversationId) });
    });
    return unsubscribe;
  }, [conversationId, mode, queryClient, viewerId]);

  // Socket payloads intentionally carry only messaging data. Re-fetching the
  // active history resolves sender profiles in one batch and reconciles edits.
  useEffect(() => {
    if (!latestRealtimeMessageId || isDemo) return;
    traceMessageRuntime('MESSAGE_REALTIME_RECONCILE_REQUEST', {
      conversationId: String(conversationId),
      messageId: String(latestRealtimeMessageId),
    });
    traceMessageRuntime('MESSAGE_CACHE_INVALIDATE', {
      conversationId: String(conversationId),
      reason: 'realtime-message',
    });
    traceMessageRuntime('MESSAGE_REFETCH', {
      conversationId: String(conversationId),
      reason: 'realtime-message',
    });
    void queryClient.invalidateQueries({ queryKey: chatKeys.messages(mode, viewerId, conversationId) });
  }, [conversationId, isDemo, latestRealtimeMessageId, mode, queryClient, viewerId]);

  const query = useInfiniteQuery({
    queryKey,
    enabled: isDemo || Boolean(viewerId),
    queryFn: ({ pageParam }) =>
      isDemo
        ? Promise.resolve(paginatedMessages(Number(conversationId)))
        : chatApi.getMessages(conversationId, pageParam as string | undefined),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last: PaginatedResponse<ChatMessage>) => last.links.next ?? undefined,
  });

  return { query, realtimeMessages };
}

export function useSendMessage() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (payload: SendMessagePayload) => {
      if (isDemo) {
        const message: ChatMessage = {
          id: Date.now(),
          conversation_id: payload.conversation_id,
          sender: MOCK_USER,
          body: payload.body,
          message_type: 'text',
          type: payload.type ?? 'text',
          media_url: payload.media_url ?? null,
          attachments: [],
          read_at: null,
          created_at: new Date().toISOString(),
        };
        return Promise.resolve({ data: message });
      }
      return chatApi.sendMessage(payload);
    },
    onMutate: async (payload) => {
      if (!isDemo) return undefined;
      const optimisticMessage: ChatMessage = {
        id: Date.now(),
        conversation_id: payload.conversation_id,
        sender: MOCK_USER,
        body: payload.body,
        message_type: 'text',
        type: payload.type ?? 'text',
        media_url: payload.media_url ?? null,
        attachments: [],
        read_at: null,
        created_at: new Date().toISOString(),
      };
      useChatStore.getState().appendMessage(payload.conversation_id, optimisticMessage);
      traceMessageRuntime('MESSAGE_OPTIMISTIC_INSERT', {
        conversationId: String(payload.conversation_id),
        status: 'demo-only',
      });
      return undefined;
    },
    onSuccess: (result, payload) => {
      const messageKey = chatKeys.messages(mode, viewerId, payload.conversation_id);
      if (!isDemo) {
        useChatStore.getState().appendMessage(payload.conversation_id, result.data);
        queryClient.setQueryData<InfiniteData<PaginatedResponse<ChatMessage>>>(messageKey, (current) => {
          if (!current) return current;
          return {
            ...current,
            pages: current.pages.map((page, index) => index === 0
              ? { ...page, data: [result.data, ...page.data.filter((message) => String(message.id) !== String(result.data.id))] }
              : page),
          };
        });
        traceMessageRuntime('MESSAGE_SERVER_RECONCILED', {
          conversationId: String(payload.conversation_id),
          messageId: String(result.data.id),
        });
      }
      void queryClient.invalidateQueries({ queryKey: messageKey });
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
      traceMessageRuntime('MESSAGE_CACHE_INVALIDATE', {
        conversationId: String(payload.conversation_id),
        reason: 'server-confirmed-send',
      });
    },
    onError: (_error, payload) => {
      traceMessageRuntime('MESSAGE_SEND_ERROR', { conversationId: String(payload.conversation_id) });
    },
  });
}

export function useMarkConversationRead() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  const inboxKey = chatKeys.inbox(mode, viewerId);
  return useMutation({
    mutationFn: ({ conversationId, messageId }: { conversationId: EntityId; messageId: EntityId }) =>
      isDemo ? Promise.resolve() : chatApi.markRead(conversationId, messageId),
    onMutate: async ({ conversationId }) => {
      await queryClient.cancelQueries({ queryKey: inboxKey });
      const previous = queryClient.getQueryData<PaginatedResponse<Conversation>>(inboxKey);
      queryClient.setQueryData<PaginatedResponse<Conversation>>(inboxKey, (current) => current ? ({
        ...current,
        data: current.data.map((conversation) => String(conversation.id) === String(conversationId)
          ? { ...conversation, unread_count: 0 }
          : conversation),
      }) : current);
      return { previous };
    },
    onError: (_error, _variables, context) => {
      if (context?.previous) queryClient.setQueryData(inboxKey, context.previous);
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: inboxKey });
    },
  });
}

/**
 * Quitter une conversation (C6c G1).
 *
 * <p>Au retour, la conversation est retirée de la boîte de réception
 * localement : le serveur ne la sert plus (l'appartenance n'est plus ACTIVE),
 * donc la garder affichée mènerait à un écran vide. Les messages, eux, ne sont
 * pas supprimés côté serveur.</p>
 */
export function useLeaveConversation() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (conversationId: EntityId) =>
      isDemo ? Promise.resolve() : chatApi.leaveConversation(conversationId),
    onSuccess: (_result, conversationId) => {
      queryClient.setQueryData<PaginatedResponse<Conversation>>(
        chatKeys.inbox(mode, viewerId),
        (current) => current && {
          ...current,
          data: current.data.filter((conversation) => String(conversation.id) !== String(conversationId)),
        },
      );
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    },
  });
}

/**
 * Retire la conversation de sa propre liste (C6 0.1).
 *
 * <p>Même retrait local que le départ : le serveur ne la sert plus tant
 * qu'aucun message nouveau n'arrive, donc la garder affichée mènerait à une
 * ligne qui disparaîtrait au rechargement suivant.</p>
 */
export function useClearConversation() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (conversationId: EntityId) =>
      isDemo ? Promise.resolve() : chatApi.clearConversation(conversationId),
    onSuccess: (_result, conversationId) => {
      queryClient.setQueryData<PaginatedResponse<Conversation>>(
        chatKeys.inbox(mode, viewerId),
        (current) => current && {
          ...current,
          data: current.data.filter((conversation) => String(conversation.id) !== String(conversationId)),
        },
      );
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    },
  });
}

/**
 * Les actions d'administration sur un membre (C6c G2).
 *
 * <p>Toutes les règles sont au serveur : le rôle requis, l'interdiction de
 * toucher au créateur et à soi-même, et le blocage par groupe. Ces mutations ne
 * font que les appeler, puis rafraîchir ce que l'écran montre.</p>
 */
export function useGroupMemberActions(conversationId: EntityId) {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    void queryClient.invalidateQueries({ queryKey: chatKeys.blocks(mode, viewerId, conversationId) });
  };

  const remove = useMutation({
    mutationFn: (userAuthId: string) =>
      isDemo ? Promise.resolve() : chatApi.removeMember(conversationId, userAuthId),
    onSuccess: refresh,
  });

  const block = useMutation({
    mutationFn: (userAuthId: string) =>
      isDemo ? Promise.resolve() : chatApi.blockMember(conversationId, userAuthId),
    onSuccess: refresh,
  });

  const unblock = useMutation({
    mutationFn: (userAuthId: string) =>
      isDemo ? Promise.resolve() : chatApi.unblockMember(conversationId, userAuthId),
    onSuccess: refresh,
  });

  return { remove, block, unblock };
}

/** Les comptes bloqués dans ce groupe. Lisible par l'administration seule (C6c G2). */
export function useBlockedGroupMembers(conversationId: EntityId, enabled: boolean) {
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useQuery({
    queryKey: chatKeys.blocks(mode, viewerId, conversationId),
    enabled: enabled && !isDemo && Boolean(viewerId) && Boolean(conversationId),
    queryFn: () => chatApi.blockedMembers(conversationId),
    // Un 403 est une réponse, pas une panne : l'écran n'affiche simplement
    // aucune section « Membres bloqués ».
    retry: false,
  });
}

/** Les messages épinglés d'une conversation, pour le bandeau (C6c G4). */
export function usePinnedMessages(conversationId: EntityId) {
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useQuery({
    queryKey: chatKeys.pins(mode, viewerId, conversationId),
    enabled: !isDemo && Boolean(viewerId) && Boolean(conversationId),
    queryFn: () => chatApi.pinnedMessages(conversationId),
    retry: false,
  });
}

/**
 * Les actions sur un message (C6c G4).
 *
 * <p>Chaque règle est au serveur : la fenêtre de soixante secondes mesurée sur
 * son horloge, la propriété du message, le droit d'épingler, la restriction
 * d'envoi d'une destination de transfert. Ces mutations ne font que l'appeler.</p>
 */
export function useMessageActions(conversationId: EntityId) {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';

  const refreshPins = () => {
    void queryClient.invalidateQueries({ queryKey: chatKeys.pins(mode, viewerId, conversationId) });
  };
  const refreshMessages = () => {
    void queryClient.invalidateQueries({ queryKey: chatKeys.messages(mode, viewerId, conversationId) });
  };

  const pin = useMutation({
    mutationFn: ({ messageId, pinned, replaceOldest }: { messageId: EntityId; pinned: boolean; replaceOldest?: boolean }) =>
      isDemo
        ? Promise.resolve()
        : (pinned ? chatApi.pinMessage(messageId, replaceOldest ?? false) : chatApi.unpinMessage(messageId)),
    onSuccess: () => { refreshPins(); refreshMessages(); },
  });

  const hide = useMutation({
    mutationFn: (messageId: EntityId) => isDemo ? Promise.resolve() : chatApi.hideMessage(messageId),
    onSuccess: refreshMessages,
  });

  const edit = useMutation({
    mutationFn: ({ messageId, body }: { messageId: EntityId; body: string }) =>
      isDemo ? Promise.resolve(null) : chatApi.editMessage(messageId, body),
    onSuccess: refreshMessages,
  });

  const deleteForEveryone = useMutation({
    mutationFn: (messageId: EntityId) => isDemo ? Promise.resolve() : chatApi.deleteMessageForEveryone(messageId),
    onSuccess: () => { refreshPins(); refreshMessages(); },
  });

  const forward = useMutation({
    mutationFn: ({ messageId, targets }: { messageId: EntityId; targets: EntityId[] }) =>
      isDemo ? Promise.resolve([]) : chatApi.forwardMessage(messageId, targets),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    },
  });

  return { pin, hide, edit, deleteForEveryone, forward };
}

/** Qui peut écrire dans ce groupe (C6c G3). Créateur et administrateurs. */
export function useSetSendPolicy(conversationId: EntityId) {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (policy: 'ALL_MEMBERS' | 'ADMINS_ONLY') =>
      isDemo ? Promise.resolve() : chatApi.setSendPolicy(conversationId, policy),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
      void queryClient.invalidateQueries({ queryKey: chatKeys.messages(mode, viewerId, conversationId) });
    },
  });
}

export function useCreateConversation() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (recipientAuthUserId: string) => {
      if (!isDemo && !viewerId) throw new Error('AUTHENTICATION_REQUIRED');
      if (!isDemo && recipientAuthUserId === viewerId) throw new Error('SELF_CONVERSATION_FORBIDDEN');
      return isDemo
        ? Promise.resolve({ data: MOCK_CONVERSATIONS[0] })
        : chatApi.createConversation(recipientAuthUserId, viewerId);
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    },
  });
}

export function useContactPartner() {
  const queryClient = useQueryClient();
  const { mode, viewerId } = useChatSession();
  const isDemo = mode === 'demo';
  return useMutation({
    mutationFn: (partnerId: EntityId) => {
      if (!isDemo && !viewerId) throw new Error('AUTHENTICATION_REQUIRED');
      return isDemo
        ? Promise.resolve({ data: MOCK_CONVERSATIONS[0] })
        : chatApi.contactPartner(partnerId, viewerId);
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: chatKeys.inbox(mode, viewerId) });
    },
  });
}
