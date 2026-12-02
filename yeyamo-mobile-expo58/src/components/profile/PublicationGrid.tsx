import { memo, useState } from 'react';
import { View, Text, TouchableOpacity, Image, useWindowDimensions } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { Icon } from '@/components/ui/Icon';
import type { UserPublication } from '@/features/profile/types';

interface PublicationGridProps {
  publications: UserPublication[];
  onPressPublication: (publication: UserPublication) => void;
}

interface PublicationGridItemProps {
  publication: UserPublication;
  itemSize: number;
  onPressPublication: (publication: UserPublication) => void;
}

const PublicationGridItem = memo(function PublicationGridItem({ publication, itemSize, onPressPublication }: PublicationGridItemProps) {
  const hasPreview = Boolean(publication.media_url);
  const [mediaFailed, setMediaFailed] = useState(false);
  const isTextTile = publication.type === 'text' || !hasPreview || mediaFailed;
  return (
    <TouchableOpacity
      onPress={() => onPressPublication(publication)}
      className="p-0.5"
      style={{ width: itemSize, height: itemSize }}
      activeOpacity={0.78}
      accessibilityRole="button"
      accessibilityLabel={`Ouvrir la publication ${String(publication.id)}`}
    >
      {publication.type === 'text' ? (
        <View className="h-full w-full items-center justify-center bg-slate-800 p-3">
          <Ionicons name="document-text-outline" size={24} color="#FFFFFF" />
          <Text className="mt-1 text-center text-xs font-semibold text-white" numberOfLines={5}>{publication.caption?.trim() || 'Publication texte'}</Text>
        </View>
      ) : isTextTile ? (
        // The row exists but its file does not, or the thumbnail failed to
        // load: say which kind of media it was instead of showing a black tile.
        <View className="h-full w-full items-center justify-center" style={{ backgroundColor: '#1F1F1F' }}>
          <Icon library="feather" name={publication.type === 'video' ? 'play' : 'image'} size={24} color="#9CA3AF" />
        </View>
      ) : (
        <Image source={{ uri: publication.media_url }} className="h-full w-full" resizeMode="cover" onError={() => setMediaFailed(true)} />
      )}
      {publication.type === 'video' ? <View className="absolute right-2 top-2"><Ionicons name="play-circle" size={21} color="#FFFFFF" /></View> : null}
      {/* Several media: the tile still shows the first one, with a marker.
          Feather's "layers" is the glyph Lucide's <Layers /> is derived from,
          and @expo/vector-icons is already a dependency of this project. */}
      {publication.type === 'carousel' ? <View className="absolute right-2 top-2 rounded-xl p-1" style={{ backgroundColor: 'rgba(0, 0, 0, 0.55)' }}><Icon library="feather" name="layers" size={16} color="#FFFFFF" /></View> : null}
      {publication.likes_count > 0 || publication.views_count > 0 ? <View className="absolute bottom-2 left-2 flex-row items-center gap-2 rounded-full bg-black/60 px-2 py-1">
        <View className="flex-row items-center gap-1"><Ionicons name="heart" size={12} color="#FFFFFF" /><Text className="text-xs font-semibold text-white">{publication.likes_count}</Text></View>
        <View className="flex-row items-center gap-1"><Ionicons name="eye-outline" size={13} color="#FFFFFF" /><Text className="text-xs font-semibold text-white">{publication.views_count}</Text></View>
      </View> : null}
    </TouchableOpacity>
  );
});

/** A compact fixed 3-column grid. Its parent owns vertical scrolling, avoiding nested lists. */
export function PublicationGrid({ publications, onPressPublication }: PublicationGridProps) {
  const { width } = useWindowDimensions();
  const itemSize = (width - 4) / 3;
  return <View className="flex-row flex-wrap">{publications.map((publication) => <PublicationGridItem key={String(publication.id)} publication={publication} itemSize={itemSize} onPressPublication={onPressPublication} />)}</View>;
}
