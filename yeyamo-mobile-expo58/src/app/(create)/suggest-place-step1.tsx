import { useAppLanguage, useT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { FormSelect } from '@/components/ui/FormSelect';
import { Input } from '@/components/ui/Input';
import { useCountryStore } from '@/features/country/country.store';
import { useCreateStore } from '@/features/create/create.store';
import { toActivePlaceCategoryOptions } from '@/features/places/place.categories';
import { usePlaceCategories } from '@/features/places/placeReferences.hooks';
import { useThemeStore } from '@/features/theme/theme.store';

export default function SuggestPlaceStep1Screen() {
  const language = useAppLanguage();
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initial = useRef(useCreateStore.getState().placeForm).current;
  const setPlaceForm = useCreateStore((state) => state.setPlaceForm);
  const setPlaceStep = useCreateStore((state) => state.setPlaceStep);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  const categories = usePlaceCategories();
  const [name, setName] = useState(initial.name ?? '');
  const [category, setCategory] = useState(initial.category ?? '');

  const continueToLocation = () => {
    if (!name.trim()) return;
    setPlaceForm({ name: name.trim(), category });
    setPlaceStep(2);
    router.push('/(create)/suggest-place-step2');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToLocation} disabled={!name.trim()} />}>
    <YeyamoFormProgress currentStep={1} totalSteps={4} label={t('create.suggestPlace')} />
    <YeyamoFormStep title={t('create.whichPlaceWouldYouLikeToSuggest')} description={t('create.wellReviewThisSuggestionBeforePublishingIt')}>
      <View className="gap-5">
        <Input label={t('create.placeName')} value={name} onChangeText={setName} placeholder={t('create.eGLimbeBotanicGarden')} maxLength={120} autoCapitalize="words" returnKeyType="next" />
        <FormSelect label={t('explore.filterSheet.category')} value={category} options={toActivePlaceCategoryOptions(categories.data ?? [], language).map((item) => ({ ...item, value: item.name }))} onChange={setCategory} placeholder={categories.isLoading ? t('places.loadingCategories') : t('places.chooseCategory')} />
        {categories.isError ? <Text className="-mt-3 text-xs" style={{ color: colors.textSecondary }}>{t('create.categoriesAreTemporarilyUnavailableYouCanSubmit')}</Text> : null}
        {/* T2-B 2.1. Retiré : c'est la même information que la catégorie, et le
            serveur la déduit désormais (`PlaceTypes`, place-service). */}
        <View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.accentSoft }}>
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{t('create.country')} {countryCode ?? t('create.notSetInYourProfile')}</Text>
          <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>{t('create.nextEnterTheRegionCityAndAddress')}</Text>
        </View>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
