import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Controller, useForm, useWatch } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Text, TouchableOpacity, View } from 'react-native';

import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useCountryStore } from '@/features/country/country.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { cashInOperatorLabel, cashInOperatorsForCountry, type CashInOperator } from '@/features/payments/cash-in';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';

function getMobileMoneySchema(translate: ReturnType<typeof useTypedT>) {
  return z.object({
  operator: z.string().min(1, translate('payment.chooseAMobileMoneyProvider')),
  phoneNumber: z.string().regex(/^\d{6,15}$/, translate('payment.enterYourMobileMoneyNumberWithoutThe')),
});
}

type MobileMoneyFormValues = z.infer<ReturnType<typeof getMobileMoneySchema>>;

export interface MobileMoneyPaymentValues {
  operator: CashInOperator;
  phoneNumber: string;
}

interface MobileMoneyFormProps {
  amount?: number | null;
  currency?: string | null;
  /** Ce que la personne achete, pour le recapitulatif. Facultatif. */
  itemLabel?: string | null;
  submitLabel: string;
  isSubmitting?: boolean;
  disabled?: boolean;
  onSubmit: (values: MobileMoneyPaymentValues) => Promise<void> | void;
}

/**
 * Le Cameroun, seul pays a format strict en V1 : neuf chiffres, commencant
 * par 6. Les autres pays declares par le deploiement gardent leur longueur.
 */
const CAMEROON = 'CM';
const CAMEROON_DIGITS = 9;
const MAX_DIGITS = 15;

/** Combien de chiffres ce pays attend, au plus. */
function digitLimit(countryCode?: string | null): number {
  return countryCode?.toUpperCase() === CAMEROON ? CAMEROON_DIGITS : MAX_DIGITS;
}

/**
 * Groupe les chiffres pendant la frappe : `6XX XX XX XX` au Cameroun.
 *
 * <p>C'est la facon dont un numero camerounais se lit et se dicte. Le groupage
 * n'est qu'un affichage : seuls les chiffres partent au serveur, qui les
 * normalise lui-meme (`MobileMoneyPhoneNumber`). Ailleurs, les chiffres sont
 * laisses tels quels -- grouper par 3-2-2-2 un numero de dix chiffres le
 * rendrait moins lisible, pas plus.</p>
 */
function groupNationalNumber(digits: string, countryCode?: string | null): string {
  const clean = digits.replace(/\D/g, '').slice(0, digitLimit(countryCode));
  if (countryCode?.toUpperCase() !== CAMEROON) return clean;
  const parts = [clean.slice(0, 3), clean.slice(3, 5), clean.slice(5, 7), clean.slice(7, 9)];
  return parts.filter((part) => part.length > 0).join(' ');
}

function formatAmount(amount: number, currency: string) {
  return currency === 'XAF' || currency === 'FCFA'
    ? localized.formatAmount(amount)
    : `${localized.formatNumber(Math.round(amount))} ${currency}`;
}

