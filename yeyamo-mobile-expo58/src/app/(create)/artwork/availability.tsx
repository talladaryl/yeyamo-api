import { useTypedT } from '@/features/language/useT';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';
import { useCountryFeature } from '@/features/country/country.hooks';
import { useCountryStore } from '@/features/country/country.store';
import { useThemeStore } from '@/features/theme/theme.store';

function getStatuses(translate: ReturnType<typeof useTypedT>) {
  return [['DISPLAY_ONLY', translate('create.displayOnly')], ['AVAILABLE', translate('explore.advanced.forSale')], ['ON_ORDER', translate('create.madeToOrder')]] as const;
}
function getSales(translate: ReturnType<typeof useTypedT>) {
  return [['FIXED_PRICE', translate('create.fixedPrice')], ['ON_REQUEST', translate('create.priceOnRequest')], ['CUSTOM_ORDER', translate('create.customOrder')]] as const;
}

export default function ArtworkAvailability() {
  const translate = useTypedT();
  const statuses = getStatuses(translate);
  const sales = getSales(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const draft = useCreateStore((state) => state.artworkDraft);
  const setDraft = useCreateStore((state) => state.setArtworkDraft);
  const currency = useCountryStore((state) => state.countryConfiguration?.defaultCurrencyCode);
  const commerceEnabled = useCountryFeature('artisanCommerceEnabled');
  const paymentsEnabled = useCountryFeature('paymentsEnabled');
  const commercialEnabled = Boolean(currency && commerceEnabled && paymentsEnabled);
  const selectStatus = (value: ReturnType<typeof getStatuses>[number][0]) => {
    if (value !== 'DISPLAY_ONLY' && !commercialEnabled) {
      Alert.alert(translate('create.salesUnavailable'), translate('create.artworkSalesArentEnabledInThisCountry'));
      return;
    }
    setDraft({ availabilityStatus: value });
  };
  const next = () => {
    if (draft.availabilityStatus !== 'DISPLAY_ONLY' && draft.saleType === 'FIXED_PRICE' && !draft.amount) {
      Alert.alert(translate('create.priceRequired'), translate('create.enterTheSellingPrice'));
      return;
    }
    router.push('/(create)/artwork/review');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={next} continueLabel={translate('create.reviewSummary')} />}>
    <View className="px-4 pt-5"><YeyamoFormProgress currentStep={6} totalSteps={7} label={translate('create.createArtwork')} /></View>
    <YeyamoFormStep title={translate('create.availabilityAndSales')} description={translate('create.youCanPublishWithoutOfferingThePiece')}>
      {!commercialEnabled ? <Text className="mb-4 text-sm" style={{ color: colors.textSecondary }}>{translate('create.salesOptionsAreUnavailableInThisCountry')}</Text> : null}
      <Text className="mb-2 text-sm font-medium" style={{ color: colors.textSecondary }}>{translate('create.status')}</Text>
      <View className="gap-2">{statuses.map(([value, label]) => <TouchableOpacity key={value} onPress={() => selectStatus(value)} className="rounded-xl border p-4" style={{ borderColor: draft.availabilityStatus === value ? colors.primary : colors.border, backgroundColor: draft.availabilityStatus === value ? `${colors.primary}12` : colors.card, opacity: value === 'DISPLAY_ONLY' || commercialEnabled ? 1 : 0.5 }} accessibilityRole="radio" accessibilityState={{ selected: draft.availabilityStatus === value }}><Text className="font-semibold" style={{ color: colors.text }}>{label}</Text></TouchableOpacity>)}</View>
      {commercialEnabled && (draft.availabilityStatus === 'AVAILABLE' || draft.availabilityStatus === 'ON_ORDER') ? <>
        <Text className="mb-2 mt-6 text-sm font-medium" style={{ color: colors.textSecondary }}>{translate('offers.offer')}</Text>
        <View className="flex-row flex-wrap gap-2">{sales.map(([value, label]) => <TouchableOpacity key={value} onPress={() => setDraft({ saleType: value })} className="rounded-full border px-3 py-2" style={{ borderColor: draft.saleType === value ? colors.primary : colors.border }} accessibilityRole="radio" accessibilityState={{ selected: draft.saleType === value }}><Text style={{ color: colors.text }}>{label}</Text></TouchableOpacity>)}</View>
        {draft.saleType === 'FIXED_PRICE' ? <View className="mt-4 flex-row gap-3"><Input containerClassName="flex-1" label={translate('create.priceV0', { v0: String(currency) })} value={draft.amount ?? ''} onChangeText={(value) => setDraft({ amount: value, currencyCode: currency })} keyboardType="decimal-pad" /><Input containerClassName="flex-1" label={translate('events.quantity')} value={draft.availableQuantity ? String(draft.availableQuantity) : '1'} onChangeText={(value) => setDraft({ availableQuantity: Math.max(1, Number(value) || 1) })} keyboardType="number-pad" returnKeyType="done" /></View> : null}
      </> : null}
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
