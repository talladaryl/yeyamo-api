import { Switch, Text, TouchableOpacity, View } from 'react-native';
import { Input } from '@/components/ui/Input';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { partnerShare } from '@/features/partner-shared/fees';
import { formatPrice } from '@/features/partner-shared/douala-time';
import { depositAmount } from '@/features/offers/deposit';
import {
  CANCELLATION_WINDOW_LABEL,
  OFFER_LIMITS,
  type CancellationWindow,
  type OfferKind,
} from '@/features/partner-offers/partner-offers.types';
import type { FeeSchedule } from '@/features/partner-events/partner-events.types';

/** Ce que l'écran manipule : le tarif et les règles d'une offre. */
export interface OfferRules {
  free: boolean;
  unitPrice: string;
  depositRate: number;
  cancellationWindow: CancellationWindow;
  lateToleranceMinutes: number;
  maxPartySize: string;
}

/** Le groupe d'exemple du calcul d'acompte. */
const EXAMPLE_PARTY_SIZE = 2;

/**
 * Le tarif et les règles d'une offre.
 *
 * <p>Pour une **table**, le partenaire annonce un prix moyen par couvert et un taux
 * d'acompte : c'est l'acompte seul qui est payé dans l'application, puis déduit de
 * l'addition. L'exemple chiffré est affiché pour deux personnes, parce qu'un
 * pourcentage ne dit rien et qu'un montant, si.</p>
 *
 * <p>Le taux se règle par pas de 5 avec deux boutons plutôt qu'un curseur :
 * `@react-native-community/slider` n'est pas installé, et P5 n'autorise aucune
 * dépendance nouvelle. Les cibles font 44 px.</p>
 */
