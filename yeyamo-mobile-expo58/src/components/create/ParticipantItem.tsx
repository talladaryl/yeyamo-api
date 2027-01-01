import { useTypedT } from '@/features/language/useT';
import { View, Text, TouchableOpacity } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { Avatar } from '@/components/ui/Avatar';
import { useThemeStore } from '@/features/theme/theme.store';

interface ParticipantItemProps {
  id: string;
  name: string;
  avatar_url: string | null;
  isInvited: boolean;
  onInviteToggle: () => void;
}

export function ParticipantItem({
  name,
  avatar_url,
  isInvited,
  onInviteToggle,
}: ParticipantItemProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-center justify-between py-3">
      <View className="flex-row items-center flex-1">
        {avatar_url ? (
          // C6b A2. Un seul composant d'avatar : le cercle vient du style.
          <View className="mr-3"><Avatar uri={avatar_url} displayName={name} size="md" /></View>
        ) : (
          <View className="w-10 h-10 rounded-full items-center justify-center mr-3" style={{ backgroundColor: colors.elevated }}>
            <Icon library="ionicons" name="person" size={20} color={colors.textSecondary} />
          </View>
        )}
        <Text className="text-sm font-medium" style={{ color: colors.text }}>{name}</Text>
      </View>
      
      <TouchableOpacity
        onPress={onInviteToggle}
        className="px-4 py-2 rounded-full"
        style={{ backgroundColor: isInvited ? colors.elevated : colors.primary }}
        activeOpacity={0.7}
      >
        <Text
          className="text-xs font-semibold"
          style={{ color: isInvited ? colors.text : colors.onPrimary }}
        >
          {isInvited ? translate('create.invited') : translate('create.invite')}
        </Text>
      </TouchableOpacity>
    </View>
  );
}
