import { useTypedT } from '@/features/language/useT';
// Carte de suggestion d'utilisateur
import { View, Text, TouchableOpacity } from 'react-native';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import type { SuggestionUser } from '@/features/social/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface SuggestionCardProps {
  user: SuggestionUser;
  onPress: () => void;
  onFollowPress: () => void;
  onDismiss?: () => void;
}

export function SuggestionCard({ user, onPress, onDismiss }: SuggestionCardProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="px-4 py-3 border-b" style={{ borderColor: colors.border }}>
      <View className="flex-row items-start">
        <TouchableOpacity onPress={onPress} activeOpacity={0.7}>
          <Avatar uri={user.avatar_url} displayName={user.display_name} size={56} />
        </TouchableOpacity>

        <View className="flex-1 ml-3">
          <TouchableOpacity onPress={onPress} activeOpacity={0.7}>
            <View className="flex-row items-center gap-1">
              <Text className="font-semibold text-base" style={{ color: colors.text }}>{user.display_name}</Text>
              {user.is_verified && <Icon library="ionicons" name="checkmark-circle" size={16} color="#EF4444" />}
            </View>
            <Text className="text-sm" style={{ color: colors.textSecondary }}>@{user.username}</Text>
            {user.bio && (
              <Text className="text-xs mt-1" style={{ color: colors.textSecondary }} numberOfLines={2}>
                {user.bio}
              </Text>
            )}
            <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{user.reason}</Text>
          </TouchableOpacity>
        </View>

        {onDismiss && (
          <TouchableOpacity onPress={onDismiss} className="ml-2" activeOpacity={0.7}>
            <Icon library="ionicons" name="close" size={20} color={colors.textSecondary} />
          </TouchableOpacity>
        )}
      </View>

      <View className="flex-row gap-2 mt-3">
        <TouchableOpacity
          onPress={onPress}
          className="flex-1 bg-[#EF4444] py-2.5 rounded-full items-center"
          activeOpacity={0.8}
        >
          <Text className="text-sm font-semibold text-white">{translate('profile.follow')}</Text>
        </TouchableOpacity>
        {onDismiss && (
          <TouchableOpacity
            onPress={onDismiss}
            className="px-4 py-2.5 rounded-full items-center" style={{ backgroundColor: colors.elevated }}
            activeOpacity={0.8}
          >
            <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('explore.skip')}</Text>
          </TouchableOpacity>
        )}
      </View>
    </View>
  );
}
