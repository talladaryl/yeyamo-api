import { categoryLabel } from '@/features/places/place-cover';
import { getUserMessage } from '@/services/api/errors';
import { useRef, useState } from 'react';
import { Alert, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { Stepper } from '@/components/ui/Stepper';
import { CTAButton } from '@/components/ui/CTAButton';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { usePartnerStore } from '@/features/partner/partner.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { partnerApi } from '@/features/partner/partner.api';
import { placesApi } from '@/features/places/places.api';
import { createIdempotencyKey } from '@/services/api/contracts';
import { PLACE_COVER_REQUIRED_KEY } from '@/components/places/PlacePhotosEditor';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';



export default function AddPlaceStep4Screen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const sessionMode = useAuthStore((state) => state.sessionMode);
  const isDemo = sessionMode?.startsWith('demo-') ?? false;
  const { placeForm, resetPlaceForm } = usePartnerStore();
  const [isPublishing, setIsPublishing] = useState(false);

  /*
   * G0.3 — la garde SYNCHRONE du double appui.
   *
   * <p>`isPublishing` est un état : `setIsPublishing(true)` ne prend effet qu'au
   * rendu suivant. Deux appuis dans la même image passaient donc tous les deux,
   * et le bouton désactivé n'y pouvait rien — il ne se désactive qu'au rendu.
   * Un `useRef` change de valeur TOUT DE SUITE : le second appui est refusé
   * avant même de lire le formulaire.</p>
   */
  const inFlight = useRef(false);

  /*
   * G0.3 — la clé de tentative, UNE par soumission.
   *
   * <p>Tirée au premier envoi et gardée jusqu'au succès : un renvoi après une
   * coupure, ou un appui qui aurait franchi la garde, désigne la MÊME tentative,
   * et le serveur rend le lieu déjà créé au lieu d'en créer un second. Elle est
   * remise à zéro après un succès, pour que la création suivante soit bien une
   * nouvelle tentative.</p>
   */
  const submissionKey = useRef<string | null>(null);

  const handlePublish = async () => {
    if (inFlight.current) {
      return;
    }
    if (isDemo) {
      resetPlaceForm();
      router.push('/(tabs)/explore');
      return;
    }
    if (!placeForm.categoryId || !placeForm.regionId || !placeForm.cityId || !placeForm.name || !placeForm.coordinates || !placeForm.exact_address) {
      Alert.alert(t('partner.incompleteDetails'), t('partner.goBackAndCompleteThePlaceDetails'));
      return;
    }
    /*
     * P2 a. Pas de publication sans couverture.
     *
     * <p>Le bouton de l'étape « Photos » est déjà désactivé sans photo, mais un
     * retour en arrière puis un envoi direct depuis l'aperçu contournerait
     * l'écran. Le serveur refuse de son côté (`PLACE_COVER_REQUIRED`) ; ici, la
     * personne reçoit le message avant la requête.</p>
     */
    if ((placeForm.mediaIds ?? []).length === 0) {
      Alert.alert(t('places.photoNotAdded'), t(PLACE_COVER_REQUIRED_KEY));
      return;
    }
    inFlight.current = true;
    setIsPublishing(true);
    if (!submissionKey.current) {
      submissionKey.current = createIdempotencyKey();
    }
    try {
      const partner = await partnerApi.me();
      if (partner.status !== 'APPROVED') {
        Alert.alert(t('partner.partnerNotApproved'), t('partner.yourPartnerAccountMustBeApprovedBefore'));
        return;
      }
      await placesApi.createPlace({
        idempotencyKey: submissionKey.current,
        partnerId: partner.id,
        categoryId: placeForm.categoryId,
        regionId: placeForm.regionId,
        cityId: placeForm.cityId,
        name: placeForm.name,
        latitude: placeForm.coordinates.latitude,
        longitude: placeForm.coordinates.longitude,
        address: placeForm.exact_address,
        phone: placeForm.phone || undefined,
        website: placeForm.website || undefined,
        /*
         * P2 d. La galerie part AVEC le lieu : c'est elle qui alimente
         * `place.events`, puis `catalog_asset_media`, puis
         * `discovery_documents.cover_media_id`, puis les cartes d'Explorer.
         * L'ordre est celui de la liste — la première est la couverture.
         */
        media: (placeForm.mediaIds ?? []).map((mediaId, index) => ({
          mediaId,
          type: 'IMAGE' as const,
          displayOrder: index,
        })),
      });
      resetPlaceForm();
      // La tentative est close : la prochaine création en ouvrira une nouvelle.
      submissionKey.current = null;
      /*
       * T2-B 1.2. Un partenaire approuvé PUBLIE. Le message annonçait un
       * brouillon « vérifié avant publication » — ce qui n'arrivait jamais,
       * puisque rien ne vérifiait les brouillons.
       */
      Alert.alert(t('partner.venuePublished'), t('partner.yourVenueIsLiveOnYourProfile'), [
        { text: t('common.continue'), onPress: () => router.replace('/(tabs)/explore') },
      ]);
    } catch (error) {
      Alert.alert(t('partner.couldntCreate'), getUserMessage(error));
    } finally {
      inFlight.current = false;
      setIsPublishing(false);
    }
  };

  /*
   * T2-A 3.2 : l'en-tête est déclaré dans `(partner)/_layout.tsx`.
   * T2-B 2.2 : le pied partagé remplace la barre `absolute bottom-0`.
   */
  return <YeyamoFormScreen
    footer={<View className="flex-row gap-3 px-4 py-3"><View className="flex-1"><CTAButton title={t('common.back')} variant="secondary" onPress={() => router.back()} disabled={isPublishing} /></View><View className="flex-1"><CTAButton title={isDemo ? t('partner.publishPlace') : t('partner.savePlace')} onPress={handlePublish} loading={isPublishing} disabled={isPublishing} /></View></View>}
  >
    <View><View className="px-4 py-6"><Stepper currentStep={5} totalSteps={5} /><View className="mb-6 mt-4 items-center"><View className="mb-4 h-24 w-24 items-center justify-center rounded-full bg-[#EF4444]/20"><Icon library="ionicons" name="checkmark-circle" size={48} color={colors.primary} /></View><Text className="mb-2 text-lg font-bold" style={{ color: colors.text }}>{t('partner.preview')}</Text><Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{t('partner.checkTheDetailsBeforeSubmitting')}</Text></View>
      <View className="mb-6 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="p-4"><Text className="mb-1 text-lg font-bold" style={{ color: colors.text }}>{placeForm.name || t('partner.placeNotSpecified')}</Text><Text className="text-sm" style={{ color: colors.textSecondary }}>{!placeForm.categoryId && placeForm.category?.startsWith('demo')
              ? t(`partner.${placeForm.category}`)
              : categoryLabel({ slug: placeForm.categorySlug, name: placeForm.category }) || t('partner.categoryNotSpecified')}</Text>
        <Detail label={t('create.address2')} value={placeForm.exact_address} /><Detail label={t('explore.preferences.city')} value={[placeForm.city, placeForm.region].filter(Boolean).join(', ')} /><Detail label={t('auth.registerScreen.phone')} value={placeForm.phone} /><Detail label={t('partner.email')} value={placeForm.contact_email} /><Detail label={t('places.website')} value={placeForm.website} />
      </View></View>
      <View className="flex-row rounded-xl border p-4" style={{ backgroundColor: colors.accentSoft, borderColor: colors.border }}><Icon library="ionicons" name="information-circle" size={20} color={colors.primary} /><Text className="ml-3 flex-1 text-xs leading-5" style={{ color: colors.textSecondary }}>{t('partner.onlySupportedFieldsAreSubmittedAdditionalEditorial')}</Text></View>
    </View></View>
  </YeyamoFormScreen>;
}

function Detail({ label, value }: { label: string; value?: string }) {
  const colors = useThemeStore((state) => state.colors);
  return value ? <View className="mt-4"><Text className="mb-1 text-xs font-medium" style={{ color: colors.textSecondary }}>{label}</Text><Text className="text-sm" style={{ color: colors.text }}>{value}</Text></View> : null;
}
