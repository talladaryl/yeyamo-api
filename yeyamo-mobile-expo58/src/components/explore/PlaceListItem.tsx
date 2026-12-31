import { TouchableOpacity, Text, View } from 'react-native';
import { useState } from 'react';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT, useAppLanguage } from '@/features/language/useT';
import { categoryLabel } from '@/features/places/place-cover';
import { formatDistanceFr } from '@/features/places/distance';
import { CardMediaStrip } from '@/components/explore/CardMediaStrip';

export type PlaceListItemModel = {
  id: string | number;
  name: string;
  city?: string | null;
  image_url?: string | null;
  rating?: number | null;
  reviews_count?: number | null;
  distance_km?: number | null;
  /** F1.4 : remplace le texte de remplissage quand il n'y a pas encore de note. */
  /** T2b.1 : le SLUG quand le serveur l'envoie, le nom francais sinon. */
  category?: string | null;
  /** Le nom du serveur, repli d'affichage pour un slug inconnu. */
  categoryName?: string | null;
  /** F1.3 : la galerie, pour le défilement automatique de la carte. */
  media_ids?: string[];
};

type PlaceListItemProps = {
  place: PlaceListItemModel;
  onPress: () => void;
  onBookmark?: () => void;
  /** F1.3 : la section qui porte cette carte est sous les yeux. */
  isVisible?: boolean;
  /** F1.3 : la liste défile sous le doigt. */
  isScrolling?: boolean;
};

export function PlaceListItem({ place, onPress, onBookmark, isVisible = false, isScrolling = false }: PlaceListItemProps) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  /*
   * F1.3. Un appui long met le defilement en pause : la personne regarde la
   * carte, ce n'est pas le moment de changer son image sous son doigt.
   */
  const [longPressing, setLongPressing] = useState(false);
  return (
    <TouchableOpacity
      onLongPress={() => setLongPressing(true)}
      onPressOut={() => setLongPressing(false)}
      delayLongPress={250}
      onPress={onPress}
      className="mb-3 flex-row overflow-hidden rounded-2xl border"
      style={{ backgroundColor: colors.card, borderColor: colors.border }}
      activeOpacity={0.9}
    >
      {/*
        F1.3 et F1.4. La couverture d'abord, puis les autres images de la galerie
        toutes les 4 s, en fondu, avec une pastille « n/N ». L'image etait fixe,
        et P3 montrait meme une icone de repli pour un lieu qui a bien une
        couverture -- cause corrigee dans `basePlace`, qui la mettait a `null`.
        Aucun geste n'est capte ici : le balayage reste celui de la liste.
      */}
      <CardMediaStrip
        mediaIds={place.media_ids ?? []}
        fallbackUrl={place.image_url ?? null}
        width={120}
        height={120}
        isVisible={isVisible}
        isScrolling={isScrolling}
        longPressing={longPressing}
      />

      <View className="flex-1 p-3 justify-between">
        <View>
          <Text className="mb-1 text-base font-bold" style={{ color: colors.text }} numberOfLines={1}>
            {place.name}
          </Text>

          <View className="flex-row items-center gap-1 mb-2">
            <Icon library="ionicons" name="location" size={14} color={colors.textSecondary} />
            <Text className="text-xs" style={{ color: colors.textSecondary }}>{place.city}</Text>
          </View>
        </View>

        <View className="flex-row items-center justify-between">
          {/*
            F1.4. Le texte de remplissage affiché à la place d'une note absente
            est supprimé : il n'apprenait rien et occupait la place de ce qu'on
            sait vraiment. À sa place, la CATÉGORIE -- que le serveur transmet
            dans le résumé du lieu (`categoryName`) -- et rien du tout si elle
            manque aussi. La distance, elle, garde sa place à droite.

            Le texte retiré n'est pas recopié ici : un harnais qui vérifie sa
            disparition lirait ce commentaire et échouerait sur lui.
          */}
          {place.rating != null ? (
            <View className="flex-row items-center gap-1">
              <Icon library="ionicons" name="star" size={16} color="#F59E0B" />
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{place.rating}</Text>
              {place.reviews_count != null ? <Text className="text-xs" style={{ color: colors.textSecondary }}>({t('places.reviewsCount', { count: place.reviews_count })})</Text> : null}
            </View>
          ) : place.category ? (
            <Text className="text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{categoryLabel({ slug: place.category, name: place.categoryName ?? place.category }, language)}</Text>
          ) : <View />}
          {/* T2-B 5.1 : « a 2,4 km », pas « 2.4km ». Meme fonction partout. */}
          {formatDistanceFr(place.distance_km) ? <Text className="text-[#EF4444] text-sm font-semibold">{formatDistanceFr(place.distance_km)}</Text> : null}
        </View>
      </View>

      {onBookmark ? (
        <TouchableOpacity
          onPress={onBookmark}
          className="absolute top-3 right-3"
          activeOpacity={0.7}
        >
          <View className="bg-black/50 w-8 h-8 rounded-full items-center justify-center">
            <Icon library="ionicons" name="bookmark-outline" size={18} color="#FFFFFF" />
          </View>
        </TouchableOpacity>
      ) : null}
    </TouchableOpacity>
  );
}
