import type { EntityId, UserSummary } from '@/types/api.types';

export interface Conversation {
  id: EntityId;
  type: 'user' | 'partner' | 'group';
  is_pinned: boolean;
  participant: UserSummary | null; // null for groups
  participants: UserSummary[]; // for groups
  group_name?: string;
  last_message: ChatMessage | null;
  unread_count: number;
  updated_at: string;
  /** Active members as counted by the server, viewer included. */
  member_count?: number;
  /** Auth id of the group owner, for the administrator badge. */
  owner_id?: string;
  /** Role per auth id, in the order the server returned members. */
  member_roles?: Record<string, 'OWNER' | 'ADMIN' | 'MEMBER'>;
  /**
   * Every active member including the viewer, in the server's order
   * (OWNER first, then by arrival). `participants` excludes the viewer and is
   * kept for the existing direct-conversation screens.
   */
  members?: UserSummary[];
}

export interface ChatMessage {
  id: EntityId;
  conversation_id: EntityId;
  sender: UserSummary;
  body: string;
  message_type: 'text' | 'system' | 'event';
  type: 'text' | 'image' | 'video' | 'file';
  media_url: string | null;
  attachments: Attachment[];
  reply_to?: MessageReply | null;
  event_data?: EventData;
  read_at: string | null;
  created_at: string;
}

export interface MessageReply {
  id: EntityId;
  sender: UserSummary;
  body: string;
  type: ChatMessage['type'];
  created_at: string;
  deleted: boolean;
}

export interface Attachment {
  id: EntityId;
  type: 'pdf' | 'image' | 'video' | 'file';
  name: string;
  url: string;
  size: number; // bytes
  thumbnail_url?: string;
}

export interface EventData {
  id: EntityId;
  title: string;
  date: string;
  time: string;
  location: string;
  type: 'activity' | 'event';
}

export interface SendMessagePayload {
  conversation_id: EntityId;
  body: string;
  client_message_id?: string;
  type?: ChatMessage['type'];
  media_url?: string;
  reply_to_message_id?: EntityId | null;
}

export type ChatTab = 'recent' | 'main' | 'unread' | 'groups';
