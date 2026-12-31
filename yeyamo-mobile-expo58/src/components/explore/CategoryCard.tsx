import { TouchableOpacity, Text, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import type { Category } from '@/features/explore/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAppLanguage } from '@/features/language/useT';
import { categoryLabel } from '@/features/places/place-cover';

type CategoryCardProps = {
  category: Category;
  onPress: () => void;
};

export function CategoryCard({ category, onPress }: CategoryCardProps) {
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      className="items-center flex-1 px-0.5"
      activeOpacity={0.7}
    >
      <View className="mb-2 h-14 w-14 items-center justify-center rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
        <Icon
          library={category.iconLibrary}
          name={category.icon}
          size={28}
          color={colors.primary}
        />
      </View>
      <Text className="text-center text-[11px] leading-4" style={{ color: colors.text }} numberOfLines={2}>{categoryLabel(category, language)}</Text>
    </TouchableOpacity>
  );
}
