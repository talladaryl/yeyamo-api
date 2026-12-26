import { TouchableOpacity, Text, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import type { TrendingPlace } from '@/features/explore/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDistanceFr } from '@/features/places/distance';
import { categoryLabel, placeCoverFallback } from '@/features/places/place-cover';

type TrendingPlaceCardProps = {
  place: TrendingPlace;
  onPress: () => void;
};

export function TrendingPlaceCard({ place, onPress }: TrendingPlaceCardProps) {
  const colors = useThemeStore((state) => state.colors);
  const fallback = placeCoverFallback(place.category, colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      className="w-56 mr-4"
      activeOpacity={0.9}
    >
      <View className="overflow-hidden rounded-2xl" style={{ backgroundColor: colors.card }}>
        {place.image_url ? (
          <Image source={{ uri: place.image_url }} style={{ width: '100%', height: 148 }} contentFit="cover" />
        ) : (
          /*
           * 3b.2 c (D2). Sans photo, le repli porte l'icone de la CATEGORIE :
           * l'epingle grise etait la meme pour un hotel et pour un restaurant,
           * et ne disait donc rien. Fond plat, jeton du theme, aucune image
           * telechargee.
           */
          <View
            className="h-[148px] items-center justify-center"
            style={{ backgroundColor: fallback.backgroundColor }}
            accessible
            accessibilityLabel={fallback.accessibilityLabel}
          >
            <Icon library="ionicons" name={fallback.icon} size={28} color={fallback.iconColor} />
          </View>
        )}
      </View>
      
      <View className="mt-3 px-1">
        <Text className="text-sm font-semibold" style={{ color: colors.text }} numberOfLines={1}>
          {place.name}
        </Text>
        {/* D2 : la carte porte le nom, la CATEGORIE et la localite. La
            categorie manquait : deux lieux de la meme ville etaient
            indistinguables. */}
        <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>
          {[categoryLabel(place.category), place.city].filter(Boolean).join(' · ') || 'Lieu à découvrir'}
        </Text>
        
        <View className="flex-row items-center justify-between mt-2">
          {place.rating != null ? (
            <View className="flex-row items-center gap-1"><Icon library="ionicons" name="star" size={14} color="#F59E0B" /><Text className="text-xs" style={{ color: colors.text }}>{place.rating}</Text></View>
          ) : <Text className="text-xs" style={{ color: colors.textSecondary }}>Informations à découvrir</Text>}
          {/* T2-B 5.1 : la distance s'ecrit en francais — « a 850 m », « a 2,4 km » —
              et non « 850m » ou « 2.4km », ce que la mise en forme ad hoc
              d'avant produisait. Une seule fonction la met en forme dans toute
              l'application. */}
          {formatDistanceFr(place.distance_km) ? <Text className="text-xs" style={{ color: colors.textSecondary }}>{formatDistanceFr(place.distance_km)}</Text> : null}
        </View>
      </View>
    </TouchableOpacity>
  );
}
