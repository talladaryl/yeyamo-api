import { formatTimeAgo } from '@/features/language/format';
import { useTypedT, useAppLanguage } from '@/features/language/useT';
// Item d'activité du réseau
import { View, Text, TouchableOpacity } from 'react-native';
import { Image } from 'expo-image';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import type { ActivityItem as ActivityItemType } from '@/features/social/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface ActivityItemProps {
  activity: ActivityItemType;
  onPress: () => void;
  onUserPress: () => void;
}



function getActivityIcon(type: ActivityItemType['type']) {
  switch (type) {
    case 'like':
      return { name: 'heart', color: '#EF4444' };
    case 'comment':
      return { name: 'chatbubble', color: '#3B82F6' };
    case 'follow':
      return { name: 'person-add', color: '#10B981' };
    case 'post':
      return { name: 'image', color: '#8B5CF6' };
    case 'event':
      return { name: 'calendar', color: '#F59E0B' };
    default:
      return { name: 'notifications', color: '#52525B' };
  }
}

function getActivityText(translate: ReturnType<typeof useTypedT>, activity: ActivityItemType): string {
  switch (activity.type) {
    case 'like':
      return translate('social.likedAPost');
    case 'comment':
      return translate('social.commentedOnAPost');
    case 'follow':
      return translate('social.followedUser', { name: activity.target_user?.display_name ?? '' });
    case 'post':
      return translate('social.postedANewPhoto');
    case 'event':
      return translate('social.isAttendingAnEvent');
    default:
      return translate('social.hasNewActivity');
  }
}

export function ActivityItem({ activity, onPress, onUserPress }: ActivityItemProps) {
  const language = useAppLanguage();
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const icon = getActivityIcon(activity.type);
  const activityText = getActivityText(translate, activity);

  return (
    <TouchableOpacity
      onPress={onPress}
      className="flex-row items-start px-4 py-3 border-b" style={{ borderColor: colors.border }}
      activeOpacity={0.7}
    >
      <View className="relative">
        <TouchableOpacity onPress={onUserPress} activeOpacity={0.7}>
          <Avatar uri={activity.user.avatar_url} displayName={activity.user.display_name} size={48} />
        </TouchableOpacity>
        <View
          className="absolute -bottom-1 -right-1 w-6 h-6 rounded-full items-center justify-center"
          style={{ backgroundColor: '#0A0A0A' }}
        >
          <Icon library="ionicons" name={icon.name as any} size={14} color={icon.color} />
        </View>
      </View>

      <View className="flex-1 ml-3">
        <Text className="text-sm" style={{ color: colors.text }}>
          <Text className="font-semibold">{activity.user.display_name}</Text>
          <Text style={{ color: colors.textSecondary }}> {activityText}</Text>
        </Text>
        {activity.content && (
          <Text className="text-sm mt-1" style={{ color: colors.textSecondary }} numberOfLines={2}>
            {activity.content}
          </Text>
        )}
        <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{formatTimeAgo(activity.created_at, language)}</Text>
      </View>

      {activity.post && (
        <Image
          source={{ uri: activity.post.thumbnail_url }}
          style={{ width: 48, height: 48, borderRadius: 8 }}
          contentFit="cover"
        />
      )}

      {activity.target_user && (
        <Avatar
          uri={activity.target_user.avatar_url}
          displayName={activity.target_user.display_name}
          size={48}
        />
      )}
    </TouchableOpacity>
  );
}
