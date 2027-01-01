import { useMemo, useState } from 'react';
import { ActivityIndicator, Modal, Pressable, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { normalizeApiError } from '@/services/api/errors';
import { resolveTicketCategory, ticketCategoryColor, ticketCategoryLabel, ticketCategoryRank } from '@/features/ticketing/ticket-category';
import type { PublicTicketType } from '@/features/ticketing/types';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatAmount, formatNumber } from '@/features/language/format';

/**
 * Le choix d'une catégorie et d'une quantité, puis la confirmation (T2-C 3).
 *
 * <p><strong>Ce qui manquait.</strong> « Obtenir un billet » n'existait pas :
 * chaque type de billet portait son propre bouton « Participer », qui menait
 * directement à l'écran de paiement avec une quantité de 1. Aucune feuille ne
 * montrait les catégories côte à côte, leur prix, leurs places restantes, ni le
 * total — et pour un billet gratuit, il n'y avait rien à payer mais l'écran de
 * paiement s'ouvrait quand même.</p>
 *
 * <p>Le total d'un billet gratuit s'affiche « 0 FCFA » et aucun moyen de
 * paiement n'est demandé : le serveur ne lit ni opérateur ni numéro quand le
 * total est nul (`OrderService` : `boolean free = total.signum() == 0`).</p>
 */
export type TicketSelectionSheetProps = {
  visible: boolean;
  onClose: () => void;
  /** Les catégories disponibles, telles que `GET /tickets/events/{id}/types` les rend. */
  types: PublicTicketType[];
  currency: string;
  /** Le maximum par personne, défini et appliqué par le serveur. */
  maxPerPerson: number;
  /** Déjà obtenus pour cet événement, pour que la borne soit juste. */
  alreadyOwned?: number;
  submitting?: boolean;
  /** Le refus rendu par le serveur, s'il y en a eu un. */
  failure?: unknown;
  onConfirm: (selection: { ticketTypeId: string; quantity: number }) => void;
};

