import { View, Text, TouchableOpacity } from 'react-native';
import { useThemeStore } from '@/features/theme/theme.store';

type StatItem = {
  label: string;
  value: string | number;
  onPress?: () => void;
};

type StatsRowProps = {
  stats: StatItem[];
};

export function StatsRow({ stats }: StatsRowProps) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-center justify-around py-4">
      {stats.map((stat, index) => {
        const content = (
          <View className="items-center" key={index}>
            <Text className="text-lg font-bold" style={{ color: colors.text }}>{stat.value}</Text>
            <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{stat.label}</Text>
          </View>
        );

        return stat.onPress ? (
          <TouchableOpacity key={index} onPress={stat.onPress} activeOpacity={0.7}>
            {content}
          </TouchableOpacity>
        ) : (
          content
        );
      })}
    </View>
  );
}
