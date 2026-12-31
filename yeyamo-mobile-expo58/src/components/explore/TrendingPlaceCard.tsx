import { TouchableOpacity, Text, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import type { TrendingPlace } from '@/features/explore/types';
import { useState } from 'react';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDistanceFr } from '@/features/places/distance';
import { categoryLabel, placeCoverFallback } from '@/features/places/place-cover';
import { CardMediaStrip } from '@/components/explore/CardMediaStrip';
import { useT, useAppLanguage } from '@/features/language/useT';

/** La largeur de la carte, en points : `w-56` de Tailwind. */
const CARD_WIDTH = 224;

type TrendingPlaceCardProps = {
  place: TrendingPlace;
  onPress: () => void;
  /** F1.3 : la section qui porte cette carte est sous les yeux. */
  isVisible?: boolean;
  /** F1.3 : la liste défile sous le doigt. */
  isScrolling?: boolean;
};

export function TrendingPlaceCard({ place, onPress, isVisible = false, isScrolling = false }: TrendingPlaceCardProps) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const fallback = placeCoverFallback(place.category, colors, language);
  /* F1.3. Un appui long met le defilement en pause. */
  const [longPressing, setLongPressing] = useState(false);
  const mediaIds = place.media_ids ?? [];
  return (
    <TouchableOpacity
      onPress={onPress}
      onLongPress={() => setLongPressing(true)}
      onPressOut={() => setLongPressing(false)}
      delayLongPress={250}
      className="w-56 mr-4"
      activeOpacity={0.9}
    >
      <View className="overflow-hidden rounded-2xl" style={{ backgroundColor: colors.card }}>
        {mediaIds.length || place.image_url ? (
          /*
           * F1.3. La couverture d'abord, puis le reste de la galerie toutes les
           * 4 s, en fondu, avec une pastille « n/N ». Une seule image se comporte
           * exactement comme avant : rien ne defile, aucune pastille.
           */
          <CardMediaStrip
            mediaIds={mediaIds}
            fallbackUrl={place.image_url ?? null}
            width={CARD_WIDTH}
            height={148}
            isVisible={isVisible}
            isScrolling={isScrolling}
            longPressing={longPressing}
          />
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
          {[categoryLabel(place.category, language), place.city].filter(Boolean).join(' · ') || t('explore.lists.placeToDiscover')}
        </Text>
        
        <View className="flex-row items-center justify-between mt-2">
          {place.rating != null ? (
            <View className="flex-row items-center gap-1"><Icon library="ionicons" name="star" size={14} color="#F59E0B" /><Text className="text-xs" style={{ color: colors.text }}>{place.rating}</Text></View>
          ) : <View />}
          {/* F1.4. Même suppression qu'en `PlaceListItem` : la catégorie et la
              ville sont déjà sur la ligne au-dessus, et répéter un texte de
              remplissage en dessous n'apprend rien de plus. */}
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
