import { View, Text } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';

interface InfoItemProps {
  icon: string;
  iconLibrary?: 'ionicons' | 'material' | 'material-community';
  label: string;
  value: string;
}

export function InfoItem({ icon, iconLibrary = 'ionicons', label, value }: InfoItemProps) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="items-center flex-1">
      <View className="w-12 h-12 rounded-full items-center justify-center mb-2" style={{ backgroundColor: colors.card }}>
        <Icon library={iconLibrary} name={icon} size={20} color={colors.primary} />
      </View>
      <Text className="text-xs mb-1" style={{ color: colors.textSecondary }}>{label}</Text>
      <Text className="text-sm font-medium text-center" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}
