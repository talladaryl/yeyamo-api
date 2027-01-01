import { useTypedT } from '@/features/language/useT';
import { memo } from 'react';
import { View, Text, TouchableOpacity, useWindowDimensions } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { Icon } from '@/components/ui/Icon';
import { MediaImage } from '@/components/media/MediaImage';
import { mediaContentUrl } from '@/services/api/contracts';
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
  const translate = useTypedT();
  /**
   * C4 T3.1 : `media_url` est la MINIATURE quand elle existe ; une PHOTO retombe
   * sur son original, une VIDEO non -- son original n'est pas une image.
   *
   * <p>C6b M3. Le repli etait tenu par un etat local (`null` -> original ->
   * `'failed'`) qui ne repartait JAMAIS : une fois `'failed'`, la case restait
   * grise tant que la grille n'etait pas demontee, meme quand le serveur
   * repondait de nouveau. {@link MediaImage} tient desormais ce repli, indexe
   * sur le media : un echec dure le temps d'un affichage, pas celui d'une
   * session.</p>
   */
  const canRetryAsOriginal = publication.type !== 'video'
    && publication.type !== 'text'
    && Boolean(publication.media_id);
  const previewUrl = publication.media_url || null;
  const isTextTile = publication.type === 'text' || !previewUrl;
  return (
    <TouchableOpacity
      onPress={() => onPressPublication(publication)}
      className="p-0.5"
      style={{ width: itemSize, height: itemSize }}
      activeOpacity={0.78}
      accessibilityRole="button"
      accessibilityLabel={translate('profile.openPostV0', { v0: String(String(publication.id)) })}
    >
      {publication.type === 'text' ? (
        <View className="h-full w-full items-center justify-center bg-slate-800 p-3">
          <Ionicons name="document-text-outline" size={24} color="#FFFFFF" />
          <Text className="mt-1 text-center text-xs font-semibold text-white" numberOfLines={5}>{publication.caption?.trim() || translate('profile.textPost')}</Text>
        </View>
      ) : isTextTile ? (
        // The row exists but its file does not, or the thumbnail failed to
        // load: say which kind of media it was instead of showing a black tile.
        <View className="h-full w-full items-center justify-center" style={{ backgroundColor: '#1F1F1F' }}>
          <Icon library="feather" name={publication.type === 'video' ? 'play' : 'image'} size={24} color="#9CA3AF" />
        </View>
      ) : (
        <MediaImage
          mediaId={String(publication.media_id ?? publication.id)}
          uri={previewUrl}
          fallbackUri={canRetryAsOriginal ? mediaContentUrl(publication.media_id!) : null}
          kind="thumbnail"
          style={{ width: '100%', height: '100%' }}
          icon={publication.type === 'video' ? 'play' : 'image'}
          accessibilityLabel={translate('profile.postPreview')}
        />
      )}
      {/* C6c P3. L'épingle, en haut à GAUCHE : le coin droit porte déjà le
          marqueur vidéo et celui du carrousel. Même pastille plate que ces
          deux-là, rayon 12, aucun dégradé. */}
      {publication.pinned ? (
        <View className="absolute left-2 top-2 rounded-xl p-1" style={{ backgroundColor: 'rgba(0, 0, 0, 0.55)' }} accessibilityLabel={translate('profile.pinnedPost')}>
          <Icon library="feather" name="paperclip" size={16} color="#FFFFFF" />
        </View>
      ) : null}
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
