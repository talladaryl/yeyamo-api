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
  usePartnerEvent,
  usePublishPartnerEvent,
  useUnpublishPartnerEvent,
} from '@/features/partner-events/usePartnerEvents';
import { useTicketTypes } from '@/features/partner-events/useTicketTypes';
import { formatDoualaDateTime, formatDoualaTime, formatPrice } from '@/features/partner-shared/douala-time';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

export default function PartnerEventDetailScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string; published?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const event = usePartnerEvent(eventId);
  const types = useTicketTypes(eventId);
  const publish = usePublishPartnerEvent(eventId);
  const unpublish = useUnpublishPartnerEvent(eventId);

  // La confirmation de publication n'est montree qu'une fois, au retour de
  // l'ecran de creation.
  const confirmed = useRef(false);
  useEffect(() => {
    if (params.published !== '1' || confirmed.current) return;
    confirmed.current = true;
    Alert.alert(translate('partner.eventPublished'), translate('partner.yourEventIsNowVisibleAndTickets'));
  }, [translate, params.published]);

  if (event.isPending) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View>
      </SafeScreen>
    );
  }

  if (!event.data) {
    return (
      <SafeScreen>
        <Header onBack={() => router.back()} title={translate('create.event')} />
        <View className="flex-1 items-center justify-center px-8">
          <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>
            {getUserMessage(event.error)}
          </Text>
          <View className="mt-5 w-48"><Button label={translate('common.retry')} variant="outline" onPress={() => void event.refetch()} /></View>
        </View>
      </SafeScreen>
    );
  }

  const detail = event.data;
  const sold = (types.data ?? []).reduce((total, type) => total + type.quantitySold, 0);
  const draft = detail.status === 'DRAFT' || detail.status === 'PENDING' || detail.status === 'PENDING_REVIEW';
  const published = detail.status === 'PUBLISHED';
  const finished = new Date(detail.endAt).getTime() < Date.now();

  const act = async (action: 'publish' | 'unpublish') => {
    try {
      if (action === 'publish') await publish.mutateAsync();
      else await unpublish.mutateAsync();
    } catch (error) {
      const normalized = normalizeApiError(error);
      if (normalized.code === 'EVENT_PUBLISH_REQUIREMENTS_MISSING') {
        const missing = normalized.missingRequirements ?? [];
        Alert.alert(translate('create.couldntPublish'), missing.includes('MEDIA') && missing.includes('TICKET_TYPE')
          ? translate('partner.addAtLeastOneTicketTypeAnd2')
          : missing.includes('MEDIA') ? translate('partner.addAtLeastOnePhoto') : translate('partner.addAtLeastOneTicketType'));
        return;
      }
      /*
       * H2 1.3. Une date passée se corrige : on y mène.
       *
       * Le code n'avait aucune traduction française — le message brut du serveur
       * s'affichait, sans accents — et rien n'indiquait que la date se change sur
       * l'écran de modification. Un brouillon dont la date est passée restait
       * donc DRAFT sans que son organisateur sache pourquoi.
       */
      if (normalized.code === 'EVENT_START_IN_PAST') {
        Alert.alert(translate('create.couldntPublish'), getUserMessage(normalized), [
          { text: translate('events.later'), style: 'cancel' },
          { text: translate('partner.changeDate'), onPress: () => router.push(`/(partner-dashboard)/events/${eventId}/edit` as never) },
        ]);
        return;
      }
      Alert.alert(translate('adventure.actionFailedTitle'), getUserMessage(normalized));
    }
  };

  return (
    <SafeScreen>
      <Header onBack={() => router.back()} title={detail.title} />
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
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{detail.title}</Text>
          <View className="mt-2 flex-row items-center">
            <Icon library="feather" name="calendar" size={14} color={colors.textSecondary} />
            <Text className="ml-2 text-xs" style={{ color: colors.textSecondary }}>
              {formatDoualaDateTime(detail.startAt)} → {formatDoualaTime(detail.endAt)}
            </Text>
          </View>
          <View className="mt-1 flex-row items-center">
            <Icon library="feather" name="map-pin" size={14} color={colors.textSecondary} />
            <Text className="ml-2 flex-1 text-xs" style={{ color: colors.textSecondary }}>
              {detail.locationName ?? translate('booking.placeToBeConfirmed')}
              {detail.locationAddress ? ` · ${detail.locationAddress}` : ''}
            </Text>
          </View>
          <Text className="mt-2 text-xs font-bold" style={{ color: published ? '#15803D' : colors.textMuted }}>
            {draft ? translate('partner.draft') : finished && published ? translate('explore.recipe.finished') : published ? translate('partner.published')
              : detail.status === 'CANCELLED' ? translate('partner.canceled') : detail.status}
          </Text>

          {/* Le lieu signale attend une verification : l'evenement, lui, est visible. */}
          {detail.proposedPlaceStatus === 'PENDING' ? (
            <View className="mt-3 flex-row items-center p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
              <Icon library="feather" name="clock" size={16} color={colors.textSecondary} />
              <Text className="ml-2 flex-1 text-xs" style={{ color: colors.text }}>
                {translate('partner.yeyamoIsVerifyingThePlaceYourEvent')}
              </Text>
            </View>
          ) : null}
          {detail.proposedPlaceStatus === 'REJECTED' ? (
            <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
              <Text className="text-xs" style={{ color: colors.text }}>
                {translate('partner.theProposedPlaceWasntAddedToThe')}
              </Text>
            </View>
          ) : null}

          <View className="mt-5 p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
            <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('partner.sales')}</Text>
            <Text className="mt-1 text-lg font-extrabold" style={{ color: colors.text }}>
              {detail.capacity ? translate('partner.v0V1Sold', { v0: String(sold), v1: String(detail.capacity) }) : translate('partner.v0Sold', { v0: String(sold) })}
            </Text>
            {types.isPending ? <ActivityIndicator className="mt-2" color={colors.primary} /> : null}
            {(types.data ?? []).map((type) => (
              <View key={type.id} className="mt-3 flex-row items-center">
                <View className="flex-1">
                  <Text className="text-sm font-semibold" style={{ color: colors.text }}>{type.name}</Text>
                  <Text className="text-xs" style={{ color: colors.textSecondary }}>
                    {formatPrice(type.price)}{type.active ? '' : ' ' + translate('partner.offSale2')}
                  </Text>
                </View>
                <Text className="text-sm font-bold" style={{ color: colors.text }}>
                  {type.quantitySold} / {type.quantityTotal}
                </Text>
              </View>
            ))}
          </View>

          <View className="mt-5">
            {draft ? (
              <Action icon="edit-3" label={translate('partner.resumeEditing')} onPress={() => router.push(`/(partner-dashboard)/events/create?eventId=${eventId}`)} />
            ) : null}
            <Action icon="edit-2" label={translate('common.edit')} onPress={() => router.push(`/(partner-dashboard)/events/${eventId}/edit`)} />
            <Action icon="tag" label={translate('events.tickets')} onPress={() => router.push(`/(partner-dashboard)/events/${eventId}/tickets`)} />
            <Action icon="users" label={translate('partner.team')} onPress={() => router.push(`/(partner-dashboard)/events/${eventId}/staff`)} />
            {/* Le partenaire proprietaire peut scanner sans etre affecte a son
                propre evenement : ScanService l'autorise depuis le palier 0. */}
            <Action icon="maximize" label={translate('partner.scanTickets')} onPress={() => router.push(`/(partner-dashboard)/event/${eventId}/ticket-scans?title=${encodeURIComponent(detail.title)}`)} />
            <Action icon="external-link" label={translate('partner.viewPublicPage')} onPress={() => router.push(`/(events)/${eventId}`)} />
            {draft ? (
              <View className="mt-3">
                <Button label={translate('create.publish')} isLoading={publish.isPending} onPress={() => void act('publish')} />
              </View>
            ) : null}
            {published && sold === 0 ? (
              <View className="mt-3">
                <Button label={translate('partner.revertToDraft')} variant="outline" isLoading={unpublish.isPending} onPress={() => void act('unpublish')} />
              </View>
            ) : null}
            {published && sold > 0 ? (
              <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.ticketsHaveBeenSoldYouCantRevert')}
              </Text>
            ) : null}
          </View>
        </View>
      </ScrollView>
    </SafeScreen>
  );
}

function Header({ onBack, title }: { onBack: () => void; title: string }) {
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
