import { useTypedT } from '@/features/language/useT';
// Item de niveau de badge
import { View, Text } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type { BadgeLevel } from '@/features/social-graph/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface BadgeLevelItemProps {
  level: BadgeLevel;
  isActive: boolean;
}

export function BadgeLevelItem({ level, isActive }: BadgeLevelItemProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-start py-4 border-b" style={{ borderColor: colors.border }}>
      {/* Icône de statut */}
      <View
        className="w-8 h-8 rounded-full items-center justify-center mr-4"
        style={{ backgroundColor: level.is_unlocked ? colors.success : colors.elevated }}
      >
        {level.is_unlocked ? (
          <Ionicons name="checkmark" size={18} color={colors.onPrimary} />
        ) : (
          <Ionicons name="lock-closed" size={16} color={colors.textSecondary} />
        )}
      </View>

      {/* Informations */}
      <View className="flex-1">
        <View className="flex-row items-center mb-1">
          <Text
            className="font-semibold text-base"
            style={{ color: level.is_unlocked ? colors.text : colors.textSecondary }}
          >
            {translate('social.lv')} {level.level}
          </Text>
          <View
            className="ml-2 px-2 py-0.5 rounded-full"
            style={{ backgroundColor: isActive ? colors.primary : colors.elevated }}
          >
            <Text
              className="text-xs font-bold"
              style={{ color: isActive ? colors.onPrimary : colors.textSecondary }}
            >
              {level.name}
            </Text>
          </View>
        </View>

        <Text
          className="text-sm mb-1"
          style={{ color: colors.textSecondary }}
        >
          {level.xp_required === 0
            ? translate('social.startingLevel')
            : translate('social.v0XpRequired', { v0: String(level.xp_required) })}
        </Text>

        {level.reward && (
          <View className="flex-row items-center mt-2 px-3 py-2 rounded-lg" style={{ backgroundColor: colors.elevated }}>
            <Ionicons name="gift" size={16} color="#F59E0B" />
            <Text className="text-[#F59E0B] text-xs ml-2 flex-1">{level.reward}</Text>
          </View>
        )}
      </View>
    </View>
  );
}
