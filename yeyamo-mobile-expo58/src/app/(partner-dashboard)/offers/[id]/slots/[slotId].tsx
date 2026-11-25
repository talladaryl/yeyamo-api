import { useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerOffer } from '@/features/partner-offers/usePartnerOffers';
import { useOfferSlots } from '@/features/partner-offers/useSlots';
import { useMarkAttendance, useSlotParticipants } from '@/features/partner-offers/useParticipants';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import { getUserMessage } from '@/services/api/errors';
import type { BookingStatus, SlotParticipant } from '@/features/partner-offers/partner-offers.types';

/** Comment chaque état d'une réservation se dit au partenaire. */
const STATUS_LABEL: Record<BookingStatus, string> = {
  PENDING: 'Paiement en attente',
  CONFIRMED: 'Confirmée',
  CHECKED_IN: 'Présent',
  NO_SHOW: 'Absent',
  COMPLETED: 'Terminée',
  CANCELLED: 'Annulée',
  CANCELLED_LATE: 'Annulée tardivement',
};

export default function SlotParticipantsScreen() {
  const params = useLocalSearchParams<{ id?: string; slotId?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const slotId = Array.isArray(params.slotId) ? params.slotId[0] ?? '' : params.slotId ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const offer = usePartnerOffer(offerId);
  const slots = useOfferSlots(offerId);
  const participants = useSlotParticipants(slotId);
  const mark = useMarkAttendance(slotId);
  const [failure, setFailure] = useState<string | null>(null);

  const slot = (slots.data ?? []).find((item) => item.id === slotId);
  const table = offer.data?.kind === 'TABLE';

  const present = async (participant: SlotParticipant) => {
    setFailure(null);
    try {
      await mark.mutateAsync({ bookingId: participant.bookingId, status: 'PRESENT' });
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const absent = (participant: SlotParticipant) => {
    Alert.alert(
      'Marquer absent ?',
      participant.amountPaid > 0
        ? `L’acompte de ${formatPrice(participant.amountPaid)} sera conservé.`
        : 'Aucun montant n’a été payé pour cette réservation.',
      [
        { text: 'Annuler', style: 'cancel' },
        {
          text: 'Marquer absent',
          style: 'destructive',
          onPress: async () => {
            setFailure(null);
            try {
              await mark.mutateAsync({ bookingId: participant.bookingId, status: 'NO_SHOW' });
            } catch (error) {
              setFailure(getUserMessage(error));
            }
          },
        },
      ],
    );
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel="Retour"
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>Participants</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {slot ? formatDoualaDateTime(slot.startsAt) : (offer.data?.title ?? 'Créneau')}
          </Text>
        </View>
      </View>

      <View className="px-4 pb-3">
        <Button
          label="Scanner"
          onPress={() => router.push(
            `/(partner-dashboard)/event/${offerId}/ticket-scans?slotId=${slotId}&title=${encodeURIComponent(offer.data?.title ?? 'Offre')}`)}
        />
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {participants.isPending ? <ActivityIndicator color={colors.primary} /> : null}
        {!participants.isPending && (participants.data?.length ?? 0) === 0 ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            Aucune réservation sur ce créneau.
          </Text>
        ) : null}

        {(participants.data ?? []).map((participant) => (
          <View
            key={participant.bookingId}
            className="mb-3 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <View className="flex-row items-start">
              <View className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}>
                <Icon library="feather" name="user" size={17} color={colors.primary} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>{participant.displayName}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                  {participant.partySize} {table ? 'couvert' : 'personne'}{participant.partySize === 1 ? '' : 's'}
                  {participant.amountPaid > 0 ? ` · ${formatPrice(participant.amountPaid)} payé` : ' · gratuit'}
                </Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }}>
                  Réf. {participant.reference}
                </Text>
              </View>
              <Text
                className="text-[11px] font-bold"
                style={{
                  color: participant.status === 'CHECKED_IN' ? '#15803D'
                    : participant.status === 'NO_SHOW' ? colors.danger : colors.textSecondary,
                }}
              >
                {STATUS_LABEL[participant.status]}
              </Text>
            </View>

            {participant.amountRetained > 0 ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
                Acompte conservé : {formatPrice(participant.amountRetained)}
              </Text>
            ) : null}

            {participant.status === 'CONFIRMED' ? (
              <View className="mt-3 flex-row items-center gap-4">
                <TouchableOpacity
                  onPress={() => void present(participant)}
                  disabled={mark.isPending}
                  accessibilityRole="button"
                  style={{ minHeight: 44, justifyContent: 'center' }}
                >
                  <Text className="text-sm font-bold" style={{ color: colors.primary }}>Présent</Text>
                </TouchableOpacity>
                {/* « Absent » n'apparaît que si le serveur dit que la tolérance est
                    écoulée : l'écran ne recalcule pas le retard. */}
                {participant.noShowAllowed ? (
                  <TouchableOpacity
                    onPress={() => absent(participant)}
                    disabled={mark.isPending}
                    accessibilityRole="button"
                    style={{ minHeight: 44, justifyContent: 'center' }}
                  >
                    <Text className="text-sm font-bold" style={{ color: colors.danger }}>Absent</Text>
                  </TouchableOpacity>
                ) : (
                  <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                    « Absent » sera proposé après le délai de retard.
                  </Text>
                )}
              </View>
            ) : null}
          </View>
        ))}

        {failure ? (
          <View className="mt-2 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
          </View>
        ) : null}
      </ScrollView>
    </SafeScreen>
  );
}
