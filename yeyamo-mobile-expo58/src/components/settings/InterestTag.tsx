import { View, Text, TouchableOpacity } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';

interface InterestTagProps {
  label: string;
  onRemove: () => void;
}

export function InterestTag({ label, onRemove }: InterestTagProps) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-center rounded-full px-3 py-2" style={{ backgroundColor: colors.elevated }}>
      <Text className="text-sm font-medium mr-2" style={{ color: colors.text }}>{label}</Text>
      <TouchableOpacity onPress={onRemove} activeOpacity={0.7}>
        <Ionicons name="close-circle" size={18} color="#EF4444" />
      </TouchableOpacity>
    </View>
  );
}
