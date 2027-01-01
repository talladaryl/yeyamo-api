import { useTypedT, useAppLanguage, useT } from '@/features/language/useT';
import { usePlaceCategories } from '@/features/places/placeReferences.hooks';
import { toActivePlaceCategoryOptions } from '@/features/places/place.categories';
import { useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { useQueryClient } from '@tanstack/react-query';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useCountryStore } from '@/features/country/country.store';
import { useCreateStore } from '@/features/create/create.store';
import { placeSuggestionKeys } from '@/features/places/placeSuggestions.hooks';
import { placesApi, type PlaceSuggestion, type PlaceSuggestionDuplicateCandidate } from '@/features/places/places.api';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import { suggestionSubmissionProblem, type SuggestionFieldTarget } from '@/features/places/suggestion-fields';
import { traceCreateRuntime } from '@/features/create/create.runtime-trace';

function statusDescription(translate: ReturnType<typeof useTypedT>, suggestion: PlaceSuggestion) {
  if (suggestion.status === 'APPROVED') return translate('create.yourSuggestionWasApproved');
  if (suggestion.status === 'REJECTED') return suggestion.moderationReason || translate('create.yourSuggestionWasDeclined');
  // T2-B 1.3. Le libellé demandé, mot pour mot.
  return translate('create.thankYouTheYeyamoTeamWillReview');
}

