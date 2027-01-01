import { useTypedT } from '@/features/language/useT';
import { View, Text, TouchableOpacity, Image } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type { Reservation } from '@/features/profile/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import {
  amountOnSiteLabel,
  partySizeLabel,
  reservationStatusLabel,
  reservationStatusTone,
  reservationWhen,
  type StatusTone,
} from '@/features/profile/reservation-card';

interface ReservationCardProps {
  reservation: Reservation;
  onPress?: () => void;
  onRequestCancellation?: () => void;
}

/**
 * La carte d'une reservation (F3.1).
 *
 * <p><strong>Ce qu'elle disait.</strong> Dans cet ordre : le code de
 * reservation en titre, un identifiant d'activite en sous-titre, une date lue
 * dans le fuseau du telephone, un total nul et un code d'etat de paiement en
 * majuscules. Aucune de ces cinq lignes ne repondait a la question que se pose
 * la personne : quoi, ou, quand, pour combien de personnes, et combien a
 * payer.</p>
 *
 * <p>Les libelles, le montant et la date viennent maintenant d'un module
 * verifie par le harnais ; la carte ne garde que la mise en page et la
 * traduction d'une tonalite d'etat en jetons du theme -- les seules couleurs du
 * fichier, et elles ne sont plus ecrites en dur.</p>
 */
export function ReservationCard({ reservation, onPress, onRequestCancellation }: ReservationCardProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const label = reservationStatusLabel(reservation.status);
  const tones: Record<StatusTone, { text: string; background: string }> = {
    success: { text: colors.success, background: colors.successSoft },
    warning: { text: colors.warning, background: colors.warningSoft },
    danger: { text: colors.danger, background: colors.dangerSoft },
    neutral: { text: colors.textSecondary, background: colors.elevated },
  };
  const tone = tones[reservationStatusTone(reservation.status)];
  // Le creneau quand la reservation en porte un : savoir quand on est attendu
  // compte plus que savoir quand on a reserve.
  const when = reservationWhen(reservation.slot_starts_at ?? reservation.reservation_date);
  const amount = amountOnSiteLabel(reservation.amount_due_on_site);
  const cover = reservation.offer_cover_media_id
    ? mediaThumbnailUrl(reservation.offer_cover_media_id)
    : reservation.place.cover_photo_url || null;
  const title = reservation.offer_title?.trim() || translate('profile.booking');
  const place = reservation.offer_location_name?.trim() || null;

  const content = <View>
      <View className="flex-row">
        {cover ? <Image source={{ uri: cover }} className="h-20 w-20 rounded-xl" resizeMode="cover" /> : <View className="h-20 w-20 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}><Ionicons name="calendar-outline" size={24} color={colors.textMuted} /></View>}

        <View className="flex-1 ml-3">
          <Text className="text-base font-semibold" style={{ color: colors.text }} numberOfLines={2}>
            {title}
          </Text>
          {reservation.reference ? <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }} numberOfLines={1}>{translate('partner.promoCode')} {reservation.reference}</Text> : null}
          {place ? <View className="mt-1 flex-row items-center"><Ionicons name="location-outline" size={14} color={colors.textMuted} /><Text className="ml-1 flex-1 text-sm" style={{ color: colors.textSecondary }} numberOfLines={1}>{place}</Text></View> : null}

          <View className="flex-row items-center mt-1">
            <Ionicons name="calendar-outline" size={14} color={colors.textMuted} />
            <Text className="ml-1 flex-1 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>
              {when}
            </Text>
          </View>

          <View className="flex-row items-center justify-between mt-2">
            <View
              className="px-3 py-1 rounded-full self-start"
              style={{ backgroundColor: tone.background }}
            >
              <Text className="text-xs font-semibold" style={{ color: tone.text }}>
                {label}
              </Text>
            </View>

            <View className="flex-row items-center">
              <Ionicons name="people-outline" size={14} color={colors.textMuted} />
              <Text className="ml-1 text-xs" style={{ color: colors.textSecondary }}>
                {partySizeLabel(reservation.guests_count, reservation.checked_in_count)}
              </Text>
            </View>
          </View>
        </View>
      </View>
      {amount ? <Text className="mt-3 text-sm font-semibold" style={{ color: colors.text }}>{amount}</Text> : null}
      {reservation.automatic_refund_available ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{translate('profile.automaticRefundIfCanceled')}</Text> : null}
      {onRequestCancellation && (reservation.status === 'confirmed' || reservation.status === 'pending') ? <TouchableOpacity onPress={onRequestCancellation} className="mt-3 self-start" accessibilityRole="button"><Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('profile.cancelThisBooking')}</Text></TouchableOpacity> : null}
    </View>;
  return onPress ? <TouchableOpacity onPress={onPress} className="mb-3 rounded-xl p-3" style={{ backgroundColor: colors.card }} activeOpacity={0.7}>{content}</TouchableOpacity> : <View className="mb-3 rounded-xl p-3" style={{ backgroundColor: colors.card }}>{content}</View>;
}
