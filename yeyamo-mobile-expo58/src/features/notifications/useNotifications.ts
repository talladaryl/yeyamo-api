import { useCallback } from 'react';
import { useAppLanguage } from '@/features/language/useT';
import { notificationText } from './notification-text';
// Hooks personnalisés pour les notifications
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { socialApi } from '@/features/social/social.api';
import { actorIdOf, actorIdsOf } from './notification-actor';
import { mapAuthorIdentity } from '@/features/social/author-identity';
import { notificationsApi } from './notifications.api';
import type { EntityId } from '@/types/api.types';
import { MOCK_NOTIFICATIONS } from './mockData';
import type { PushTokenRegistration } from './notifications.api';
import type { Notification } from './types';

// Le cache garde les originaux pour retraduire les replis sans requête.
function useLocalizedNotifications() {
  const language = useAppLanguage();
  return useCallback((items: Notification[]) => items.map(item => {
    if (!item.originalText) return item;
    const text = notificationText(item.type, item.originalText.title, item.originalText.body, language);
    return { ...item, title: text.title, content: text.body };
  }), [language]);
}

type NotificationCacheSnapshot = [readonly unknown[], Notification[] | number | undefined][];

function notificationKeys(isDemo: boolean, viewerId: string) {
  const source = isDemo ? 'demo' : 'backend';
  return {
    all: ['notifications', source, viewerId] as const,
    unread: ['notifications', source, viewerId, 'unread'] as const,
    count: ['notifications', source, viewerId, 'unread', 'count'] as const,
  };
}

async function snapshotNotifications(queryClient: ReturnType<typeof useQueryClient>, isDemo: boolean, viewerId: string): Promise<NotificationCacheSnapshot> {
  const keys = notificationKeys(isDemo, viewerId);
  await queryClient.cancelQueries({ queryKey: ['notifications'] });
  return [
    [keys.all, queryClient.getQueryData<Notification[]>(keys.all)],
    [keys.unread, queryClient.getQueryData<Notification[]>(keys.unread)],
    [keys.count, queryClient.getQueryData<number>(keys.count)],
  ];
}

function restoreNotifications(queryClient: ReturnType<typeof useQueryClient>, snapshot?: NotificationCacheSnapshot) {
  snapshot?.forEach(([key, data]) => queryClient.setQueryData(key, data));
}

/**
 * Hook pour récupérer toutes les notifications
 */
export function useNotifications() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));
  return useQuery({
    queryKey: notificationKeys(isDemo, viewerId).all,
    select: useLocalizedNotifications(),
    queryFn: async () => {
      if (isDemo) return MOCK_NOTIFICATIONS;
      return withActors(await notificationsApi.getNotifications());
    },
    staleTime: 1000 * 60, // 1 minute
    placeholderData: isDemo ? MOCK_NOTIFICATIONS : undefined,
  });
}

/**
 * CP 8.4 — rattache à chaque notification l'identité de son auteur.
 *
 * <p>`mapNotification` ne remplissait jamais `user` : la liste n'affichait donc
 * ni avatar ni nom, seulement une icône. L'identifiant de l'auteur est pourtant
 * dans la charge utile de l'événement, conservée telle quelle dans
 * `target_metadata`.</p>
 *
 * <p>Un seul lot d'identités pour toute la page — le même que le fil et les
 * stories utilisent déjà. Un échec ne fait rien perdre : la notification reste
 * affichée avec son icône, comme avant.</p>
 */
async function withActors(notifications: Notification[]): Promise<Notification[]> {
  const actorIds = actorIdsOf(notifications);
  if (!actorIds.length) return notifications;
  let identities: Awaited<ReturnType<typeof socialApi.resolveContentAuthorIdentities>> = [];
  try {
    identities = await socialApi.resolveContentAuthorIdentities(actorIds);
  } catch {
    return notifications;
  }
  const byAuthUserId = new Map(identities.map((identity) => [identity.authUserId, identity]));
  return notifications.map((notification) => {
    const actorId = actorIdOf(notification.type, notification.target_metadata);
    const identity = actorId ? byAuthUserId.get(actorId) : undefined;
    if (!identity) return notification;
    // T2-A 1.2. La MEME resolution que le fil, les stories et les commentaires.
    return { ...notification, user: mapAuthorIdentity(identity.authUserId, identity) };
  });
}

/**
 * Hook pour récupérer les notifications non lues
 */
