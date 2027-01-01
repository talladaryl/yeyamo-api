import { useTypedT } from '@/features/language/useT';
import { useEffect, useRef } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  usePartnerOffer,
  usePublishOffer,
  useUnpublishOffer,
} from '@/features/partner-offers/usePartnerOffers';
import { useOfferSlots } from '@/features/partner-offers/useSlots';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import { depositAmount } from '@/features/offers/deposit';
import { CANCELLATION_WINDOW_LABEL } from '@/features/partner-offers/partner-offers.types';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

export default function PartnerOfferDetailScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string; published?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const offer = usePartnerOffer(offerId);
  const slots = useOfferSlots(offerId);
  const publish = usePublishOffer(offerId);
  const unpublish = useUnpublishOffer(offerId);

  // La confirmation de publication n'est montree qu'une fois, au retour de la creation.
  const confirmed = useRef(false);
  useEffect(() => {
    if (params.published !== '1' || confirmed.current) return;
    confirmed.current = true;
    Alert.alert(translate('partner.offerPublished'), translate('partner.yourOfferIsNowVisibleAndOpen'));
  }, [translate, params.published]);

  if (offer.isPending) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View>
      </SafeScreen>
    );
  }

  if (!offer.data) {
    return (
      <SafeScreen>
        <Header title={translate('offers.offer')} onBack={() => router.back()} />
        <View className="flex-1 items-center justify-center px-8">
          <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>
            {getUserMessage(offer.error)}
          </Text>
          <View className="mt-5 w-48">
            <Button label={translate('common.retry')} variant="outline" onPress={() => void offer.refetch()} />
          </View>
        </View>
      </SafeScreen>
    );
  }

  const detail = offer.data;
  const table = detail.kind === 'TABLE';
  const draft = detail.status === 'DRAFT';
  const published = detail.status === 'PUBLISHED';
  const upcoming = (slots.data ?? [])
    .filter((slot) => new Date(slot.startsAt).getTime() > Date.now())
    .slice(0, 4);

  const act = async (action: 'publish' | 'unpublish') => {
    try {
      if (action === 'publish') await publish.mutateAsync();
      else await unpublish.mutateAsync();
    } catch (error) {
      const normalized = normalizeApiError(error);
      if (normalized.code === 'OFFER_PUBLISH_REQUIREMENTS_MISSING') {
        const missing = normalized.missingRequirements ?? [];
        Alert.alert(translate('create.couldntPublish'), missing.includes('MEDIA') && missing.includes('SLOT')
          ? translate('partner.addAtLeastOneUpcomingSlotAnd')
          : missing.includes('MEDIA') ? translate('partner.addAtLeastOnePhoto') : translate('partner.addAtLeastOneUpcomingTimeSlot2'));
        return;
      }
      Alert.alert(translate('adventure.actionFailedTitle'), getUserMessage(normalized));
    }
  };

  return (
    <SafeScreen>
      <Header title={detail.title} onBack={() => router.back()} />
      <ScrollView contentContainerStyle={{ paddingBottom: 40 }}>
        <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
          {detail.coverMediaId ? (
            <Image source={{ uri: mediaContentUrl(detail.coverMediaId) }} style={{ width: '100%', height: '100%' }} contentFit="cover" />
          ) : (
            <View className="flex-1 items-center justify-center">
              <Icon library="feather" name="image" size={28} color={colors.textMuted} />
            </View>
          )}
        </View>

        <View className="px-4 pt-4">
          <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>
            {table ? translate('offers.table') : translate('auth.partnerScreen.activity')}
          </Text>
          <Text className="mt-1 text-xl font-extrabold" style={{ color: colors.text }}>{detail.title}</Text>
          <View className="mt-2 flex-row items-center">
            <Icon library="feather" name="map-pin" size={14} color={colors.textSecondary} />
            <Text className="ml-2 flex-1 text-xs" style={{ color: colors.textSecondary }}>
              {detail.locationName ?? translate('booking.placeToBeConfirmed')}
              {detail.locationAddress ? ` · ${detail.locationAddress}` : ''}
            </Text>
          </View>
          <Text className="mt-2 text-xs font-bold" style={{ color: published ? '#15803D' : colors.textMuted }}>
            {draft ? translate('partner.draft') : published ? translate('partner.published2') : translate('partner.archived')}
          </Text>

          {detail.proposedPlaceStatus === 'PENDING' ? (
            <View className="mt-3 flex-row items-center p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
              <Icon library="feather" name="clock" size={16} color={colors.textSecondary} />
              <Text className="ml-2 flex-1 text-xs" style={{ color: colors.text }}>
                {translate('partner.yeyamoIsVerifyingThePlaceYourOffer')}
              </Text>
            </View>
          ) : null}
          {detail.proposedPlaceStatus === 'REJECTED' ? (
            <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
              <Text className="text-xs" style={{ color: colors.text }}>
                {translate('partner.theProposedPlaceWasntAddedToThe2')}
              </Text>
            </View>
          ) : null}

          {/* Les conditions, telles que l'acheteur les lit. */}
          <View className="mt-5 p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
            <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('partner.terms')}</Text>
            <Text className="mt-2 text-sm" style={{ color: colors.text }}>
              {detail.unitPrice === 0
                ? translate('common.free')
                : table
                  ? translate('partner.v0PerGuestV1Deposit', { v0: String(formatPrice(detail.unitPrice)), v1: String(detail.depositRate) })
                  : translate('partner.v0PerPerson', { v0: String(formatPrice(detail.unitPrice)) })}
            </Text>
            {table && detail.unitPrice > 0 && detail.depositRate != null ? (
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.for2People')} {formatPrice(depositAmount(detail.unitPrice, 2, detail.depositRate))} {translate('partner.depositDeductedFromTheBill')}
              </Text>
            ) : null}
            <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
              {translate('partner.cancelUpTo')} {CANCELLATION_WINDOW_LABEL[detail.cancellationWindow]} {translate('partner.before')}
              {table && detail.lateToleranceMinutes != null
                ? translate('partner.v0MinutesGracePeriod', { v0: String(detail.lateToleranceMinutes) })
                : ''}
            </Text>
            <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
              {translate('partner.groupOf')} {detail.maxPartySize} {translate('partner.peopleMaximum')}
              {detail.upcomingBookings !== null
                ? translate('partner.v0UpcomingReservationV1', { v0: String(detail.upcomingBookings), v1: String(detail.upcomingBookings === 1 ? '' : 's') })
                : ''}
            </Text>
          </View>

          <Text className="mb-2 mt-5 text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.upcomingTimeSlots')}</Text>
          {slots.isPending ? <ActivityIndicator color={colors.primary} /> : null}
          {!slots.isPending && upcoming.length === 0 ? (
            <Text className="text-xs" style={{ color: colors.textSecondary }}>
              {translate('partner.noUpcomingSlotsAddSomeUnderTime')}
            </Text>
          ) : null}
          {upcoming.map((slot) => (
            <TouchableOpacity
              key={slot.id}
              onPress={() => router.push(`/(partner-dashboard)/offers/${offerId}/slots/${slot.id}`)}
              accessibilityRole="button"
              className="mb-2 flex-row items-center p-3.5"
              style={{ minHeight: 48, borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
            >
              <Icon library="feather" name="clock" size={15} color={colors.textSecondary} />
              <Text className="ml-3 flex-1 text-sm" style={{ color: colors.text }}>
                {formatDoualaDateTime(slot.startsAt)}
              </Text>
              <Text className="mr-2 text-xs" style={{ color: slot.open ? colors.textSecondary : colors.textMuted }}>
                {slot.reserved} / {slot.capacity}{slot.open ? '' : ' ' + translate('partner.closed')}
              </Text>
              <Icon name="chevron-forward" size={18} color={colors.textMuted} />
            </TouchableOpacity>
          ))}

          <View className="mt-5">
            {draft ? (
              <Action
                icon="edit-3"
                label={translate('partner.resumeEditing')}
                onPress={() => router.push(`/(partner-dashboard)/offers/create?offerId=${offerId}`)}
              />
            ) : null}
            <Action icon="edit-2" label={translate('common.edit')} onPress={() => router.push(`/(partner-dashboard)/offers/${offerId}/edit`)} />
            <Action icon="calendar" label={translate('partner.timeSlots')} onPress={() => router.push(`/(partner-dashboard)/offers/${offerId}/slots`)} />
            <Action
              icon="maximize"
              label={translate('partner.scanBookings')}
              onPress={() => router.push(
                `/(partner-dashboard)/event/${offerId}/ticket-scans?title=${encodeURIComponent(detail.title)}`)}
            />
            <Action icon="external-link" label={translate('partner.viewPublicPage')} onPress={() => router.push(`/(offers)/${offerId}`)} />
            {draft ? (
              <View className="mt-3">
                <Button label={translate('create.publish')} isLoading={publish.isPending} onPress={() => void act('publish')} />
              </View>
            ) : null}
            {published && !detail.hasConfirmedBookings ? (
              <View className="mt-3">
                <Button
                  label={translate('partner.revertToDraft')}
                  variant="outline"
                  isLoading={unpublish.isPending}
                  onPress={() => void act('unpublish')}
                />
              </View>
            ) : null}
            {published && detail.hasConfirmedBookings ? (
              <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.thisOfferHasBookingsAndCantRevert')}
              </Text>
            ) : null}
          </View>
        </View>
      </ScrollView>
    </SafeScreen>
  );
}

function Header({ title, onBack }: { title: string; onBack: () => void }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-center px-4 pb-3 pt-2">
      <TouchableOpacity
        onPress={onBack}
        accessibilityRole="button"
        accessibilityLabel={translate('common.back')}
        className="mr-3 h-11 w-11 items-center justify-center rounded-full"
        style={{ backgroundColor: colors.elevated }}
      >
        <Icon name="arrow-back" size={22} color={colors.text} />
      </TouchableOpacity>
      <Text className="flex-1 text-base font-extrabold" numberOfLines={1} style={{ color: colors.text }}>{title}</Text>
    </View>
  );
}

/** Chaque action fait au moins 44 px de haut : c'est une cible tactile. */
function Action({ icon, label, onPress }: { icon: string; label: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="button"
      className="mb-2 flex-row items-center px-4"
      style={{ minHeight: 48, borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      <Icon library="feather" name={icon} size={17} color={colors.primary} />
      <Text className="ml-3 flex-1 text-sm font-semibold" style={{ color: colors.text }}>{label}</Text>
      <Icon name="chevron-forward" size={18} color={colors.textMuted} />
    </TouchableOpacity>
  );
}
