import { useEffect, useState } from 'react';
import { KeyboardAvoidingView, Modal, Platform, ScrollView, Switch, Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { partnerShare } from '@/features/partner-shared/fees';
import { ticketTypeCode } from '@/features/partner-events/ticket-types.api';
import { doualaDatePart, doualaTimePart, doualaToIso, formatDoualaDateTime } from '@/features/partner-shared/douala-time';
import { DateTimeField } from '@/components/ui/DateTimeField';
import type { FeeSchedule, TicketTypeInput, TicketTypeView } from '@/features/partner-events/partner-events.types';
import { TICKET_CATEGORIES, ticketCategoryColor, ticketCategoryLabel, type TicketCategory } from '@/features/ticketing/ticket-category';

/**
 * Le panneau d'un type de billet, à la création comme à la modification.
 *
 * <p>Le même panneau sert à l'étape 3 de la création et à l'écran « Billets » : un
 * partenaire qui a appris à remplir l'un sait remplir l'autre.</p>
 */
/**
 * La première catégorie encore libre, pour pré-sélectionner sans jamais proposer
 * un doublon (T2-C 4.2). Toutes prises : `VVIP`, et le bouton reste refusé —
 * l'écran ne prétend pas qu'il reste quelque chose à créer.
 */
function firstFreeCategory(taken: readonly TicketCategory[]): TicketCategory {
  return TICKET_CATEGORIES.find((value) => !taken.includes(value)) ?? 'VVIP';
}

export function TicketTypeSheet({
  visible,
  initial,
  takenCodes,
  takenCategories = [],
  fees,
  isSubmitting,
  errorMessage,
  onSubmit,
  onClose,
}: {
  visible: boolean;
  initial?: TicketTypeView | null;
  takenCodes: readonly string[];
  /**
   * Les catégories déjà définies sur cet événement (T2-C 4.2).
   *
   * <p>Une catégorie au plus une fois : celles-ci sont grisées. Le serveur refuse
   * de toute façon en 409 `TICKET_CATEGORY_ALREADY_USED`, et un index UNIQUE le
   * garantit en base ; l'écran évite simplement de les proposer.</p>
   */
  takenCategories?: readonly TicketCategory[];
  fees: FeeSchedule;
  isSubmitting: boolean;
  errorMessage?: string | null;
  onSubmit: (input: TicketTypeInput) => void;
  onClose: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  const { height: windowHeight } = useWindowDimensions();
  const [name, setName] = useState('');
  const [category, setCategory] = useState<TicketCategory>('STANDARD');
  /*
   * `takenCategories` est un nouveau tableau a chaque rendu du parent : le mettre
   * dans les dependances de l'effet ci-dessous le relancerait sans arret et
   * ecraserait le choix de la personne. La cle jointe, elle, ne change que quand
   * la liste change vraiment.
   */
  const takenKey = takenCategories.join(',');
  const [description, setDescription] = useState('');
  const [free, setFree] = useState(false);
  const [price, setPrice] = useState('');
  const [quantity, setQuantity] = useState('');
  const [periodOpen, setPeriodOpen] = useState(false);
  const [startDate, setStartDate] = useState('');
  const [startTime, setStartTime] = useState('');
  const [endDate, setEndDate] = useState('');
  const [endTime, setEndTime] = useState('');

  // Le panneau se remplit a l'ouverture : en modification avec les valeurs du type,
  // en creation vide.
  useEffect(() => {
    if (!visible) return;
    setName(initial?.name ?? '');
    // En modification, la catégorie du type ; sinon la première encore libre.
    setCategory(initial?.category ?? firstFreeCategory(takenKey ? (takenKey.split(',') as TicketCategory[]) : []));
    setDescription(initial?.description ?? '');
    // CP 4.1. En creation, le billet est GRATUIT par defaut : la V1 n'encaisse
    // rien, et un prix saisi serait refuse par le serveur
    // (409 PAID_TICKETS_UNAVAILABLE). En modification, le type garde le sien.
    setFree(initial ? initial.price === 0 : true);
    setPrice(initial && initial.price > 0 ? String(initial.price) : '');
    setQuantity(initial ? String(initial.quantityTotal) : '');
    const hasPeriod = Boolean(initial?.salesStartAt || initial?.salesEndAt);
    setPeriodOpen(hasPeriod);
    setStartDate(initial?.salesStartAt ? doualaDatePart(initial.salesStartAt) : '');
    setStartTime(initial?.salesStartAt ? doualaTimePart(initial.salesStartAt) : '');
    setEndDate(initial?.salesEndAt ? doualaDatePart(initial.salesEndAt) : '');
    setEndTime(initial?.salesEndAt ? doualaTimePart(initial.salesEndAt) : '');
  }, [visible, initial, takenKey]);

  const numericPrice = free ? 0 : Number(price.replace(/[^0-9]/g, ''));
  const numericQuantity = Number(quantity.replace(/[^0-9]/g, ''));
  const priceValid = free || (Number.isFinite(numericPrice) && numericPrice >= fees.minimumPaidPrice);
  const quantityValid = Number.isFinite(numericQuantity) && numericQuantity >= 1;
  const soldQuantity = initial?.quantitySold ?? 0;
  const quantityAboveSold = numericQuantity >= soldQuantity;
  const salesStartAt = periodOpen && startDate && startTime ? doualaToIso(startDate, startTime) : null;
  const salesEndAt = periodOpen && endDate && endTime ? doualaToIso(endDate, endTime) : null;
  const periodValid = !periodOpen || !salesStartAt || !salesEndAt
    || new Date(salesStartAt).getTime() < new Date(salesEndAt).getTime();
  // T2-C 4.2 : au moins une catégorie, et celle-ci ne doit pas être déjà prise
  // par un AUTRE type du même événement.
  const categoryValid = initial?.category === category || !takenCategories.includes(category);
  const valid = name.trim().length >= 2 && priceValid && quantityValid && quantityAboveSold && periodValid && categoryValid;

  const submit = () => {
    if (!valid) return;
    onSubmit({
      code: initial?.code ?? ticketTypeCode(name, takenCodes),
      name: name.trim(),
      description: description.trim() || undefined,
      price: numericPrice,
      quantity: numericQuantity,
      salesStartAt: salesStartAt ?? undefined,
      salesEndAt: salesEndAt ?? undefined,
      category,
    });
  };

  return (
    <Modal visible={visible} animationType="slide" transparent onRequestClose={onClose}>
      <View className="flex-1 justify-end" style={{ backgroundColor: colors.overlay }}>
        <KeyboardAvoidingView className="flex-1 justify-end" style={{ paddingTop: insets.top }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
          <View
            style={{
              backgroundColor: colors.background,
              borderTopLeftRadius: 16,
              borderTopRightRadius: 16,
              flexShrink: 1,
              // En pixels : un pourcentage se calculerait sur le contenu.
              maxHeight: windowHeight * 0.9,
            }}
          >
            <View className="flex-row items-center px-5 pb-2 pt-4">
              <Text className="flex-1 text-lg font-extrabold" style={{ color: colors.text }}>
                {initial ? 'Modifier le type de billet' : 'Ajouter un type de billet'}
              </Text>
              <TouchableOpacity
                onPress={onClose}
                accessibilityRole="button"
                accessibilityLabel="Fermer"
                className="h-11 w-11 items-center justify-center rounded-full"
                style={{ backgroundColor: colors.elevated }}
              >
                <Icon name="close" size={21} color={colors.text} />
              </TouchableOpacity>
            </View>

            <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 20, paddingTop: 8 }}>
              {/*
                T2-C 4.2. La catégorie se choisit AVANT le nom : c'est elle qui
                porte l'étiquette vue par le public, et une seule par événement.
                Celles déjà définies sont grisées et non sélectionnables.
              */}
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>Catégorie</Text>
              <View className="mt-2 flex-row flex-wrap gap-2">
                {TICKET_CATEGORIES.map((value) => {
                  const taken = initial?.category !== value && takenCategories.includes(value);
                  const active = category === value;
                  return (
                    <TouchableOpacity
                      key={value}
                      onPress={() => setCategory(value)}
                      disabled={taken}
                      className="px-3 py-2"
                      style={{
                        borderRadius: 12,
                        backgroundColor: active ? ticketCategoryColor(value) : colors.card,
                        borderWidth: 1,
                        borderColor: active ? ticketCategoryColor(value) : colors.border,
                        opacity: taken ? 0.4 : 1,
                      }}
                      accessibilityRole="button"
                      accessibilityState={{ selected: active, disabled: taken }}
                      accessibilityLabel={`${ticketCategoryLabel(value)}${taken ? ', déjà définie' : ''}`}
                    >
                      <Text className="text-xs font-extrabold" style={{ color: active ? '#FFFFFF' : colors.textSecondary }}>
                        {ticketCategoryLabel(value)}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </View>
              {!categoryValid ? (
                <Text className="mt-2 text-xs" style={{ color: '#EF4444' }}>
                  Cette catégorie est déjà définie pour cet événement.
                </Text>
              ) : null}
              <View className="h-4" />

              <Input label="Nom du billet" value={name} onChangeText={setName} placeholder="Ex. Entrée simple" autoCapitalize="sentences" />
              <View className="h-3" />
              <Input
                label="Description (facultative)"
                value={description}
                onChangeText={setDescription}
                placeholder="Ce que ce billet donne droit"
                autoCapitalize="sentences"
              />

              <View
                className="mt-4 flex-row items-center justify-between p-3.5"
                style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
              >
                <View className="flex-1 pr-3">
                  <Text className="text-sm font-semibold" style={{ color: colors.text }}>Gratuit</Text>
                  <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                    Aucun paiement : le participant réserve sa place.
                  </Text>
                </View>
                <Switch
                  value={free}
                  onValueChange={setFree}
                  disabled={!fees.paidTicketsEnabled}
                  trackColor={{ false: colors.border, true: '#FCA5A5' }}
                  thumbColor={free ? colors.primary : '#FFFFFF'}
                />
              </View>

              {/* CP 4.1. La regle, dite avant la saisie. Le serveur reste le seul
                  juge -- il refuse un type payant par 409 PAID_TICKETS_UNAVAILABLE --
                  mais le partenaire n'a pas a l'apprendre en echouant. Le jour ou
                  les paiements s'ouvrent, `paidTicketsEnabled` passe a vrai et cet
                  encart disparait sans nouvelle version de l'application. */}
              {!fees.paidTicketsEnabled ? (
                <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
                  <Text className="text-sm font-bold" style={{ color: colors.text }}>
                    Billets payants bientôt disponibles
                  </Text>
                  <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
                    Pour l’instant, un billet est gratuit : le participant réserve sa place et reçoit
                    son QR code. La vente de billets ouvrira avec les paiements.
                  </Text>
                </View>
              ) : null}

              {!free && fees.paidTicketsEnabled ? (
                <View className="mt-3">
                  <Input
                    label="Prix du billet (FCFA)"
                    value={price}
                    onChangeText={(value) => setPrice(value.replace(/[^0-9]/g, ''))}
                    keyboardType="number-pad"
                    placeholder={String(fees.minimumPaidPrice)}
                    error={price && !priceValid ? `Un billet payant coûte au moins ${fees.minimumPaidPrice} FCFA.` : undefined}
                  />
                  {priceValid && numericPrice > 0 ? (
                    <View className="mt-2 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
                      <Text className="text-sm font-bold" style={{ color: colors.text }}>
                        Vous recevez environ {partnerShare(numericPrice, fees).toLocaleString('fr-FR')} FCFA par billet
                      </Text>
                      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                        Commission YeYamo 3 % et frais de paiement 1,5 % déduits. L’acheteur paie le prix affiché.
                      </Text>
                    </View>
                  ) : null}
                </View>
              ) : null}

              <View className="h-3" />
              <Input
                label="Quantité"
                value={quantity}
                onChangeText={(value) => setQuantity(value.replace(/[^0-9]/g, ''))}
                keyboardType="number-pad"
                placeholder="100"
                error={quantity && !quantityValid
                  ? 'Indiquez au moins 1 billet.'
                  : quantity && !quantityAboveSold
                    ? `Déjà ${soldQuantity} billets vendus : la quantité ne peut pas descendre en dessous.`
                    : undefined}
              />

              <TouchableOpacity
                onPress={() => setPeriodOpen((open) => !open)}
                accessibilityRole="button"
                accessibilityState={{ expanded: periodOpen }}
                className="mt-4 flex-row items-center"
                style={{ minHeight: 44 }}
              >
                <Icon library="feather" name={periodOpen ? 'chevron-up' : 'chevron-down'} size={17} color={colors.primary} />
                <Text className="ml-2 text-sm font-semibold" style={{ color: colors.primary }}>
                  Période de vente (facultative)
                </Text>
              </TouchableOpacity>
              {!periodOpen ? (
                <Text className="text-xs" style={{ color: colors.textSecondary }}>
                  Par défaut : dès maintenant et jusqu’au début de l’événement.
                </Text>
              ) : (
                <View className="mt-2">
                  <DateTimeField label="Début des ventes" value={startDate} onChange={setStartDate} mode="date" />
                  <DateTimeField label="Heure de début" value={startTime} onChange={setStartTime} mode="time" />
                  <DateTimeField label="Fin des ventes" value={endDate} onChange={setEndDate} mode="date" />
                  <DateTimeField label="Heure de fin" value={endTime} onChange={setEndTime} mode="time" />
                  {!periodValid ? (
                    <Text className="text-xs" style={{ color: colors.danger }}>
                      La fin des ventes doit suivre leur début.
                    </Text>
                  ) : salesStartAt && salesEndAt ? (
                    <Text className="text-xs" style={{ color: colors.textSecondary }}>
                      En vente du {formatDoualaDateTime(salesStartAt)} au {formatDoualaDateTime(salesEndAt)}.
                    </Text>
                  ) : null}
                </View>
              )}

              {errorMessage ? (
                <Text className="mt-4 text-sm" style={{ color: colors.danger }}>{errorMessage}</Text>
              ) : null}

              <View className="mt-6">
                <Button
                  label={initial ? 'Enregistrer' : 'Ajouter ce type'}
                  disabled={!valid || isSubmitting}
                  isLoading={isSubmitting}
                  onPress={submit}
                />
              </View>
            </ScrollView>
          </View>
        </KeyboardAvoidingView>
      </View>
    </Modal>
  );
}