export function useUnreadNotifications() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));
  return useQuery({
    queryKey: notificationKeys(isDemo, viewerId).unread,
    select: useLocalizedNotifications(),
    queryFn: () =>
      isDemo
        ? Promise.resolve(MOCK_NOTIFICATIONS.filter((n) => !n.is_read))
        : notificationsApi.getUnreadNotifications(),
    staleTime: 1000 * 60,
    placeholderData: isDemo ? MOCK_NOTIFICATIONS.filter((n) => !n.is_read) : undefined,
  });
}

/**
 * Hook pour récupérer le nombre de notifications non lues
 */
export function useUnreadCount() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));
  return useQuery({
    queryKey: notificationKeys(isDemo, viewerId).count,
    queryFn: () =>
      isDemo
        ? Promise.resolve(MOCK_NOTIFICATIONS.filter((n) => !n.is_read).length)
        : notificationsApi.getUnreadCount(),
    staleTime: 1000 * 30, // 30 secondes
    placeholderData: isDemo ? MOCK_NOTIFICATIONS.filter((n) => !n.is_read).length : undefined,
  });
}

/**
 * Hook pour marquer une notification comme lue
 */
export function useMarkAsRead() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));

  return useMutation({
    mutationFn: (id: EntityId) =>
      isDemo ? Promise.resolve() : notificationsApi.markAsRead(id),
    onMutate: async (id) => {
      const snapshot = await snapshotNotifications(queryClient, isDemo, viewerId);
      const keys = notificationKeys(isDemo, viewerId);
      const all = queryClient.getQueryData<Notification[]>(keys.all);
      const wasUnread = all?.some((notification) => notification.id === id && !notification.is_read) ?? false;
      queryClient.setQueryData<Notification[]>(keys.all, (current) => current?.map((notification) => notification.id === id ? { ...notification, is_read: true } : notification));
      queryClient.setQueryData<Notification[]>(keys.unread, (current) => current?.filter((notification) => notification.id !== id));
      if (wasUnread) queryClient.setQueryData<number>(keys.count, (current) => Math.max(0, (current ?? 0) - 1));
      return { snapshot };
    },
    onError: (_error, _id, context) => {
      restoreNotifications(queryClient, context?.snapshot);
    },
    onSettled: () => {
      if (!isDemo) void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
  });
}

/**
 * Hook pour marquer toutes les notifications comme lues
 */
export function useMarkAllAsRead() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));

  return useMutation({
    mutationFn: () =>
      isDemo ? Promise.resolve() : notificationsApi.markAllAsRead(),
    onMutate: async () => {
      const snapshot = await snapshotNotifications(queryClient, isDemo, viewerId);
      const keys = notificationKeys(isDemo, viewerId);
      queryClient.setQueryData<Notification[]>(keys.all, (current) => current?.map((notification) => ({ ...notification, is_read: true })));
      queryClient.setQueryData<Notification[]>(keys.unread, []);
      queryClient.setQueryData<number>(keys.count, 0);
      return { snapshot };
    },
    onError: (_error, _value, context) => {
      restoreNotifications(queryClient, context?.snapshot);
    },
    onSettled: () => {
      if (!isDemo) void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
  });
}

/**
 * Hook pour supprimer une notification
 */
export function useDeleteNotification() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => String(state.user?.id ?? 'anonymous'));

  return useMutation({
    mutationFn: (id: EntityId) =>
      isDemo ? Promise.resolve() : notificationsApi.deleteNotification(id),
    onMutate: async (id) => {
      const snapshot = await snapshotNotifications(queryClient, isDemo, viewerId);
      const keys = notificationKeys(isDemo, viewerId);
      const current = queryClient.getQueryData<Notification[]>(keys.all) ?? (isDemo ? MOCK_NOTIFICATIONS : []);
      const removedWasUnread = current.some((notification) => notification.id === id && !notification.is_read);
      queryClient.setQueryData<Notification[]>(keys.all, current.filter((notification) => notification.id !== id));
      queryClient.setQueryData<Notification[]>(keys.unread, (unread) => unread?.filter((notification) => notification.id !== id));
      if (removedWasUnread) queryClient.setQueryData<number>(keys.count, (count) => Math.max(0, (count ?? 0) - 1));
      return { snapshot };
    },
    onError: (_error, _id, context) => {
      restoreNotifications(queryClient, context?.snapshot);
    },
    onSettled: () => {
      if (!isDemo) void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
  });
}

export function useRegisterPushToken() {
  return useMutation({
    mutationFn: (payload: PushTokenRegistration) => notificationsApi.registerPushToken(payload),
    retry: 1,
  });
}

export function useUnregisterPushToken() {
  return useMutation({
    mutationFn: (deviceId: string) => notificationsApi.unregisterPushToken(deviceId),
    retry: 0,
  });
}
