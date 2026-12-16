import { create } from 'zustand';
import type { ChatMessage } from './types';
import type { EntityId } from '@/types/api.types';

interface ChatState {
  // Map conversationId → messages (realtime buffer)
  messages: Record<string, ChatMessage[]>;
  appendMessage: (conversationId: EntityId, message: ChatMessage) => void;
  prependMessages: (conversationId: EntityId, messages: ChatMessage[]) => void;
  /**
   * Applique une modification reçue en temps réel (C6c G4).
   *
   * <p>Ne touche qu'au message concerné, et seulement s'il est déjà dans le
   * tampon : rien n'est inventé, et aucune page n'est rechargée.</p>
   */
  applyMessagePatch: (conversationId: EntityId, messageId: EntityId, patch: Partial<ChatMessage>) => void;
  clearConversation: (conversationId: EntityId) => void;
  reset: () => void;
  preferences: Record<string, ConversationPreferences>;
  setConversationPreferences: (conversationId: EntityId, preferences: Partial<ConversationPreferences>) => void;
}

export type ChatWallpaper = 'default' | 'sand' | 'ocean' | 'forest' | 'rose' | 'midnight';

export interface ConversationPreferences {
  notificationsEnabled: boolean;
  wallpaper: ChatWallpaper;
}

export const useChatStore = create<ChatState>((set) => ({
  messages: {},
  preferences: {},

  appendMessage: (conversationId, message) =>
    set((state) => ({
      messages: {
        ...state.messages,
        [String(conversationId)]: (state.messages[String(conversationId)] ?? []).some(
          (current) => String(current.id) === String(message.id),
        )
          ? state.messages[String(conversationId)]
          : [...(state.messages[String(conversationId)] ?? []), message],
      },
    })),

  prependMessages: (conversationId, messages) =>
    set((state) => ({
      messages: {
        ...state.messages,
        [String(conversationId)]: [
          ...messages,
          ...(state.messages[String(conversationId)] ?? []),
        ],
      },
    })),

  applyMessagePatch: (conversationId, messageId, patch) =>
    set((state) => {
      const key = String(conversationId);
      const current = state.messages[key];
      if (!current?.some((message) => String(message.id) === String(messageId))) return state;
      return {
        messages: {
          ...state.messages,
          [key]: current.map((message) => String(message.id) === String(messageId)
            ? { ...message, ...patch }
            : message),
        },
      };
    }),

  clearConversation: (conversationId) =>
    set((state) => {
      const next = { ...state.messages };
      delete next[String(conversationId)];
      return { messages: next };
    }),

  reset: () => set({ messages: {}, preferences: {} }),

  setConversationPreferences: (conversationId, preferences) =>
    set((state) => {
      const current = state.preferences[String(conversationId)] ?? {
        notificationsEnabled: true,
        wallpaper: 'default' as const,
      };
      return {
        preferences: {
          ...state.preferences,
          [String(conversationId)]: { ...current, ...preferences },
        },
      };
    }),
}));
