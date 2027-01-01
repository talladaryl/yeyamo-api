import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
// Carte d'avis utilisateur
import { View, Text, TouchableOpacity, Image } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type { UserReview } from '@/features/profile/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface UserReviewCardProps {
  review: UserReview;
  onPress: () => void;
  onDelete?: () => void;
}

export function UserReviewCard({ review, onPress, onDelete }: UserReviewCardProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const formattedDate = localized.formatDate(new Date(review.created_at));

  return (
    <TouchableOpacity
      onPress={onPress}
      className="rounded-xl p-4 mb-3" style={{ backgroundColor: colors.card }}
      activeOpacity={0.7}
    >
      <View className="flex-row items-start mb-3">
        <Image
          source={{ uri: review.place.cover_photo_url }}
          className="w-16 h-16 rounded-lg"
          resizeMode="cover"
        />

        <View className="flex-1 ml-3">
          <Text className="font-semibold text-base" style={{ color: colors.text }} numberOfLines={1}>
            {review.place.name}
          </Text>
          <View className="flex-row items-center mt-1">
            {[1, 2, 3, 4, 5].map((star) => (
              <Ionicons
                key={star}
                name={star <= review.rating ? 'star' : 'star-outline'}
                size={14}
                color={star <= review.rating ? '#F59E0B' : colors.textSecondary}
              />
            ))}
            <Text className="text-[#F59E0B] text-sm ml-2 font-semibold">
              {review.rating.toFixed(1)}
            </Text>
          </View>
        </View>
      </View>

      <Text className="text-sm" style={{ color: colors.textSecondary }} numberOfLines={3}>
        {review.comment}
      </Text>

      <View className="flex-row items-center justify-between mt-3">
        <Text className="text-xs" style={{ color: colors.textSecondary }}>{formattedDate}</Text>
        {review.helpful_count > 0 && (
          <View className="flex-row items-center">
            <Ionicons name="thumbs-up-outline" size={12} color={colors.textSecondary} />
            <Text className="text-xs ml-1" style={{ color: colors.textSecondary }}>
              {review.helpful_count} {translate('profile.helpful')}{review.helpful_count > 1 ? 's' : ''}
            </Text>
          </View>
        )}
        {onDelete ? <TouchableOpacity onPress={onDelete} className="ml-auto"><Text className="text-xs font-semibold text-[#EF4444]">{translate('common.delete')}</Text></TouchableOpacity> : null}
      </View>
    </TouchableOpacity>
  );
}
