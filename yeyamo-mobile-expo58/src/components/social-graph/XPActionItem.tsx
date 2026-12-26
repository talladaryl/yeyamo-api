// Item d'action pour gagner des XP
import { View, Text } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type { XPAction } from '@/features/social-graph/types';
import { useAuthStore } from '@/features/auth/auth.store';
import { useThemeStore } from '@/features/theme/theme.store';

interface XPActionItemProps {
  action: XPAction;
}

export function XPActionItem({ action }: XPActionItemProps) {
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  if (!isDemo) return null;
  return (
    <View className="flex-row items-center py-4 border-b" style={{ borderColor: colors.border }}>
      {/* Icône */}
      <View className="w-10 h-10 rounded-full items-center justify-center mr-4" style={{ backgroundColor: colors.elevated }}>
        <Ionicons name={action.icon as any} size={20} color="#EF4444" />
      </View>

      {/* Description */}
      <View className="flex-1">
        <Text className="font-medium text-base" style={{ color: colors.text }}>{action.action}</Text>
        <Text className="text-sm mt-0.5" style={{ color: colors.textSecondary }}>{action.description}</Text>
      </View>

      {/* Récompense XP */}
      <View className="bg-[#EF4444]/10 px-3 py-1.5 rounded-full">
        <Text className="text-[#EF4444] font-bold text-sm">+{action.xp_reward} XP</Text>
      </View>
    </View>
  );
}
