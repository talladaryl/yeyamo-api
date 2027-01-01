import { useState } from 'react';
import { ActivityIndicator, Alert, KeyboardAvoidingView, Modal, Platform, ScrollView, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { useCreateVerifiedReview, useReviewEligibility, type ReviewEligibilityReason, type ReviewTargetType } from '@/features/reviews/reviews.api';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

export function CreateVerifiedReviewSheet({ visible, targetType, targetId, onClose }: {
  visible: boolean;
  targetType: ReviewTargetType;
  targetId: string;
  onClose: () => void;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const create = useCreateVerifiedReview();
  const eligibility = useReviewEligibility(targetType, targetId, visible);
  const [rating, setRating] = useState(5);
  const [comment, setComment] = useState('');

  const submit = async () => {
    if (!eligibility.data?.eligible) return;
    try {
      await create.mutateAsync({ targetType, targetId, rating, comment: comment.trim() || undefined });
      setComment('');
      Alert.alert(t('reviews.published'), t('reviews.publishedBody'), [{ text: t('common.confirm'), onPress: onClose }]);
    } catch {
      Alert.alert(t('reviews.impossibleTitle'), t('reviews.eligibilityChanged'));
    }
  };

  const reason = eligibility.data && !eligibility.data.eligible ? eligibilityMessage(eligibility.data.reasonCode, t) : null;

  return <Modal visible={visible} animationType="slide" transparent onRequestClose={onClose}>
    <KeyboardAvoidingView className="flex-1 justify-end" behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
      <TouchableOpacity activeOpacity={1} onPress={onClose} className="absolute inset-0 bg-black/50" />
      <View className="max-h-[88%] rounded-t-3xl p-5" style={{ backgroundColor: colors.background }}>
        <ScrollView keyboardShouldPersistTaps="handled" keyboardDismissMode="interactive">
          <View className="flex-row items-center"><Text className="flex-1 text-2xl font-extrabold" style={{ color: colors.text }}>{t('reviews.yourReview')}</Text><TouchableOpacity onPress={onClose} className="h-10 w-10 items-center justify-center"><Icon name="close" size={24} color={colors.text} /></TouchableOpacity></View>
          {eligibility.isLoading ? <View className="items-center py-10"><ActivityIndicator color={colors.primary} /><Text className="mt-3 text-sm" style={{ color: colors.textSecondary }}>{t('reviews.checkingEligibility')}</Text></View> : null}
          {eligibility.isError ? <View className="py-8"><Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{t('reviews.eligibilityUnavailable')}</Text><TouchableOpacity onPress={() => void eligibility.refetch()} className="mt-4 self-center rounded-xl border px-4 py-3" style={{ borderColor: colors.primary }}><Text className="font-bold" style={{ color: colors.primary }}>{t('common.retry')}</Text></TouchableOpacity></View> : null}
          {reason ? <View className="py-8"><Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{reason}</Text></View> : null}
          {eligibility.data?.eligible ? <>
            <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>{t('reviews.onlyEligible')}</Text>
            <Text className="mt-7 text-sm font-bold" style={{ color: colors.text }}>{t('reviews.rating')}</Text>
            <View className="mt-3 flex-row">{[1, 2, 3, 4, 5].map((value) => <TouchableOpacity key={value} onPress={() => setRating(value)} className="mr-2 p-1" accessibilityLabel={t('reviews.stars', { count: value })}><Icon name={value <= rating ? 'star' : 'star-outline'} size={35} color="#F59E0B" /></TouchableOpacity>)}</View>
            <Text className="mt-7 text-sm font-bold" style={{ color: colors.text }}>{t('reviews.commentOptional')}</Text>
            <TextInput value={comment} onChangeText={setComment} multiline maxLength={5000} placeholder={t('reviews.placeholder')} placeholderTextColor={colors.textMuted} className="mt-3 min-h-36 rounded-2xl border p-4" style={{ borderColor: colors.border, color: colors.text, backgroundColor: colors.surface, textAlignVertical: 'top' }} />
            <Text className="mt-2 text-right text-xs" style={{ color: colors.textMuted }}>{comment.length}/5000</Text>
            <View className="mt-7"><Button label={t('reviews.publishVerified')} onPress={() => void submit()} isLoading={create.isPending} disabled={create.isPending} /></View>
          </> : null}
        </ScrollView>
      </View>
    </KeyboardAvoidingView>
  </Modal>;
}

/*
 * T2c. La table des messages etait figee en francais. Le CODE du serveur devient
 * la cle, et la fonction recoit le traducteur : elle est appelee depuis le
 * composant, donc elle n'a pas besoin de crochet.
 */
type Traducteur = ReturnType<typeof useT>;

function eligibilityMessage(reason: ReviewEligibilityReason, t: Traducteur): string {
  if (reason === 'ELIGIBLE') return '';
  const traduit = t(`reviews.reasons.${reason}`);
  // Une cle introuvable rend la cle elle-meme : c'est le signe d'un code que le
  // mobile ne connait pas encore, et on prefere alors la phrase generique.
  return traduit.startsWith('reviews.reasons.') ? t('reviews.eligibilityUnconfirmed') : traduit;
}
