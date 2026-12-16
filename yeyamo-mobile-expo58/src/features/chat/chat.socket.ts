import { reverbClient } from '@/services/socket/reverb.client';
import { useChatStore } from './chat.store';
import type { EntityId } from '@/types/api.types';
import { mapBackendMessage, type BackendMessage } from './chat.api';
import { traceMessageRuntime } from '@/features/social/social.runtime-trace';

/**
 * Les événements d'une conversation appliqués en direct (C6c G4).
 *
 * <p>Avant cette phase, seul `messaging.message.sent` était appliqué : une
 * correction, une suppression pour tous, une épingle ou un changement de
 * restriction n'apparaissaient qu'au rechargement. Les types ajoutés ici sont
 * ceux que messaging-service publie ; un type inconnu est ignoré sans bruit,
 * comme avant.</p>
 *
 * <p>Ce qui ne peut pas être appliqué localement — l'arrivée ou le départ d'un
 * membre, un blocage, un changement de propriétaire ou de restriction — est
 * signalé à l'appelant par `onConversationChanged`, qui recharge la
 * conversation. Un client qui se reconnecte repasse de toute façon par la
 * lecture complète.</p>
 */
const MESSAGE_EVENTS = new Set([
  'messaging.message.sent',
  'messaging.message.edited',
  'messaging.message.deleted',
  'messaging.message.pinned',
  'messaging.message.unpinned',
  'messaging.message.read',
]);

/** Ce qui change la conversation elle-même, pas un message. */
const CONVERSATION_EVENTS = new Set([
  'messaging.conversation.send_policy_changed',
  'messaging.member.added',
  'messaging.member.removed',
  'messaging.member.left',
  'messaging.member.blocked',
  'messaging.member.unblocked',
  'messaging.owner.transferred',
]);

export const chatSocket = {
  /**
   * Subscribe to a private conversation channel.
   * Returns an unsubscribe function — call it on cleanup.
   */
  subscribeToConversation(conversationId: EntityId, onConversationChanged?: () => void): () => void {
    const channel = `conversation.${conversationId}`;
    const store = () => useChatStore.getState();

    return reverbClient.subscribe(channel, (event, data) => {
      if (CONVERSATION_EVENTS.has(event)) {
        traceMessageRuntime('CONVERSATION_REALTIME_CHANGED', { conversationId: String(conversationId) });
        onConversationChanged?.();
        return;
      }
      if (!MESSAGE_EVENTS.has(event)) return;
      const payload = data as BackendMessage & { messageId?: string };
      const target = payload.conversationId ?? conversationId;
      if (String(target) !== String(conversationId)) return;

      if (event === 'messaging.message.sent') {
        store().appendMessage(conversationId, mapBackendMessage(payload));
        traceMessageRuntime('MESSAGE_REALTIME_RECEIVED', {
          conversationId: String(conversationId),
          messageId: payload.id,
        });
        return;
      }

      // Les autres événements portent sur un message déjà affiché : seul le
      // champ concerné change, et la liste n'est pas rechargée.
      const messageId = payload.id ?? payload.messageId;
      if (!messageId) return;
      if (event === 'messaging.message.edited') {
        store().applyMessagePatch(conversationId, messageId, {
          body: payload.body ?? '',
          edited_at: payload.editedAt ?? new Date().toISOString(),
        });
      } else if (event === 'messaging.message.deleted') {
        store().applyMessagePatch(conversationId, messageId, {
          body: 'Ce message a été supprimé',
          deleted: true,
          attachments: [],
          pinned_at: null,
        });
      } else if (event === 'messaging.message.pinned') {
        store().applyMessagePatch(conversationId, messageId, {
          pinned_at: payload.pinnedAt ?? new Date().toISOString(),
        });
      } else if (event === 'messaging.message.unpinned') {
        store().applyMessagePatch(conversationId, messageId, { pinned_at: null });
      }
      traceMessageRuntime('MESSAGE_REALTIME_PATCHED', {
        conversationId: String(conversationId),
        messageId: String(messageId),
      });
    });
  },

  /**
   * Subscribe to the user's own notification channel (new convos, etc.)
   */
  subscribeToUser(userId: EntityId): () => void {
    const channel = `user.${userId}`;
    // Extend event handling here as needed
    return reverbClient.subscribe(channel, () => {});
  },
};
