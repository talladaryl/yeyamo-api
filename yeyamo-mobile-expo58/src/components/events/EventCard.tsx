import { useTypedT } from '@/features/language/useT';
import { View, Text, TouchableOpacity } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { VideoPlayBadge } from '@/components/media/VideoPlayBadge';
import { useThemeStore } from '@/features/theme/theme.store';
import type { EntityId } from '@/types/api.types';

interface EventCardProps {
  id: EntityId;
  title: string;
  date: string;
  location?: string | null;
  city?: string | null;
  imageUrl: string | null;
  /**
   * F2.2. `'VIDEO'` quand la couverture est une video.
   *
   * <p>Dans Explorer, une video s'affiche en MINIATURE avec le badge de lecture :
   * elle ne s'y lit pas. Plusieurs lecteurs ouverts dans une liste tiendraient
   * autant de decodeurs sur le telephone, et c'est dans le FIL que la lecture a
   * lieu.</p>
   *
   * <p>Facultatif : absent, aucun badge -- le comportement d'avant.</p>
   */
  coverMediaType?: string | null;
  isSaved?: boolean;
  onPress: () => void;
  onSavePress?: () => void;
}

export function EventCard({
  title,
  date,
  location,
  city,
  imageUrl,
  coverMediaType,
  isSaved,
  onPress,
  onSavePress,
}: EventCardProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);

  return (
    <TouchableOpacity
      onPress={onPress}
      activeOpacity={0.9}
      className="rounded-2xl overflow-hidden mb-4 border"
      style={{ backgroundColor: colors.card, borderColor: colors.border }}
    >
      <View className="relative">
        {imageUrl ? (
          <Image
            source={{ uri: imageUrl }}
            style={{ width: '100%', height: 160 }}
            contentFit="cover"
          />
        ) : (
          <View className="w-full h-40 items-center justify-center" style={{ backgroundColor: colors.elevated }}>
            <Icon library="ionicons" name="calendar" size={48} color={colors.textSecondary} />
          </View>
        )}

        {/*
          F2.2. Le badge de lecture, posé sur la miniature d'une couverture vidéo.
          Il ne ment pas : il n'apparaît que lorsque le serveur a dit que c'EST une
          vidéo, jamais par défaut.
        */}
        {coverMediaType === 'VIDEO' && imageUrl ? <VideoPlayBadge /> : null}
        
        {onSavePress ? (
          <TouchableOpacity
            onPress={onSavePress}
            className="absolute top-3 right-3 bg-black/60 w-9 h-9 rounded-full items-center justify-center"
            activeOpacity={0.7}
            // T2-D 2.1. 36 de dessin, 44 de cible : la même règle que le bouton
            // d'action partagé, appliquée à un contrôle sans libellé.
            hitSlop={{ top: 4, bottom: 4, left: 4, right: 4 }}
            accessibilityRole="button"
            accessibilityLabel={isSaved ? translate('experiences.removeFromFavorites') : translate('common.addFavorite')}
          >
            <Icon
              library="ionicons"
              name={isSaved ? 'bookmark' : 'bookmark-outline'}
              size={18}
              color="#FFFFFF"
            />
          </TouchableOpacity>
        ) : null}
      </View>

      <View className="p-4">
        <Text className="text-base font-semibold mb-2" style={{ color: colors.text }} numberOfLines={2}>
          {title}
        </Text>
        
        <View className="flex-row items-center gap-1 mb-1">
          <Icon library="ionicons" name="calendar-outline" size={14} color={colors.textSecondary} />
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{date}</Text>
        </View>
        
        {location ? <View className="flex-row items-center gap-1"><Icon library="ionicons" name="location-outline" size={14} color={colors.textSecondary} /><Text className="text-xs" style={{ color: colors.textSecondary }}>{location}</Text></View> : null}
      </View>
    </TouchableOpacity>
  );
}
