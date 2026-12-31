// Item de lieu dans une collection
import { View, Text, TouchableOpacity, Image } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type { CollectionPlace } from '@/features/collections/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAppLanguage } from '@/features/language/useT';
import { categoryLabel } from '@/features/places/place-cover';

interface CollectionPlaceItemProps {
  place: CollectionPlace;
  onPress: () => void;
  onTogglePriority?: () => void;
}

export function CollectionPlaceItem({ place, onPress, onTogglePriority }: CollectionPlaceItemProps) {
  const colors = useThemeStore((state) => state.colors);
  const language = useAppLanguage();
  return (
    <TouchableOpacity
      onPress={onPress}
      className="flex-row rounded-xl p-3 mb-3" style={{ backgroundColor: colors.card }}
      activeOpacity={0.7}
    >
      {/* Image */}
      <Image
        source={{ uri: place.cover_photo_url }}
        className="w-20 h-20 rounded-lg"
        resizeMode="cover"
      />

      {/* Informations */}
      <View className="flex-1 ml-3 justify-between">
        <View>
          <Text className="font-semibold text-base" style={{ color: colors.text }} numberOfLines={1}>
            {place.name}
          </Text>
          <Text className="text-sm" style={{ color: colors.textSecondary }} numberOfLines={1}>
            {categoryLabel(place.category, language)} • {place.city}
          </Text>
        </View>

        <View className="flex-row items-center">
          <Ionicons name="star" size={14} color="#F59E0B" />
          <Text className="text-sm ml-1" style={{ color: colors.text }}>
            {place.rating.toFixed(1)}
          </Text>
          <Text className="text-sm ml-1" style={{ color: colors.textSecondary }}>
            ({place.reviews_count} avis)
          </Text>
        </View>

        {place.added_at && (
          <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>
            Enregistré le {new Date(place.added_at).toLocaleDateString('fr-FR')}
          </Text>
        )}
      </View>

      {/* Flag priorité */}
      {onTogglePriority && (
        <TouchableOpacity onPress={onTogglePriority} className="ml-2 self-start">
          <Ionicons
            name={place.is_priority ? 'flag' : 'flag-outline'}
            size={20}
            color={place.is_priority ? '#EF4444' : colors.textSecondary}
          />
        </TouchableOpacity>
      )}
    </TouchableOpacity>
  );
}
