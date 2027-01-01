import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Input } from '@/components/ui/Input';
import { useMyArtisan } from '@/features/artisans/artisans.hooks';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useCountryStore } from '@/features/country/country.store';

/**
 * CP 6.1 — l'étape 1 de « Présenter une œuvre ».
 *
 * <p>Constat de Daryl : le champ « Identifiant artisan » se saisissait à la
 * main, avec « UUID du profil artisan » pour indication. Personne ne connaît
 * l'identifiant technique de son propre profil, et une faute de frappe faisait
 * refuser la publication par le serveur, sans dire pourquoi.</p>
 *
 * <p>Le profil est désormais lu, jamais demandé. Il n'y en a qu'UN par compte :
 * {@code GET /api/v1/partners/me/artisan-profile} le résout depuis le jeton, et
 * {@code artisan_profiles} est clé sur le partenaire. La liste déroulante
 * envisagée par la consigne est donc sans objet — il n'y a rien à choisir.</p>
 *
 * <p>Sans profil : un encart le dit et mène à l'écran qui le crée, au lieu de
 * laisser remplir six étapes pour échouer à la septième.</p>
 */
export default function ArtworkBasicInformation() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const draft = useCreateStore((state) => state.artworkDraft);
  const setDraft = useCreateStore((state) => state.setArtworkDraft);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  const artisan = useMyArtisan();
  const partnerId = artisan.data?.partnerId ?? '';
  const hasArtisan = Boolean(partnerId);
  const valid = Boolean(draft.title?.trim() && draft.shortDescription?.trim() && hasArtisan);

  const next = () => {
    if (!countryCode) {
      Alert.alert(translate('create.countryRequired'), translate('create.chooseACountryInPreferencesBeforePublishing'));
      return;
    }
    if (!hasArtisan) {
      Alert.alert(translate('create.artisanProfileRequired'), translate('create.createAnArtisanProfileBeforePublishingArtwork'));
      return;
    }
    if (!valid) {
      Alert.alert(translate('create.completeTheDetails'), translate('create.enterATitleAndAShortDescription'));
      return;
    }
    // L'identifiant vient du profil, et la localisation de l'atelier avec lui :
    // c'est la seule source qui porte les bons identifiants (CP 6.2).
    setDraft({
      artisanPartnerId: partnerId,
      countryCode: artisan.data?.countryCode || countryCode,
      adminLevel1Id: artisan.data?.adminLevel1Id ?? undefined,
      cityId: artisan.data?.cityId ?? undefined,
    });
    router.push('/(create)/artwork/story');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={next} disabled={!valid} />}>
    <View className="px-4 pt-5"><YeyamoFormProgress currentStep={1} totalSteps={7} label={translate('create.createArtwork')} /></View>
    <YeyamoFormStep title={translate('create.introduceTheArtwork')} description={translate('create.describeThePieceAndTheWorkshopBehind')}>
      <View className="gap-4">
        <Input label={translate('create.title2')} value={draft.title ?? ''} onChangeText={(value) => setDraft({ title: value })} placeholder={translate('create.eGHeritageMask')} returnKeyType="next" />
        <Input label={translate('create.shortDescription')} value={draft.shortDescription ?? ''} onChangeText={(value) => setDraft({ shortDescription: value })} placeholder={translate('create.introduceItInOneSentence')} returnKeyType="done" />
      </View>

      {artisan.isLoading ? (
        <View className="mt-4 flex-row items-center gap-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <ActivityIndicator color={colors.primary} />
          <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('create.loadingYourArtisanProfile')}</Text>
        </View>
      ) : hasArtisan ? (
        <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('create.workshop')}</Text>
          <Text className="mt-0.5 text-sm font-bold" style={{ color: colors.text }}>{artisan.data?.displayName}</Text>
          <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
            {translate('create.thisArtworkWillAppearUnderThisArtisan')}
          </Text>
        </View>
      ) : (
        <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('create.artisanProfileRequired')}</Text>
          <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
            {translate('create.youNeedAnArtisanProfileToPublish')}
          </Text>
          <TouchableOpacity
            onPress={() => router.push('/(profile)/become-artisan')}
            className="mt-2 self-start px-3 py-2"
            style={{ borderRadius: 12, backgroundColor: colors.primary }}
            accessibilityRole="button"
            accessibilityLabel={translate('create.createMyArtisanProfile')}
          >
            <Text className="text-xs font-bold text-white">{translate('create.createMyArtisanProfile')}</Text>
          </TouchableOpacity>
        </View>
      )}
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
