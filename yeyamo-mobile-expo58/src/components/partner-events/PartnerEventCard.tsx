import { useTypedT } from '@/features/language/useT';
import { Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime } from '@/features/partner-shared/douala-time';
import type { PartnerEventStatus, PartnerEventSummary } from '@/features/partner-events/partner-events.types';

/**
 * Comment chaque état se dit au partenaire.
 *
 * <p>`presentedStatus` vaut `COMPLETED` pour un événement publié dont la fin est
 * passée : l'état est déduit à la lecture par event-service, rien ne l'écrit en base.
 * Les états que le partenaire ne provoque jamais (`PENDING`, `SUSPENDED`…) gardent une
 * formulation compréhensible plutôt qu'un code.</p>
 */
function getStatusLabel(translate: ReturnType<typeof useTypedT>): Record<PartnerEventStatus, string> {
  return {
  DRAFT: translate('partner.draft'),
  PENDING: translate('profile.pending'),
  PENDING_REVIEW: translate('partnerEvents.underReview'),
  PUBLISHED: translate('partner.published'),
  SUSPENDED: translate('partnerEvents.suspended'),
  REJECTED: translate('partnerEvents.rejected'),
  ARCHIVED: translate('partnerEvents.archived'),
  CANCELLED: translate('partner.canceled'),
  COMPLETED: translate('explore.recipe.finished'),
};
}

export function PartnerEventCard({ event, onPress }: { event: PartnerEventSummary; onPress: () => void }) {
  const translate = useTypedT();
  const STATUS_LABEL = getStatusLabel(translate);
  const colors = useThemeStore((state) => state.colors);
  const status = STATUS_LABEL[event.presentedStatus] ?? STATUS_LABEL[event.status];
  const published = event.presentedStatus === 'PUBLISHED';
  const cancelled = event.presentedStatus === 'CANCELLED' || event.presentedStatus === 'REJECTED';

  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={`${event.title}, ${status}`}
      className="mb-4 overflow-hidden"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
        {event.coverMediaId ? (
          <Image
            source={{ uri: mediaContentUrl(event.coverMediaId) }}
            style={{ width: '100%', height: '100%' }}
            contentFit="cover"
            transition={150}
          />
        ) : (
          <View className="flex-1 items-center justify-center">
            <Icon library="feather" name="image" size={26} color={colors.textMuted} />
          </View>
        )}
        <View
          className="absolute right-3 top-3 px-2.5 py-1"
          style={{
            borderRadius: 12,
            backgroundColor: cancelled ? colors.dangerSoft : published ? '#DCFCE7' : colors.surfaceGlassStrong,
          }}
        >
          <Text
            className="text-[11px] font-bold"
            style={{ color: cancelled ? colors.danger : published ? '#15803D' : colors.text }}
          >
            {status}
          </Text>
        </View>
      </View>

      <View className="p-3.5">
        <Text className="text-base font-bold" numberOfLines={2} style={{ color: colors.text }}>{event.title}</Text>
        <View className="mt-2 flex-row items-center">
          <Icon library="feather" name="calendar" size={13} color={colors.textSecondary} />
          <Text className="ml-2 text-xs" style={{ color: colors.textSecondary }}>
            {formatDoualaDateTime(event.startAt)}
          </Text>
        </View>
        <View className="mt-1 flex-row items-center">
          <Icon library="feather" name="map-pin" size={13} color={colors.textSecondary} />
          <Text className="ml-2 flex-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {event.locationName ?? translate('booking.placeToBeConfirmed')}
          </Text>
        </View>
        {/* `soldCount` a null : la billetterie n'a pas repondu. Mieux vaut ne rien
            annoncer qu'un zero qui ferait croire a une absence de vente. */}
        {event.soldCount !== null ? (
          <Text className="mt-2 text-xs font-semibold" style={{ color: colors.text }}>
            {event.capacity ? translate('partner.v0V1Sold', { v0: String(event.soldCount), v1: String(event.capacity) }) : translate('partner.v0Sold', { v0: String(event.soldCount) })}
          </Text>
        ) : null}
      </View>
    </TouchableOpacity>
  );
}
