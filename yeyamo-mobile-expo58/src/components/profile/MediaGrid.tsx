import { useTypedT } from '@/features/language/useT';
import { View, Text, TouchableOpacity, useWindowDimensions } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { formatCount } from '@/utils/format';
import type { ProfilePost } from '@/features/profile/types';
import type { EntityId } from '@/types/api.types';

type MediaGridProps = {
  posts: ProfilePost[];
  onPostPress: (postId: EntityId) => void;
};

export function MediaGrid({ posts, onPostPress }: MediaGridProps) {
  const translate = useTypedT();
  const { width } = useWindowDimensions();
  const itemSize = (width - 4) / 3;
  return (
    <View className="flex-row flex-wrap" style={{ gap: 2 }}>
      {posts.map((item) => (
        <TouchableOpacity
          key={item.id}
          onPress={() => onPostPress(item.id)}
          activeOpacity={0.9}
          style={{ width: itemSize, height: itemSize }}
        >
          {item.type === 'text' ? (
            <View className="h-full w-full items-center justify-center bg-[#171717] p-3">
              <Text className="text-center text-xs font-semibold leading-4 text-white" numberOfLines={5}>{item.caption || translate('profile.textPost')}</Text>
            </View>
          ) : (
            <Image
              source={{ uri: item.thumbnail_url }}
              style={{ width: '100%', height: '100%' }}
              contentFit="cover"
            />
          )}

          {/* Video indicator */}
          {item.type === 'video' && (
            <View className="absolute top-2 right-2">
              <Icon library="ionicons" name="play" size={20} color="#FFFFFF" />
            </View>
          )}

          {/* Carousel indicator */}
          {item.type === 'carousel' && (
            <View className="absolute top-2 right-2">
              <Icon library="ionicons" name="copy-outline" size={18} color="#FFFFFF" />
            </View>
          )}

          {/* Stats overlay */}
          <View className="absolute bottom-0 left-0 right-0 bg-gradient-to-t from-black/60 to-transparent p-2 flex-row items-center gap-3">
            <View className="flex-row items-center gap-1">
              <Icon library="ionicons" name="heart" size={16} color="#FFFFFF" />
              <Text className="text-white text-xs font-semibold">
                {formatCount(item.likes_count)}
              </Text>
            </View>
            <View className="flex-row items-center gap-1">
              <Icon library="ionicons" name="eye-outline" size={14} color="#FFFFFF" />
              <Text className="text-white text-xs font-semibold">
                {formatCount(item.views_count)}
              </Text>
            </View>
          </View>
        </TouchableOpacity>
      ))}
    </View>
  );
}
