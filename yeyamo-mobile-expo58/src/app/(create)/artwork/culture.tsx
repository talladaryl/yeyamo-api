import { useTypedT } from '@/features/language/useT';
import { Alert, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Input } from '@/components/ui/Input';
import { useMyArtisan } from '@/features/artisans/artisans.hooks';
import { useCreateStore } from '@/features/create/create.store';
import { useCountryStore } from '@/features/country/country.store';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * CP 6.2 — l'ancrage culturel de l'œuvre.
 *
 * <p>Cette étape demandait TROIS identifiants techniques à la main :
 * « Région — Identifiant de région », « Ville — Identifiant de ville » et
 * « Contenu culturel lié — UUID du contenu ». Aucun partenaire ne connaît ces
 * valeurs, et les trois sont facultatives côté serveur
 * ({@code ArtworkService.create} ne valide que le pays).</p>
 *
 * <p><strong>Le choix, et pourquoi.</strong> La région et la ville sont
 * désormais <strong>héritées du profil artisan</strong>, qui les porte déjà
 * ({@code Artisan.adminLevel1Id}, {@code Artisan.cityId}) : c'est la seule source
 * qui détient les bons identifiants, et l'atelier ne déménage pas d'une œuvre à
 * l'autre. Le champ « Contenu culturel lié » est <strong>retiré</strong> : il est
 * facultatif, le serveur ne s'en sert que pour le stocker, et aucun écran de
 * recherche de contenu culturel ne pourrait en faire un choix utilisable — le
 * demander sous forme d'UUID était une impasse. L'étape reste, parce que
 * « Communauté / culture » a du sens pour qui lit l'œuvre : ce libellé apparaît
 * dans la fiche publique.</p>
 */
export default function ArtworkCulture() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const draft = useCreateStore((state) => state.artworkDraft);
  const setDraft = useCreateStore((state) => state.setArtworkDraft);
  const selectedCountryCode = useCountryStore((state) => state.selectedCountryCode);
  const artisan = useMyArtisan();
  const countryCode = draft.countryCode ?? artisan.data?.countryCode ?? selectedCountryCode ?? '';

  const next = () => {
    if (!countryCode) {
      Alert.alert(translate('create.countryRequired'), translate('create.chooseACountryInPreferencesFirst'));
      return;
    }
    setDraft({
      countryCode,
      // Hérités de l'atelier, jamais saisis.
      adminLevel1Id: draft.adminLevel1Id ?? artisan.data?.adminLevel1Id ?? undefined,
      cityId: draft.cityId ?? artisan.data?.cityId ?? undefined,
    });
    router.push('/(create)/artwork/materials');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={next} />}>
    <View className="px-4 pt-5"><YeyamoFormProgress currentStep={3} totalSteps={7} label={translate('create.createArtwork')} /></View>
    <YeyamoFormStep title={translate('create.culturalRoots')} description={translate('create.connectTheArtworkToAPlaceAnd')}>
      <View className="gap-4">
        <Input label={translate('adventure.country')} value={countryCode} editable={false} placeholder={translate('create.selectACountryInPreferences')} />
        <Input label={translate('create.communityOrCulture')} value={draft.culturalCommunity ?? ''} onChangeText={(value) => setDraft({ culturalCommunity: value })} placeholder={translate('create.eGBamilK')} returnKeyType="done" />
      </View>
      {/* CP 6.2. La provenance ne se saisit plus : elle vient de l'atelier. */}
      <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
        <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>
          {translate('create.theArtworkUsesTheRegionAndCity')}
        </Text>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