export function MobileMoneyForm({ amount, currency, itemLabel, submitLabel, isSubmitting = false, disabled = false, onSubmit }: MobileMoneyFormProps) {
  const translate = useTypedT();
  const mobileMoneySchema = getMobileMoneySchema(translate);
  const colors = useThemeStore((state) => state.colors);
  const country = useCountryStore((state) => state.countryConfiguration);
  const callingCode = country?.callingCode?.trim() || null;
  const operators = cashInOperatorsForCountry(country?.code);
  // Le numero du profil, s'il y en a un : la personne n'a pas a le retaper.
  // Seuls les chiffres nationaux sont conserves -- l'indicatif est affiche a
  // part, dans une case fixe.
  const profilePhone = useAuthStore((state) => state.user?.phone);
  const prefilled = (profilePhone ?? '')
    .replace(/\D/g, '')
    .replace(new RegExp(`^${(callingCode ?? '').replace(/\D/g, '')}`), '')
    .slice(-digitLimit(country?.code));

  const { control, handleSubmit, formState: { errors } } = useForm<MobileMoneyFormValues>({
    resolver: zodResolver(mobileMoneySchema),
    defaultValues: {
      operator: operators[0] ?? '',
      phoneNumber: prefilled.length >= 8 ? prefilled : '',
    },
  });

  const unavailable = !callingCode || operators.length === 0;

  /**
   * Ce que la personne a choisi, pour le recapitulatif.
   *
   * <p>`watch` plutot que l'etat de soumission : le recapitulatif doit suivre
   * la frappe, pas attendre la validation.</p>
   */
  const selectedOperator = useWatch({ control, name: 'operator' });
  const typedNumber = useWatch({ control, name: 'phoneNumber' }) ?? '';

  /**
   * « Payer » reste desactive tant que l'operateur et le numero ne sont pas
   * valides. Le schema zod exige la meme chose, mais desactiver le bouton
   * evite un aller-retour pour rien.
   */
  const ready = Boolean(selectedOperator)
    && operators.includes(selectedOperator as CashInOperator)
    && typedNumber.replace(/\D/g, '').length === digitLimit(country?.code);
  return <View className="gap-4 rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
    <View className="gap-1">
      <Text className="text-base font-semibold" style={{ color: colors.text }}>{translate('payment.mobileMoneyPayment')}</Text>
      {amount != null && currency ? <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.amountDue')} {formatAmount(amount, currency)}</Text> : <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.theServerConfirmsTheFinalAmount')}</Text>}
      <Text className="text-xs" style={{ color: colors.textSecondary }}>{country && callingCode ? translate('payment.paymentCountryV0V1', { v0: String(country.name), v1: String(callingCode) }) : translate('payment.chooseAnActiveCountryInPreferencesBefore')}</Text>
      {callingCode && operators.length === 0 ? <Text className="text-xs text-[#B91C1C]">{translate('payment.cashInIsntAvailableInThisCountry')}</Text> : null}
    </View>
    <Controller control={control} name="operator" render={({ field: { onChange, value } }) => (
      <View className="gap-2">
        <Text className="text-sm font-medium" style={{ color: colors.textSecondary }}>{translate('payment.provider')}</Text>
        <View className="flex-row flex-wrap gap-3">
          {operators.map((operator) => {
            const selected = value === operator;
            return (
              <TouchableOpacity
                key={operator}
                onPress={() => onChange(operator)}
                disabled={unavailable || disabled || isSubmitting}
                activeOpacity={0.8}
                className="flex-1 justify-center rounded-xl px-4"
                style={{
                  minWidth: '45%',
                  height: 64,
                  backgroundColor: colors.surface,
                  borderWidth: selected ? 2 : 1,
                  borderColor: selected ? colors.primary : colors.border,
                }}
                accessibilityRole="radio"
                accessibilityState={{ selected, disabled: unavailable || disabled || isSubmitting }}
                accessibilityLabel={cashInOperatorLabel(operator)}
              >
                <View className="flex-row items-center justify-between">
                  <Text className="flex-1 pr-2 font-semibold" style={{ color: colors.text }}>
                    {cashInOperatorLabel(operator)}
                  </Text>
                  {selected ? <Icon library="feather" name="check" size={18} color={colors.primary} /> : null}
                </View>
              </TouchableOpacity>
            );
          })}
        </View>
        {errors.operator?.message ? <Text className="text-xs" style={{ color: colors.danger }}>{errors.operator.message}</Text> : null}
      </View>
    )} />
    <Controller control={control} name="phoneNumber" render={({ field: { onChange, onBlur, value } }) => <View className="gap-1"><Text className="text-sm font-medium" style={{ color: colors.textSecondary }}>{translate('payment.mobileMoneyNumber')}</Text><View className="flex-row items-center gap-2"><View className="rounded-xl border px-3 py-3" style={{ borderColor: colors.borderSoft, backgroundColor: colors.surface }}><Text style={{ color: colors.textSecondary }}>{callingCode ?? '—'}</Text></View><Input containerClassName="flex-1" value={groupNationalNumber(value, country?.code)} onBlur={onBlur} onChangeText={(nextValue) => onChange(nextValue.replace(/\D/g, '').slice(0, digitLimit(country?.code)))} keyboardType="phone-pad" placeholder={country?.code?.toUpperCase() === CAMEROON ? '6XX XX XX XX' : translate('payment.numberWithoutCountryCode')} error={errors.phoneNumber?.message} editable={!unavailable && !disabled && !isSubmitting} /></View></View>} />
    <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('payment.enterTheNumberWithoutTheCountryCode')}</Text>

    {/*
      Le recapitulatif, juste avant de payer. Un paiement Mobile Money debite
      un numero que la personne a tape : elle doit pouvoir le relire en entier,
      avec l'indicatif, avant de valider.
    */}
    {ready && amount != null && currency ? <View className="gap-2 rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
      {itemLabel ? <View className="flex-row items-start justify-between gap-3">
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.youreBuying')}</Text>
        <Text className="flex-1 text-right text-sm font-semibold" style={{ color: colors.text }}>{itemLabel}</Text>
      </View> : null}
      <View className="flex-row items-center justify-between">
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.amount')}</Text>
        <Text className="text-base font-extrabold" style={{ color: colors.text }}>{formatAmount(amount, currency)}</Text>
      </View>
      <View className="flex-row items-center justify-between">
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.provider')}</Text>
        <Text className="text-sm font-semibold" style={{ color: colors.text }}>{cashInOperatorLabel(selectedOperator)}</Text>
      </View>
      <View className="flex-row items-center justify-between">
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('payment.number')}</Text>
        <Text className="text-sm font-semibold" style={{ color: colors.text }}>{callingCode} {groupNationalNumber(typedNumber, country?.code)}</Text>
      </View>
    </View> : null}

    <Button label={submitLabel} onPress={handleSubmit(async (values) => { if (unavailable || !operators.includes(values.operator as CashInOperator)) return; await onSubmit({ operator: values.operator as CashInOperator, phoneNumber: `${callingCode}${values.phoneNumber.replace(/^0+/, '')}` }); })} isLoading={isSubmitting} disabled={!ready || unavailable || disabled || isSubmitting} />
  </View>;
}
