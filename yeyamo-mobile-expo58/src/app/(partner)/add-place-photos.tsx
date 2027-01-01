import { Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Stepper } from '@/components/ui/Stepper';
import { CTAButton } from '@/components/ui/CTAButton';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { PlacePhotosEditor, PLACE_COVER_REQUIRED_KEY } from '@/components/places/PlacePhotosEditor';
import { usePartnerStore } from '@/features/partner/partner.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

/**
 * L'étape « Photos » d'un lieu de partenaire (P2 a).
 *
 * <p><strong>Ce qui manquait.</strong> Le parcours de création d'un lieu ne
 * demandait AUCUNE image — ni à l'étape des références, ni à celle de la
 * localisation, ni à l'aperçu. Les six lieux publiés en production n'ont donc
 * aucune photo, et les cartes d'Explorer n'affichaient que le repli de leur
 * catégorie.</p>
 *
 * <p>« Continuer » reste désactivé tant qu'il n'y a pas de couverture, avec le
 * message exact de la consigne. Le même contrôle existe côté serveur
 * (`PLACE_COVER_REQUIRED`) : un écran n'est pas une règle métier.</p>
 */
export default function AddPlacePhotosScreen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const { placeForm, setPlaceForm } = usePartnerStore();
  const mediaIds = placeForm.mediaIds ?? [];
  const hasCover = mediaIds.length > 0;

  return (
    <YeyamoFormScreen
      footer={(
        <View className="px-4 py-3">
          {!hasCover ? (
            <Text className="mb-2 text-center text-xs" style={{ color: colors.textSecondary }}>
              {t(PLACE_COVER_REQUIRED_KEY)}
            </Text>
          ) : null}
          <View className="flex-row gap-3">
            <View className="flex-1">
              <CTAButton title={t('common.back')} variant="secondary" onPress={() => router.back()} />
            </View>
            <View className="flex-1">
              <CTAButton
                title={t('common.continue')}
                onPress={() => router.push('/(partner)/add-place-step4')}
                disabled={!hasCover}
              />
            </View>
          </View>
        </View>
      )}
    >
      <View className="px-4 py-6">
        <Stepper currentStep={4} totalSteps={5} />
        <Text className="mb-2 mt-4 text-xl font-extrabold" style={{ color: colors.text }}>{t('places.photos')}</Text>
        <PlacePhotosEditor
          mediaIds={mediaIds}
          onChange={(next) => setPlaceForm({ mediaIds: next })}
        />
      </View>
    </YeyamoFormScreen>
  );
}
