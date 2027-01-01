import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { useMemo, useState } from 'react';
import { AdministrativeAreaFields, type AdministrativeAreaSelection } from '@/features/country/components/AdministrativeAreaFields';
import { CountryStatusPill } from '@/features/country/components/CountryStatusPill';
import { useCountries, useSelectCountry, useUpdateCountryLocation } from '@/features/country/country.hooks';
import { useCountryStore } from '@/features/country/country.store';
import { useRegions } from '@/features/explore/useExplore';
import { useExploreLocationStore } from '@/features/explore/explore-location.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

/**
 * This screen deliberately configures only the Explorer country, city and
 * region. Adventure criteria are chosen per adventure, not persisted here.
 */
export default function ExploreLocationScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const selectedCountryCode = useCountryStore((state) => state.selectedCountryCode);
  const selectedCityId = useCountryStore((state) => state.selectedCityId);
  const countryConfiguration = useCountryStore((state) => state.countryConfiguration);
  const selectedRegionId = useExploreLocationStore((state) => state.selectedRegionId);
  const setSelectedRegionId = useExploreLocationStore((state) => state.setSelectedRegionId);
  const countries = useCountries();
  /*
   * F4 b. Le composant partage porte desormais les requetes de zones et de
   * villes ; cet ecran ne retient que la ville choisie, qu'il enregistre.
   */
  const [area, setArea] = useState<AdministrativeAreaSelection>({});
  const regions = useRegions();
  const selectCountry = useSelectCountry();
  const updateLocation = useUpdateCountryLocation();

  const orderedCountries = useMemo(
    () => [...(countries.data ?? [])].sort((left, right) => (
      left.code === 'CM' ? -1 : right.code === 'CM' ? 1 : left.name.localeCompare(right.name)
    )),
    [countries.data],
  );

  /**
   * Changer de pays change le pays DU COMPTE (T2-A 4.2 b).
   *
   * <p><strong>Le défaut corrigé.</strong> Cet écran s'annonce « Pays et zone —
   * Choisissez où Explorer doit chercher », ce qui se lit comme une préférence
   * de découverte. Il appelle pourtant `useSelectCountry`, qui écrit
   * `PUT /users/me/location` : le pays du COMPTE change, sa ville est remise à
   * zéro, et avec eux tout ce que la configuration du nouveau pays n'ouvre pas —
   * la publication en premier. En production, le profil d'un ancien compte
   * portait `BJ` quand son compte d'authentification portait `CM`, et l'onglet
   * Créer était vide : c'est ce chemin-là.</p>
   *
   * <p>Le geste reste possible — il faut bien pouvoir changer de pays — mais il
   * devient EXPLICITE : on dit ce qu'il emporte, et on demande confirmation.
   * Aucune position GPS ni aucune adresse ne touche plus à ce réglage ; ce sont
   * les seules écritures de `country_code` sur un profil, avec le rattrapage
   * initial qui ne remplit que ce qui est vide.</p>
   */
  const chooseCountry = async (countryCode: string) => {
    if (countryCode === selectedCountryCode || selectCountry.isPending) return;
    const target = orderedCountries.find((country) => country.code === countryCode);
    const confirmed = await new Promise<boolean>((resolve) => {
      Alert.alert(
        t('explore.preferences.changeCountryLabel'),
        t('explore.preferences.countryChangeWarning', { country: target?.name ?? countryCode }),
        [
          { text: t('common.cancel'), style: 'cancel', onPress: () => resolve(false) },
          { text: t('explore.preferences.changeCountry'), onPress: () => resolve(true) },
        ],
        { cancelable: true, onDismiss: () => resolve(false) },
      );
    });
    if (!confirmed) return;
    try {
      await selectCountry.mutateAsync(countryCode);
      setSelectedRegionId(undefined);
    } catch {
      Alert.alert(t('auth.registerScreen.countryUnavailableTitle'), t('explore.preferences.countryRefused'));
    }
  };

  const chooseCity = async (cityId: string | null) => {
    if (!countryConfiguration || updateLocation.isPending) return;
    try {
      await updateLocation.mutateAsync({
        countryCode: countryConfiguration.code,
        cityId,
        timezone: countryConfiguration.defaultTimezone,
      });
    } catch {
      Alert.alert(t('explore.cityUnavailable'), t('explore.preferences.citySaveFailed'));
    }
  };

  return (
    <SafeAreaView className="flex-1" edges={['top']} style={{ backgroundColor: colors.background }}>
      <View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={() => router.back()} className="-ml-2 h-11 w-11 items-center justify-center" accessibilityRole="button" accessibilityLabel={t('common.back')}>
          <Ionicons name="chevron-back" size={24} color={colors.text} />
        </TouchableOpacity>
        <View className="ml-2 flex-1">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('explore.preferences.countryAndArea')}</Text>
          <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{t('explore.preferences.whereToSearch')}</Text>
        </View>
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: 36 }}>
        <Section title={t('explore.preferences.mainCountry')}>
          <Text className="px-4 pb-3 text-xs leading-5" style={{ color: colors.textSecondary }}>
            {t('explore.preferences.listSourceNote')}
          </Text>
          {countries.isLoading ? <View className="items-center py-5"><ActivityIndicator color={colors.primary} /></View> : null}
          {countries.isError ? <Text className="px-4 pb-4 text-sm" style={{ color: colors.textSecondary }}>{t('explore.preferences.countriesUnavailable')}</Text> : null}
          {orderedCountries.map((country, index) => {
            const active = country.code === selectedCountryCode;
            const disabled = country.status === 'DISABLED' || selectCountry.isPending;
            return (
              <TouchableOpacity
                key={country.code}
                onPress={() => void chooseCountry(country.code)}
                disabled={disabled}
                className="min-h-14 flex-row items-center px-4 py-3"
                style={{ borderTopWidth: index ? 1 : 0, borderColor: colors.border, opacity: country.status === 'DISABLED' ? 0.5 : 1 }}
                accessibilityRole="radio"
                accessibilityState={{ selected: active, disabled }}
              >
                <Text className="flex-1 font-semibold" style={{ color: colors.text }}>{country.flag} {country.name}</Text>
                <CountryStatusPill status={country.status} />
                {active ? <Ionicons name="checkmark-circle" size={22} color={colors.primary} style={{ marginLeft: 8 }} /> : null}
              </TouchableOpacity>
            );
          })}
        </Section>

        <Section title={t('explore.preferences.city')}>
          {/*
            F4 b. Les villes etaient toutes posees a plat, en pastilles : celles
            du pays entier, sans region. Avec les villes du Cameroun cela faisait
            une mosaique qu'il fallait parcourir des yeux. Region, puis
            arrondissement, puis ville -- par le MEME composant que la suggestion
            de lieu et le profil.

            « Toutes les villes » reste, et il reste PREMIER : c'est le choix le
            plus courant d'un filtre, et il ne doit pas se gagner en traversant
            trois listes.
          */}
          {!selectedCountryCode ? <Text className="px-4 py-4 text-sm" style={{ color: colors.textSecondary }}>{t('explore.preferences.chooseCountryFirst')}</Text> : null}
          {selectedCountryCode ? <View className="p-4">
            <Choice label={t('explore.preferences.allCities')} selected={selectedCityId === null} onPress={() => { setArea({}); void chooseCity(null); }} />
            <View className="mt-3">
              <AdministrativeAreaFields
                countryCode={selectedCountryCode}
                value={area}
                onChange={(next) => { setArea(next); if (next.cityId) void chooseCity(next.cityId); }}
                includeLocality={false}
              />
            </View>
          </View> : null}
        </Section>

        <Section title={t('explore.preferences.exploreRegion')}>
          <View className="p-4">
            <Choice label={t('explore.preferences.wholeCountry')} selected={selectedRegionId === undefined} onPress={() => setSelectedRegionId(undefined)} />
            {regions.isLoading ? <View className="items-center py-4"><ActivityIndicator color={colors.primary} /></View> : null}
            {regions.isError ? <Text className="py-3 text-sm" style={{ color: colors.textSecondary }}>{t('explore.preferences.regionsUnavailable')}</Text> : null}
            <View className="mt-2 flex-row flex-wrap gap-2">
              {(regions.data ?? []).map((region) => <Choice key={region.id} label={region.name} selected={region.id === selectedRegionId} onPress={() => setSelectedRegionId(region.id)} />)}
            </View>
          </View>
        </Section>
      </ScrollView>
    </SafeAreaView>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mt-6 px-4"><Text className="mb-3 text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{title}</Text><View className="overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>{children}</View></View>;
}

function Choice({ label, selected, onPress }: { label: string; selected: boolean; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="min-h-10 flex-row items-center rounded-full border px-3 py-2" style={{ borderColor: selected ? colors.primary : colors.border, backgroundColor: selected ? `${colors.primary}12` : colors.surface }} accessibilityRole="radio" accessibilityState={{ selected }}><Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>{label}</Text>{selected ? <Ionicons name="checkmark" size={15} color={colors.primary} style={{ marginLeft: 4 }} /> : null}</TouchableOpacity>;
}
