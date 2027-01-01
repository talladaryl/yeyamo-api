import { useTypedT } from '@/features/language/useT';
import { useCallback, useMemo, useState } from 'react';
import { Dimensions, Share, TouchableOpacity, View, Text } from 'react-native';
import { useRouter } from 'expo-router';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { traceFeedRuntime } from '@/features/social/social.runtime-trace';
import { formatCount } from '@/utils/format';
import { useLikePost } from '@/features/feed/useFeed';
import { postShareUrl } from '@/features/feed/feed.share';
import type { FeedPost } from '@/features/feed/types';

const { height: SCREEN_HEIGHT, width: SCREEN_WIDTH } = Dimensions.get('window');

interface VideoCardProps {
  post: FeedPost;
  isActive: boolean;
}

export function VideoCard({ post, isActive }: VideoCardProps) {
  const translate = useTypedT();
  const router = useRouter();
  const carouselItems = useMemo<CarouselMediaItem[]>(
    () => post.media.map((media) => ({
      id: String(media.id),
      type: media.type,
      url: media.url,
      thumbnailUrl: media.thumbnail_url,
    })),
    [post.media],
  );
  const isVideo = post.type === 'video';

  const { mutate: toggleLike } = useLikePost();
  const [muted, setMuted] = useState(false);

  const handleMute = useCallback(() => {
    setMuted((m) => !m);
  }, []);

  const handleLike = useCallback(() => {
    toggleLike({ postId: post.id, isLiked: post.is_liked });
  }, [post.id, post.is_liked, toggleLike]);

  const handleShare = useCallback(() => {
    void Share.share({
      title: 'Yeyamo',
      message: translate('feed.discoverThisPostOnYeyamoV0', { v0: String(postShareUrl(post.id)) }),
      url: postShareUrl(post.id),
    }).catch(() => undefined);
  }, [translate, post.id]);

  return (
    <View style={{ width: SCREEN_WIDTH, height: SCREEN_HEIGHT }}>
      {/* Media — every attachment of the publication, not only the first */}
      <MediaCarousel
        items={carouselItems}
        width={SCREEN_WIDTH}
        height={SCREEN_HEIGHT}
        isActive={isActive}
        muted={muted}
        indicatorBottomInset={112}
        onIndexChange={(index) => traceFeedRuntime('CAROUSEL_PAGE_CHANGE', { postId: String(post.id), index, total: carouselItems.length })}
      />

      {/* Overlay gradient hint */}
      <View className="absolute bottom-0 left-0 right-0 h-2/3 bg-gradient-to-t from-black/70 to-transparent pointer-events-none" />

      {/* Right action bar */}
      <View className="absolute right-3 bottom-28 gap-6 items-center">
        <ActionButton
          icon={post.is_liked ? 'heart' : 'heart-outline'}
          color={post.is_liked ? '#EF4444' : '#FFFFFF'}
          count={formatCount(post.likes_count)}
          onPress={handleLike}
        />
        <ActionButton icon="chatbubble-outline" count={formatCount(post.comments_count)} onPress={() => router.push(`/(post)/${post.id}/comments`)} />
        <ActionButton icon="paper-plane-outline" count={formatCount(post.shares_count)} onPress={handleShare} />
        {isVideo && (
          <ActionButton icon={muted ? 'volume-mute-outline' : 'volume-high-outline'} onPress={handleMute} />
        )}
      </View>

      {/* Bottom author info */}
      <View className="absolute bottom-6 left-4 right-16 gap-2">
        <View className="flex-row items-center gap-2">
          <Avatar
            uri={post.author.avatar_url}
            displayName={post.author.display_name}
            size={36}
          />
          <Text className="text-white font-semibold text-sm">
            {post.author.display_name}
          </Text>
        </View>
        {post.caption ? (
          <Text className="text-white text-sm leading-5" numberOfLines={2}>
            {post.caption}
          </Text>
        ) : null}
        {post.place_tag ? (
          <View className="flex-row items-center gap-1">
            <Icon name="location-outline" size={12} color="#A1A1AA" />
            <Text className="text-[#A1A1AA] text-xs">{post.place_tag.name}</Text>
          </View>
        ) : null}
      </View>
    </View>
  );
}

function ActionButton({
  icon,
  color = '#FFFFFF',
  count,
  onPress,
}: {
  icon: string;
  color?: string;
  count?: string;
  onPress: () => void;
}) {
  return (
    <TouchableOpacity onPress={onPress} className="items-center gap-1" activeOpacity={0.7}>
      <Icon name={icon} size={28} color={color} />
      {count ? (
        <Text className="text-white text-xs font-medium">{count}</Text>
      ) : null}
    </TouchableOpacity>
  );
}
