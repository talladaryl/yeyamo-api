import { useTypedT } from '@/features/language/useT';
import { useEffect, useState } from 'react';
import { Alert, Modal, Pressable, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Icon } from '@/components/ui/Icon';
import { moderationApi, type ReportReason, type ReportTargetType } from '@/features/interactions/moderation.api';
import { getUserMessage } from '@/services/api/errors';
import { traceInteractionRuntime } from '@/features/social/social.runtime-trace';
import type { FeedPost } from '@/features/feed/types';

/**
 * Sous-ensemble de `ReportReason` (moderation-trust-service) applicable a une
 * publication du Feed. Les motifs reserves aux oeuvres, aux artisans et aux
 * reclamations juridiques (`COUNTERFEIT_ARTWORK`, `FALSE_AUTHENTICITY`,
 * `PLAGIARISM`, `COPYRIGHT_INFRINGEMENT`, `MISLEADING_HISTORY`,
 * `COMMUNITY_RESTRICTED_CONTENT`) sont exclus : ils ciblent d'autres
 * `TargetType` et n'ont pas de sens sur un `POST`.
 */
function getPostReportReasons(translate: ReturnType<typeof useTypedT>): { reason: ReportReason; label: string }[] {
  return [
  { reason: 'SPAM', label: translate('feed.spamOrRepetitiveContent') },
  { reason: 'HARASSMENT', label: translate('feed.harassment') },
  { reason: 'HATE_SPEECH', label: translate('feed.hateSpeech') },
  { reason: 'VIOLENCE', label: translate('feed.violentContent') },
  { reason: 'NUDITY', label: translate('feed.nudityOrSexualContent') },
  { reason: 'FRAUD', label: translate('feed.scamOrFraud') },
  { reason: 'MISINFORMATION', label: translate('feed.misinformation') },
  { reason: 'COPYRIGHT', label: translate('feed.copyrightInfringement') },
  { reason: 'PERSONAL_DATA', label: translate('feed.exposedPersonalDetails') },
  { reason: 'NO_CONSENT', label: translate('feed.postedWithoutMyConsent') },
  { reason: 'SACRED_CONTENT', label: translate('feed.sacredOrSensitiveContent') },
  { reason: 'CULTURAL_MISREPRESENTATION', label: translate('feed.culturalMisrepresentation') },
  { reason: 'OTHER', label: translate('feed.otherReason') },
];
}

type FeedReportSheetProps = {
  visible: boolean;
  post?: FeedPost | null;
  /**
   * C6b-2 S4. Une cible explicite, pour signaler autre chose qu'une publication
   * du fil -- une story, par exemple. Les memes motifs, le meme endpoint, la
   * meme feuille : aucun second systeme de signalement.
   */
  target?: { type: ReportTargetType; id: string; heading?: string } | null;
  onClose: () => void;
};

/**
 * Choix du motif puis envoi reel a `POST /api/v1/moderation/reports`.
 *
 * <p>L'action « Signaler » du Feed se contentait d'un `Alert` de remerciement
 * sans aucun appel reseau : l'application affirmait a l'utilisateur qu'un
 * signalement avait ete pris en compte alors que rien n'etait envoye
 * (cf. RAPPORT_15, constat 12).</p>
 */
export function FeedReportSheet({ visible, post, target, onClose }: FeedReportSheetProps) {
  const translate = useTypedT();
  const POST_REPORT_REASONS = getPostReportReasons(translate);
  const [pendingReason, setPendingReason] = useState<ReportReason | null>(null);

  // Une feuille rouverte sur une autre publication ne doit pas heriter de
  // l'etat « envoi en cours » de la precedente.
  useEffect(() => {
    if (!visible) setPendingReason(null);
  }, [visible]);

  const resolved = post
    ? { type: 'POST' as ReportTargetType, id: String(post.id), heading: translate('feed.reportThisPost') }
    : target
      ? { type: target.type, id: String(target.id), heading: target.heading ?? translate('feed.reportThisContent') }
      : null;
  if (!resolved) return null;

  const postId = resolved.id;

  const submit = async (reason: ReportReason) => {
    if (pendingReason) return;
    setPendingReason(reason);
    traceInteractionRuntime('REPORT_REQUEST', { flow: 'report', postId, targetType: resolved.type, reason });
    try {
      await moderationApi.createReport({ targetType: resolved.type, targetId: postId, reason });
      traceInteractionRuntime('REPORT_RESPONSE', { flow: 'report', postId, reason, status: 201 });
      setPendingReason(null);
      onClose();
      // Message de confirmation uniquement apres une reponse 2xx. Le libelle du
      // fil ne change pas ; une autre cible porte celui demande en S4.
      Alert.alert(translate('feed.report'), resolved.type === 'POST'
        ? translate('feed.thankYouWellReviewThisPost')
        : translate('feed.thanksYourReportHasBeenSent'));
    } catch (error) {
      traceInteractionRuntime('REPORT_ERROR', { flow: 'report', postId, reason });
      setPendingReason(null);
      Alert.alert(translate('places.reportFailed'), getUserMessage(error));
    }
  };

  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable
          className="absolute inset-0 bg-black/45"
          onPress={onClose}
          accessibilityLabel={translate('feed.closeReport')}
        />
        <SafeAreaView edges={['bottom']} className="overflow-hidden rounded-t-[28px] bg-[#191919]">
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full bg-white/30" />
            <Text className="mt-3 text-[15px] font-extrabold text-white">{resolved.heading}</Text>
            <Text className="mt-1 px-8 text-center text-xs text-white/55">
              {translate('feed.chooseTheMostRelevantReason')}
            </Text>
          </View>

          <ScrollView className="max-h-96" contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 18 }}>
            {POST_REPORT_REASONS.map(({ reason, label }) => {
              const isPending = pendingReason === reason;
              const isDisabled = pendingReason !== null;
              return (
                <TouchableOpacity
                  key={reason}
                  onPress={() => void submit(reason)}
                  disabled={isDisabled}
                  activeOpacity={0.75}
                  className="mt-2 min-h-12 flex-row items-center justify-between rounded-xl bg-white/[0.07] px-4 py-3"
                  style={{ opacity: isDisabled && !isPending ? 0.4 : 1 }}
                  accessibilityRole="button"
                  accessibilityLabel={translate('feed.reportV0', { v0: String(label) })}
                  accessibilityState={{ disabled: isDisabled, busy: isPending }}
                >
                  <Text className="flex-1 pr-3 text-sm font-semibold text-white">{label}</Text>
                  <Icon
                    library="ionicons"
                    name={isPending ? 'hourglass-outline' : 'chevron-forward'}
                    size={18}
                    color="#FFFFFF"
                  />
                </TouchableOpacity>
              );
            })}
          </ScrollView>

          <TouchableOpacity
            onPress={onClose}
            disabled={pendingReason !== null}
            activeOpacity={0.75}
            className="mx-4 mb-4 min-h-12 items-center justify-center rounded-xl bg-white/10"
            style={{ opacity: pendingReason !== null ? 0.4 : 1 }}
            accessibilityRole="button"
            accessibilityLabel={translate('feed.cancelReport')}
          >
            <Text className="text-sm font-extrabold text-white">{translate('common.cancel')}</Text>
          </TouchableOpacity>
        </SafeAreaView>
      </View>
    </Modal>
  );
}
