import { View, Text, TouchableOpacity } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { Avatar } from '@/components/ui/Avatar';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import type { Notification } from '@/features/notifications/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface NotificationItemProps {
  notification: Notification;
  onPress: () => void;
}

const iconConfig: Record<Notification['type'], { name: string; color: string }> = {
  like: { name: 'heart', color: '#EF4444' },
  comment: { name: 'chatbubble', color: '#3B82F6' },
  follow: { name: 'person-add', color: '#10B981' },
  event_invitation: { name: 'calendar', color: '#8B5CF6' },
  event_reminder: { name: 'notifications', color: '#F59E0B' },
  new_place: { name: 'location', color: '#06B6D4' },
  reservation_confirmed: { name: 'checkmark-circle', color: '#10B981' },
  PLACE_SUGGESTION_APPROVED: { name: 'checkmark-circle', color: '#10B981' },
  PLACE_SUGGESTION_REJECTED: { name: 'close-circle', color: '#EF4444' },
  BOOKING_CONFIRMED: { name: 'checkmark-circle', color: '#10B981' },
  BOOKING_CANCELLED: { name: 'close-circle', color: '#EF4444' },
  BOOKING_COMPLETED: { name: 'ribbon', color: '#2563EB' },
  EVENT_REGISTRATION_CREATED: { name: 'person-add', color: '#8B5CF6' },
  EVENT_REGISTRATION_CANCELLED: { name: 'person-remove', color: '#EF4444' },
  EVENT_INVITATION_CREATED: { name: 'mail', color: '#8B5CF6' },
  EVENT_CANCELLED: { name: 'calendar-clear', color: '#EF4444' },
  EVENT_COMPLETED: { name: 'calendar', color: '#2563EB' },
  CULTURE_CONTRIBUTION_APPROVED: { name: 'leaf', color: '#16A34A' },
  CULTURE_CONTRIBUTION_REJECTED: { name: 'close-circle', color: '#EF4444' },
  TRANSLATION_VERIFIED: { name: 'language', color: '#2563EB' },
  CHALLENGE_STARTED: { name: 'trophy', color: '#7C3AED' },
  CHALLENGE_RESULT: { name: 'ribbon', color: '#F59E0B' },
  ARTWORK_LIKED: { name: 'heart', color: '#EF4444' },
  ARTWORK_SOLD: { name: 'pricetag', color: '#16A34A' },
  ARTWORK_ORDER_CREATED: { name: 'receipt', color: '#2563EB' },
  ARTWORK_ORDER_UPDATED: { name: 'refresh-circle', color: '#0EA5E9' },
  ARTISAN_FOLLOWED: { name: 'person-add', color: '#DB2777' },
  AUTHENTICITY_VERIFIED: { name: 'shield-checkmark', color: '#16A34A' },
};

function getTimeAgo(date: string) {
  const diff = Math.floor((Date.now() - new Date(date).getTime()) / 1000);

  if (diff < 60) return "A l'instant";
  if (diff < 3600) return `Il y a ${Math.floor(diff / 60)} min`;
  if (diff < 86400) return `Il y a ${Math.floor(diff / 3600)} h`;
  if (diff < 604800) return `Il y a ${Math.floor(diff / 86400)} j`;

  return new Date(date).toLocaleDateString('fr-FR', {
    day: 'numeric',
    month: 'short',
  });
}

export function NotificationItem({ notification, onPress }: NotificationItemProps) {
  const colors = useThemeStore((state) => state.colors);
  const icon = iconConfig[notification.type] ?? { name: 'notifications-outline', color: colors.textMuted };

  return (
    <TouchableOpacity
      onPress={onPress}
      className="flex-row items-start px-4 py-4 border-b"
      style={{
        borderColor: colors.border,
        backgroundColor: notification.is_read ? 'transparent' : colors.card,
      }}
      activeOpacity={0.7}
    >
      {notification.user?.avatar_url ? (
        <Avatar
          uri={notification.user.avatar_url}
          displayName={notification.user.display_name}
          size={40}
        />
      ) : (
        <View
          className="w-10 h-10 rounded-full items-center justify-center"
          style={{ backgroundColor: `${icon.color}20` }}
        >
          <Ionicons name={icon.name as any} size={20} color={icon.color} />
        </View>
      )}

      <View className="flex-1 ml-3">
        {/* CP 8.4. Le badge certifié devant le nom, quand la notification a un
            auteur résolu. Le titre du modèle reste la ligne principale : c'est
            lui qui dit de quoi il s'agit. */}
        <View className="mb-0.5 flex-row items-center gap-1.5">
          <Text className="flex-1 text-sm font-semibold" style={{ color: colors.text }} numberOfLines={1}>
            {notification.title ?? notification.user?.display_name ?? 'Yeyamo'}
          </Text>
          {notification.user?.certified ? <CertifiedBadge size="sm" /> : null}
        </View>
        <Text className="text-sm" style={{ color: colors.textSecondary }} numberOfLines={2}>
          {notification.content}
        </Text>
        <Text className="text-xs mt-1" style={{ color: colors.textMuted }}>
          {getTimeAgo(notification.created_at)}
        </Text>
      </View>

      {!notification.is_read && (
        <View className="w-2 h-2 rounded-full bg-[#EF4444] ml-2 mt-2" />
      )}
    </TouchableOpacity>
  );
}