export function OfferRulesEditor({
  kind,
  value,
  fees,
  locked,
  onChange,
}: {
  kind: OfferKind;
  value: OfferRules;
  fees: FeeSchedule;
  /** Vrai après la première réservation : tout est en lecture seule. */
  locked?: boolean;
  onChange: (value: OfferRules) => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const table = kind === 'TABLE';
  const price = Number(value.unitPrice.replace(/[^0-9]/g, ''));
  const priceValid = value.free || price >= OFFER_LIMITS.minimumPaidPrice;
  const example = table ? depositAmount(price, EXAMPLE_PARTY_SIZE, value.depositRate) : price;
  const share = partnerShare(table ? example : price, fees);

  const windows: CancellationWindow[] = ['MINUTES_30', 'HOURS_2', 'HOURS_24', 'HOURS_48'];

  return (
    <View>
      {locked ? (
        <View className="mb-4 flex-row items-start p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Icon library="feather" name="lock" size={15} color={colors.textSecondary} />
          <Text className="ml-2 flex-1 text-xs" style={{ color: colors.text }}>
            Ce champ ne peut plus être modifié après la première réservation. Les réservations déjà faites
            gardent leurs conditions.
          </Text>
        </View>
      ) : null}

      <View
        className="mb-4 flex-row items-center justify-between p-3.5"
        style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
      >
        <View className="flex-1 pr-3">
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>Gratuit</Text>
          <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
            {table
              ? 'Aucun acompte : la table se réserve sans paiement.'
              : 'Aucun paiement : la place se réserve directement.'}
          </Text>
        </View>
        <Switch
          value={value.free}
          disabled={locked}
          onValueChange={(free) => onChange({ ...value, free })}
          trackColor={{ false: colors.border, true: '#FCA5A5' }}
          thumbColor={value.free ? colors.primary : '#FFFFFF'}
        />
      </View>

      {!value.free ? (
        <Input
          label={table ? 'Prix moyen par couvert (FCFA)' : 'Prix par personne (FCFA)'}
          value={value.unitPrice}
          editable={!locked}
          onChangeText={(next) => onChange({ ...value, unitPrice: next.replace(/[^0-9]/g, '') })}
          keyboardType="number-pad"
          placeholder={String(OFFER_LIMITS.minimumPaidPrice)}
          error={value.unitPrice && !priceValid
            ? `Un prix payant est d’au moins ${OFFER_LIMITS.minimumPaidPrice} FCFA.`
            : undefined}
        />
      ) : null}

      {table && !value.free ? (
        <View className="mt-4">
          <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>
            Acompte demandé : {value.depositRate} %
          </Text>
          <View className="flex-row items-center gap-3">
            <Stepper
              icon="minus"
              label="Diminuer l’acompte"
              disabled={locked || value.depositRate <= OFFER_LIMITS.depositRateMin}
              onPress={() => onChange({
                ...value,
                depositRate: Math.max(OFFER_LIMITS.depositRateMin, value.depositRate - OFFER_LIMITS.depositRateStep),
              })}
            />
            <View className="flex-1 flex-row items-center gap-1">
              {rateMarks().map((rate) => {
                const reached = rate <= value.depositRate;
                return (
                  <View
                    key={rate}
                    className="flex-1"
                    style={{ height: 6, borderRadius: 12, backgroundColor: reached ? colors.primary : colors.border }}
                  />
                );
              })}
            </View>
            <Stepper
              icon="plus"
              label="Augmenter l’acompte"
              disabled={locked || value.depositRate >= OFFER_LIMITS.depositRateMax}
              onPress={() => onChange({
                ...value,
                depositRate: Math.min(OFFER_LIMITS.depositRateMax, value.depositRate + OFFER_LIMITS.depositRateStep),
              })}
            />
          </View>
          {priceValid && price > 0 ? (
            <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
              <Text className="text-sm font-bold" style={{ color: colors.text }}>
                Pour {EXAMPLE_PARTY_SIZE} personnes, l’acompte sera de {formatPrice(example)}.
              </Text>
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                Il est déduit de l’addition sur place.
              </Text>
            </View>
          ) : null}
        </View>
      ) : null}

      {!value.free && priceValid && price > 0 ? (
        <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
          <Text className="text-sm font-bold" style={{ color: colors.text }}>
            Vous recevez environ {share.toLocaleString('fr-FR')} FCFA
            <Text className="text-xs font-normal" style={{ color: colors.textSecondary }}>
              {table ? ' par acompte' : ' par personne'}
            </Text>
          </Text>
          <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
            Commission YeYamo 3 % et frais de paiement 1,5 % déduits. Le client paie le montant affiché.
          </Text>
        </View>
      ) : null}

      <Text className="mb-2 mt-5 text-sm font-semibold" style={{ color: colors.text }}>Délai d’annulation</Text>
      <View className="flex-row flex-wrap gap-2">
        {windows.map((window) => {
          const selected = value.cancellationWindow === window;
          return (
            <TouchableOpacity
              key={window}
              onPress={() => (locked ? undefined : onChange({ ...value, cancellationWindow: window }))}
              accessibilityRole="radio"
              accessibilityState={{ selected, disabled: locked }}
              disabled={locked}
              className="px-3.5"
              style={{
                minHeight: 44,
                justifyContent: 'center',
                borderRadius: 12,
                borderWidth: 1,
                borderColor: selected ? colors.primary : colors.border,
                backgroundColor: selected ? colors.accentSoft : colors.card,
                opacity: locked ? 0.6 : 1,
              }}
            >
              <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>
                {CANCELLATION_WINDOW_LABEL[window]}
              </Text>
            </TouchableOpacity>
          );
        })}
      </View>
      <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
        Vos clients peuvent annuler jusqu’à {CANCELLATION_WINDOW_LABEL[value.cancellationWindow]} avant.
        {table
          ? ' Au-delà, l’acompte vous reste acquis.'
          : ' Au-delà, la réservation n’est plus annulable.'}
      </Text>

      {table ? (
        <View className="mt-5">
          <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>Retard toléré</Text>
          <View className="flex-row gap-2">
            {OFFER_LIMITS.lateTolerances.map((minutes) => {
              const selected = value.lateToleranceMinutes === minutes;
              return (
                <TouchableOpacity
                  key={minutes}
                  onPress={() => (locked ? undefined : onChange({ ...value, lateToleranceMinutes: minutes }))}
                  accessibilityRole="radio"
                  accessibilityState={{ selected, disabled: locked }}
                  disabled={locked}
                  className="px-3.5"
                  style={{
                    minHeight: 44,
                    justifyContent: 'center',
                    borderRadius: 12,
                    borderWidth: 1,
                    borderColor: selected ? colors.primary : colors.border,
                    backgroundColor: selected ? colors.accentSoft : colors.card,
                    opacity: locked ? 0.6 : 1,
                  }}
                >
                  <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>
                    {minutes} minutes
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>
          <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
            Au-delà, vous pourrez marquer la réservation « Absent » et libérer la table.
          </Text>
        </View>
      ) : null}

      <View className="mt-5">
        <Input
          label="Taille de groupe maximale"
          value={value.maxPartySize}
          editable={!locked}
          onChangeText={(next) => onChange({ ...value, maxPartySize: next.replace(/[^0-9]/g, '') })}
          keyboardType="number-pad"
          helperText={`De 1 à ${OFFER_LIMITS.partySizeMax} personnes par réservation.`}
        />
      </View>
    </View>
  );
}

/** Les marques du réglage, de 10 à 50 par pas de 5. */
function rateMarks(): number[] {
  const marks: number[] = [];
  for (let rate = OFFER_LIMITS.depositRateMin; rate <= OFFER_LIMITS.depositRateMax; rate += OFFER_LIMITS.depositRateStep) {
    marks.push(rate);
  }
  return marks;
}

function Stepper({
  icon,
  label,
  disabled,
  onPress,
}: {
  icon: string;
  label: string;
  disabled: boolean;
  onPress: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled }}
      className="items-center justify-center"
      style={{
        width: 44,
        height: 44,
        borderRadius: 12,
        borderWidth: 1,
        borderColor: colors.border,
        opacity: disabled ? 0.4 : 1,
      }}
    >
      <Icon library="feather" name={icon} size={17} color={colors.text} />
    </TouchableOpacity>
  );
}
