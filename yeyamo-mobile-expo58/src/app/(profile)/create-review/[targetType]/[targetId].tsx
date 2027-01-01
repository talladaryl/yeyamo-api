import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Alert, ScrollView, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { useCreateVerifiedReview, type ReviewTargetType } from '@/features/reviews/reviews.api';
import { useThemeStore } from '@/features/theme/theme.store';

const types: ReviewTargetType[] = ['PLACE', 'EXPERIENCE', 'EVENT', 'ARTISAN'];

export default function CreateReviewScreen() {
  const translate = useTypedT();
  const { targetType, targetId } = useLocalSearchParams<{ targetType: string; targetId: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const create = useCreateVerifiedReview();
  const [rating, setRating] = useState(5);
  const [comment, setComment] = useState('');
  const type = types.includes(targetType as ReviewTargetType) ? targetType as ReviewTargetType : null;
  const submit = async () => {
    if (!type || !targetId) return;
    try {
      await create.mutateAsync({ targetType: type, targetId, rating, comment: comment.trim() || undefined });
      Alert.alert(translate('reviews.published'), translate('reviews.publishedBody'), [{ text: translate('collections.gotIt'), onPress: () => router.back() }]);
    } catch (error) {
      Alert.alert(translate('reviews.impossibleTitle'), error instanceof Error ? error.message : translate('reviews.eligibilityUnconfirmed'));
    }
  };
  if (!type || !targetId) return <SafeScreen><View className="flex-1 items-center justify-center px-8"><Text style={{ color: colors.text }}>{translate('profile.invalidReviewTarget')}</Text></View></SafeScreen>;
  return <SafeScreen><Stack.Screen options={{ title: translate('events.leaveReview') }} /><ScrollView contentContainerStyle={{ padding: 20 }}><TouchableOpacity onPress={() => router.back()} className="mb-5 flex-row items-center"><Icon name="chevron-back" size={22} color={colors.text} /><Text className="ml-1 font-semibold" style={{ color: colors.text }}>{translate('common.back')}</Text></TouchableOpacity><Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{translate('reviews.yourReview')}</Text><Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>{translate('reviews.onlyEligible')}</Text><Text className="mt-7 text-sm font-bold" style={{ color: colors.text }}>{translate('reviews.rating')}</Text><View className="mt-3 flex-row">{[1, 2, 3, 4, 5].map((value) => <TouchableOpacity key={value} onPress={() => setRating(value)} className="mr-2 p-1" accessibilityLabel={translate('profile.v0StarV1', { v0: String(value), v1: String(value > 1 ? 's' : '') })}><Icon name={value <= rating ? 'star' : 'star-outline'} size={35} color="#F59E0B" /></TouchableOpacity>)}</View><Text className="mt-7 text-sm font-bold" style={{ color: colors.text }}>{translate('reviews.commentOptional')}</Text><TextInput value={comment} onChangeText={setComment} multiline maxLength={5000} placeholder={translate('reviews.placeholder')} placeholderTextColor={colors.textMuted} className="mt-3 min-h-36 rounded-2xl border p-4" style={{ borderColor: colors.border, color: colors.text, backgroundColor: colors.surface, textAlignVertical: 'top' }} /><Text className="mt-2 text-right text-xs" style={{ color: colors.textMuted }}>{comment.length}/5000</Text><View className="mt-7"><Button label={translate('reviews.publishVerified')} onPress={() => void submit()} isLoading={create.isPending} disabled={create.isPending} /></View></ScrollView></SafeScreen>;
}