export function TicketSelectionSheet({
  visible,
  onClose,
  types,
  currency,
  maxPerPerson,
  alreadyOwned = 0,
  submitting = false,
  failure,
  onConfirm,
}: TicketSelectionSheetProps) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const obtainable = useMemo(
    () => types
      .filter((type) => type.available && type.remaining > 0)
      .slice()
      .sort((left, right) => ticketCategoryRank(left.name) - ticketCategoryRank(right.name)),
    [types],
  );
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [quantity, setQuantity] = useState(1);

  const selected = obtainable.find((type) => type.id === selectedId) ?? obtainable[0] ?? null;

  /**
   * La borne haute : ce qu'il reste, et ce que la personne peut encore prendre.
   *
   * <p>Le serveur applique la même règle — `maxTicketsPerBuyer` moins les billets
   * déjà détenus et les réservations en cours — et refuse en 409
   * `TICKET_MAX_PER_BUYER`. L'écran ne fait que l'anticiper ; il ne la remplace
   * pas.</p>
   */
  const remainingForPerson = Math.max(0, maxPerPerson - alreadyOwned);
  const maximum = selected ? Math.max(1, Math.min(selected.remaining, remainingForPerson)) : 1;
  const bounded = Math.min(quantity, maximum);
  const total = selected ? selected.price * bounded : 0;
  const refusal = failure ? normalizeApiError(failure) : null;

  return (
    <Modal visible={visible} transparent animationType="slide" onRequestClose={onClose} statusBarTranslucent>
      <View className="flex-1 justify-end">
        <Pressable
          className="absolute inset-0"
          style={{ backgroundColor: colors.overlay }}
          onPress={onClose}
          accessibilityLabel={t('tickets.closeSelection')}
        />
        <View
          className="rounded-t-[30px] border-t px-4 pt-3"
          style={{ backgroundColor: colors.card, borderColor: colors.border, paddingBottom: 28 }}
        >
          <View className="mb-4 h-1 w-10 self-center rounded-full" style={{ backgroundColor: colors.textMuted }} />
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('tickets.getTicket')}</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>
            {t('tickets.maxPerPerson', { count: maxPerPerson })}
          </Text>

          <ScrollView className="mt-4" style={{ maxHeight: 280 }} showsVerticalScrollIndicator={false}>
            {obtainable.map((type) => {
              const active = selected?.id === type.id;
              return (
                <TouchableOpacity
                  key={type.id}
                  onPress={() => { setSelectedId(type.id); setQuantity(1); }}
                  className="mb-3 flex-row items-center rounded-xl border p-4"
                  style={{ backgroundColor: colors.surface, borderColor: active ? colors.primary : colors.border, borderWidth: active ? 2 : 1 }}
                  activeOpacity={0.8}
                  accessibilityRole="button"
                  accessibilityState={{ selected: active }}
                  accessibilityLabel={`${(resolveTicketCategory(type.name) === 'CLASSIQUE' ? t('tickets.classic') : ticketCategoryLabel(type.name))}, ${type.price === 0 ? t('common.free') : `${formatNumber(type.price, language)} ${currency}`}, ${t('tickets.remaining', { count: type.remaining })}`}
                >
                  <View className="flex-1">
                    <View className="flex-row">
                      <View className="rounded-xl px-2 py-1" style={{ backgroundColor: ticketCategoryColor(type.name) }}>
                        <Text className="text-[11px] font-extrabold text-white">{(resolveTicketCategory(type.name) === 'CLASSIQUE' ? t('tickets.classic') : ticketCategoryLabel(type.name))}</Text>
                      </View>
                    </View>
                    <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>
                      {type.price === 0 ? t('common.free') : `${formatNumber(type.price, language)} ${currency}`}
                      {` · ${t('tickets.remaining', { count: type.remaining })}`}
                    </Text>
                  </View>
                  {active ? <Icon library="feather" name="check-circle" size={20} color={colors.primary} /> : null}
                </TouchableOpacity>
              );
            })}
          </ScrollView>

          {selected ? (
            <View className="mt-2 flex-row items-center justify-between rounded-xl border px-4 py-3" style={{ borderColor: colors.border }}>
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{t('tickets.quantity')}</Text>
              <View className="flex-row items-center">
                <TouchableOpacity
                  onPress={() => setQuantity((value) => Math.max(1, value - 1))}
                  disabled={bounded <= 1}
                  className="h-10 w-10 items-center justify-center rounded-xl border"
                  style={{ borderColor: colors.border, opacity: bounded <= 1 ? 0.4 : 1 }}
                  accessibilityRole="button"
                  accessibilityLabel={t('tickets.removeOne')}
                >
                  <Icon library="feather" name="minus" size={18} color={colors.text} />
                </TouchableOpacity>
                <Text className="mx-4 text-base font-extrabold" style={{ color: colors.text }}>{bounded}</Text>
                <TouchableOpacity
                  onPress={() => setQuantity((value) => Math.min(maximum, value + 1))}
                  disabled={bounded >= maximum}
                  className="h-10 w-10 items-center justify-center rounded-xl border"
                  style={{ borderColor: colors.border, opacity: bounded >= maximum ? 0.4 : 1 }}
                  accessibilityRole="button"
                  accessibilityLabel={t('tickets.addOne')}
                >
                  <Icon library="feather" name="plus" size={18} color={colors.text} />
                </TouchableOpacity>
              </View>
            </View>
          ) : null}

          <View className="mt-4 flex-row items-center justify-between">
            <Text className="text-sm" style={{ color: colors.textSecondary }}>{t('tickets.total')}</Text>
            <Text className="text-lg font-extrabold" style={{ color: colors.text }}>
              {currency === 'FCFA' || currency === 'XAF' ? formatAmount(total, language) : `${formatNumber(total, language)} ${currency}`}
            </Text>
          </View>
          {total === 0 ? (
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
              {t('tickets.noPaymentAsked')}
            </Text>
          ) : null}

          {refusal ? <Text className="mt-3 text-sm" style={{ color: '#EF4444' }}>{refusal.message}</Text> : null}

          <TouchableOpacity
            onPress={() => { if (selected) onConfirm({ ticketTypeId: selected.id, quantity: bounded }); }}
            disabled={!selected || submitting || remainingForPerson === 0}
            className="mt-4 min-h-13 flex-row items-center justify-center rounded-xl bg-[#EF4444] px-4 py-3.5"
            style={{ opacity: !selected || submitting || remainingForPerson === 0 ? 0.6 : 1 }}
            accessibilityRole="button"
            accessibilityLabel={t('tickets.confirmGetTicket')}
          >
            {submitting ? <ActivityIndicator color="#FFFFFF" /> : (
              <Text className="text-base font-bold text-white">
                {remainingForPerson === 0 ? t('tickets.maxReached') : t('tickets.confirm')}
              </Text>
            )}
          </TouchableOpacity>
        </View>
      </View>
    </Modal>
  );
}
