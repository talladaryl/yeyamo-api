import { useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Switch, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { TicketTypeSheet } from '@/components/partner-events/TicketTypeSheet';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerEvent } from '@/features/partner-events/usePartnerEvents';
import {
  useCreateTicketType,
  useDeleteTicketType,
  useSetTicketTypeActive,
  useTicketFees,
  useTicketTypes,
  useUpdateTicketType,
} from '@/features/partner-events/useTicketTypes';
import { DEFAULT_FEE_SCHEDULE } from '@/features/partner-shared/fees';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import { getUserMessage } from '@/services/api/errors';
import type { TicketTypeInput, TicketTypeView } from '@/features/partner-events/partner-events.types';

export default function EventTicketTypesScreen() {
  const params = useLocalSearchParams<{ id?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const event = usePartnerEvent(eventId);
  const types = useTicketTypes(eventId);
  const fees = useTicketFees();
  const create = useCreateTicketType(eventId);
  const update = useUpdateTicketType(eventId);
  const setActive = useSetTicketTypeActive(eventId);
  const remove = useDeleteTicketType(eventId);

  const [sheetOpen, setSheetOpen] = useState(false);
  const [editing, setEditing] = useState<TicketTypeView | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  const schedule = fees.data ?? DEFAULT_FEE_SCHEDULE;
  const submitting = create.isPending || update.isPending;

  const submit = async (input: TicketTypeInput) => {
    setFailure(null);
    try {
      if (editing) await update.mutateAsync({ typeId: editing.id, input });
      else await create.mutateAsync(input);
      setSheetOpen(false);
      setEditing(null);
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const toggle = async (type: TicketTypeView) => {
    setFailure(null);
    try {
      await setActive.mutateAsync({ typeId: type.id, active: !type.active });
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const confirmDelete = (type: TicketTypeView) => {
    Alert.alert('Supprimer ce type de billet ?', `« ${type.name} » disparaîtra de votre événement.`, [
      { text: 'Annuler', style: 'cancel' },
      {
        text: 'Supprimer',
        style: 'destructive',
        onPress: async () => {
          setFailure(null);
          try {
            await remove.mutateAsync(type.id);
          } catch (error) {
            setFailure(getUserMessage(error));
          }
        },
      },
    ]);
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
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>Billets</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {event.data?.title ?? 'Événement'}
          </Text>
        </View>
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {types.isPending ? <ActivityIndicator color={colors.primary} /> : null}
        {!types.isPending && (types.data?.length ?? 0) === 0 ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            Aucun type de billet. Ajoutez-en un pour mettre votre événement en vente.
          </Text>
        ) : null}

        {(types.data ?? []).map((type) => (
          <View
            key={type.id}
            className="mb-3 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <View className="flex-row items-start">
              <View className="flex-1 pr-3">
                <Text className="text-base font-bold" style={{ color: colors.text }}>{type.name}</Text>
                <Text className="mt-0.5 text-sm font-semibold" style={{ color: colors.primary }}>
                  {formatPrice(type.price)}
                </Text>
                {type.description ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{type.description}</Text>
                ) : null}
                <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
                  {type.quantitySold} / {type.quantityTotal} vendus
                </Text>
                {type.salesStartAt || type.salesEndAt ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    En vente du {formatDoualaDateTime(type.salesStartAt)} au {formatDoualaDateTime(type.salesEndAt)}
                  </Text>
                ) : (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    En vente dès maintenant et jusqu’au début de l’événement.
                  </Text>
                )}
              </View>
              <View className="items-end">
                <Text className="mb-1 text-[11px] font-semibold" style={{ color: colors.textSecondary }}>En vente</Text>
                <Switch
                  value={type.active}
                  disabled={setActive.isPending}
                  onValueChange={() => void toggle(type)}
                  trackColor={{ false: colors.border, true: '#FCA5A5' }}
                  thumbColor={type.active ? colors.primary : '#FFFFFF'}
                />
              </View>
            </View>

            <View className="mt-3 flex-row items-center gap-4">
              <TouchableOpacity
                onPress={() => { setEditing(type); setSheetOpen(true); }}
                accessibilityRole="button"
                style={{ minHeight: 44, justifyContent: 'center' }}
              >
                <Text className="text-sm font-bold" style={{ color: colors.primary }}>Modifier</Text>
              </TouchableOpacity>
              {/* Supprimer n'existe que tant que rien n'a ete vendu : un billet
                  vendu doit rester consultable par son acheteur. */}
              {type.quantitySold === 0 ? (
                <TouchableOpacity
                  onPress={() => confirmDelete(type)}
                  accessibilityRole="button"
                  style={{ minHeight: 44, justifyContent: 'center' }}
                >
                  <Text className="text-sm font-bold" style={{ color: colors.danger }}>Supprimer</Text>
                </TouchableOpacity>
              ) : (
                <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                  Désactivez ce type pour arrêter sa vente.
                </Text>
              )}
            </View>
          </View>
        ))}

        {failure ? (
          <View className="mt-2 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
          </View>
        ) : null}

        <View className="mt-4">
          <Button
            label="Ajouter un type de billet"
            variant="outline"
            onPress={() => { setEditing(null); setSheetOpen(true); }}
          />
        </View>
      </ScrollView>

      <TicketTypeSheet
        visible={sheetOpen}
        initial={editing}
        takenCodes={(types.data ?? []).map((type) => type.code)}
        takenCategories={(types.data ?? []).map((type) => type.category)}
        fees={schedule}
        isSubmitting={submitting}
        errorMessage={failure}
        onSubmit={(input) => void submit(input)}
        onClose={() => { setSheetOpen(false); setEditing(null); setFailure(null); }}
      />
    </SafeScreen>
  );
}