export default function SuggestPlaceReviewScreen() {
  const language = useAppLanguage();
  const t = useT();
  const router = useRouter();
  const queryClient = useQueryClient();
  const colors = useThemeStore((state) => state.colors);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  const placeForm = useCreateStore((state) => state.placeForm);
  const categories = usePlaceCategories();
  const selectedCategory = toActivePlaceCategoryOptions(categories.data ?? [], language)
    .find((item) => item.name === placeForm.category);
  const resetPlaceForm = useCreateStore((state) => state.resetPlaceForm);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /*
   * AP 2.2. Le champ que le serveur a nommé, et l'étape où il se corrige.
   *
   * <p>Les trois refus de production tenaient à un IDENTIFIANT administratif,
   * pas au texte de l'adresse ; l'application affichait pourtant « Cette adresse
   * n'est pas valide. » et laissait l'explorateur sur cet écran. Le serveur
   * nomme maintenant le champ, et ce bouton mène à l'étape qui le porte.</p>
   */
  const [errorTarget, setErrorTarget] = useState<SuggestionFieldTarget | null>(null);
  const [duplicates, setDuplicates] = useState<PlaceSuggestionDuplicateCandidate[]>([]);
  const [createdSuggestion, setCreatedSuggestion] = useState<PlaceSuggestion | null>(null);

  const submit = async () => {
    if (isSubmitting) return;
    const coordinates = placeForm.coordinates;
    if (!placeForm.name?.trim() || !placeForm.address?.trim() || !coordinates || !countryCode) {
      setError(t('create.enterThePlaceNameCountryAddressAnd'));
      return;
    }
    setError(null);
    setErrorTarget(null);
    setDuplicates([]);
    setIsSubmitting(true);
    traceCreateRuntime('PLACE_FORM_OPEN', { flow: 'place_suggestion' });
    try {
      const duplicateCheck = await placesApi.checkPlaceSuggestionDuplicates({
        name: placeForm.name.trim(),
        address: placeForm.address.trim(),
        countryCode,
        cityId: placeForm.city_id,
        latitude: coordinates.latitude,
        longitude: coordinates.longitude,
      });
      const candidates = duplicateCheck.possibleDuplicates ?? [];
      traceCreateRuntime('PLACE_DUPLICATE_CHECK', { flow: 'place_suggestion', candidateCount: candidates.length, certainCount: candidates.filter((candidate) => candidate.certain).length });
      const certain = candidates.filter((candidate) => candidate.certain);
      if (certain.length) {
        setDuplicates(candidates);
        setError(t('create.thisPlaceAlreadyExistsOrAnIdentical'));
        return;
      }
      setDuplicates(candidates);

      /*
       * 3b.2 (decision D1). Plus AUCUN televersement depuis ce parcours.
       *
       * Une boucle televersait ici chaque media choisi a l'etape 3, puis
       * `mediaIds` partait avec la suggestion. Daryl a tranche : l'image de
       * couverture ne concerne que le lieu publie par un PARTENAIRE. Une
       * suggestion est une proposition a verifier, pas une fiche.
       *
       * Ce que ce retrait ferme au passage : un explorateur ne televerse plus
       * rien depuis ce parcours, donc plus de metadonnees a retirer ni de GPS a
       * craindre sur ce chemin-la.
       */
      const created = await placesApi.suggestPlace({
        name: placeForm.name.trim(),
        address: placeForm.address.trim(),
        description: placeForm.description?.trim() || undefined,
        category: placeForm.category?.trim() || undefined,
        region: placeForm.region?.trim() || undefined,
        countryCode,
        administrativeAreaId: placeForm.administrative_area_id,
        cityId: placeForm.city_id,
        localityId: placeForm.locality_id,
        // D1 : une suggestion ne porte aucun media. Le champ reste dans le
        // contrat du serveur -- d'autres appelants peuvent en avoir -- mais ce
        // parcours-ci n'en envoie plus jamais.
        mediaIds: [],
        latitude: coordinates.latitude,
        longitude: coordinates.longitude,
      });
      setCreatedSuggestion(created);
      traceCreateRuntime('PLACE_STATUS_RESOLVED', { flow: 'place_suggestion', suggestionId: created.id, status: created.status });
      resetPlaceForm();
      void queryClient.invalidateQueries({ queryKey: placeSuggestionKeys.all });
    } catch (submissionError) {
      const problem = suggestionSubmissionProblem(
        getUserMessage(submissionError),
        normalizeApiError(submissionError).fieldErrors,
      );
      setError(problem.message);
      setErrorTarget(problem.target);
    } finally {
      setIsSubmitting(false);
    }
  };

  if (createdSuggestion) return <YeyamoFormScreen><View className="flex-1 items-center justify-center px-6">
    <View className="w-full rounded-3xl border p-6" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
      {/* T2-B : aucun emoji — règle de design du lot. L'icône Feather dit la
          même chose, et elle suit le thème. */}
      <View className="items-center"><Icon library="feather" name="map-pin" size={30} color={colors.primary} /></View>
      <Text className="mt-4 text-center text-2xl font-extrabold" style={{ color: colors.text }}>{t('create.suggestionSent')}</Text>
      <Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>{statusDescription(t, createdSuggestion)}</Text>
      <Text className="mt-2 text-center text-xs" style={{ color: colors.textMuted }}>{t('create.serverStatus')} {createdSuggestion.status}{createdSuggestion.media.length ? t('create.v0AttachedMediaFileS', { v0: String(createdSuggestion.media.length) }) : ''}</Text>
      <View className="mt-6 gap-3"><Button label={t('create.viewMySuggestions')} onPress={() => router.replace('/(profile)/place-suggestions')} /><Button label={t('create.backToExplore')} variant="secondary" onPress={() => router.replace('/(tabs)/explore')} /></View>
    </View>
  </View></YeyamoFormScreen>;

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={() => void submit()} continueLabel={t('create.submitSuggestion')} loading={isSubmitting} disabled={isSubmitting} />}>
    <YeyamoFormProgress currentStep={4} totalSteps={4} label={t('create.suggestPlace')} />
    <YeyamoFormStep title={t('create.reviewYourSuggestion')} description={t('create.wellCheckForDuplicatesBeforeSendingThe')}>
      <View className="gap-4">
        {error ? <View className="rounded-xl border p-4" style={{ borderColor: colors.primary, backgroundColor: colors.accentSoft }}>
          <Text className="text-sm" style={{ color: colors.text }}>{error}</Text>
          {errorTarget ? <TouchableOpacity
            className="mt-3"
            accessibilityRole="button"
            accessibilityLabel={t('create.correctV0StepV1', { v0: String(errorTarget.field), v1: String(errorTarget.step) })}
            onPress={() => router.push(errorTarget.route)}
          ><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{t('create.correctV0StepV1', { v0: errorTarget.field, v1: errorTarget.step })}</Text></TouchableOpacity> : null}
        </View> : null}
        {duplicates.length ? <View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}><Text className="text-sm font-bold" style={{ color: colors.text }}>{t('create.possibleDuplicatesFound')}</Text>{duplicates.map((candidate) => <View key={`${candidate.kind}-${candidate.id}`} className="mt-2"><Text className="text-sm" style={{ color: colors.text }}>{candidate.name}{candidate.certain ? ' ' + t('create.identical') : ' ' + t('create.needsReview')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{candidate.address} · {Math.round(candidate.distanceMeters)} m</Text></View>)}</View> : null}
        <ReviewCard title={t('create.thePlace')} onEdit={() => router.push('/(create)/suggest-place-step1')}><ReviewRow label={t('create.name')} value={placeForm.name || '—'} /><ReviewRow label={t('explore.filterSheet.category')} value={selectedCategory?.label || placeForm.category || t('places.categoryMissing')} /></ReviewCard>
        <ReviewCard title={t('support.privacySections.location.title')} onEdit={() => router.push('/(create)/suggest-place-step2')}><ReviewRow label={t('adventure.country')} value={countryCode ?? t('create.notSet')} /><ReviewRow label={t('create.administrativeArea')} value={placeForm.region || t('places.categoryMissing')} /><ReviewRow label={t('explore.preferences.city')} value={placeForm.city || t('places.categoryMissing')} /><ReviewRow label={t('create.locality')} value={placeForm.locality || t('places.categoryMissing')} /><ReviewRow label={t('create.address2')} value={placeForm.address || '—'} /></ReviewCard>
        <ReviewCard title={t('places.details')} onEdit={() => router.push('/(create)/suggest-place-details')}><ReviewRow label={t('events.description')} value={placeForm.description || t('create.noDescription')} /></ReviewCard>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}

function ReviewCard({ title, onEdit, children }: { title: string; onEdit: () => void; children: React.ReactNode }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}><View className="mb-3 flex-row items-center justify-between"><Text className="text-base font-bold" style={{ color: colors.text }}>{title}</Text><TouchableOpacity onPress={onEdit} accessibilityRole="button" accessibilityLabel={translate('create.editV0', { v0: String(title) })}><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{translate('common.edit')}</Text></TouchableOpacity></View>{children}</View>;
}

function ReviewRow({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-2"><Text className="text-xs" style={{ color: colors.textMuted }}>{label}</Text><Text className="text-sm" style={{ color: colors.text }}>{value}</Text></View>;
}
