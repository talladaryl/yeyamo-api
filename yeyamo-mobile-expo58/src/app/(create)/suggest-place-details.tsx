import { useTypedT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';

export default function SuggestPlaceDetailsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const initial = useRef(useCreateStore.getState().placeForm).current;
  const setPlaceForm = useCreateStore((state) => state.setPlaceForm);
  const setPlaceStep = useCreateStore((state) => state.setPlaceStep);
  const [description, setDescription] = useState(initial.description ?? '');

  const continueToReview = () => {
    setPlaceForm({ description: description.trim() });
    setPlaceStep(4);
    router.push('/(create)/suggest-place-review');
  };


  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToReview} continueLabel={translate('create.reviewSuggestion')} />}>
    <YeyamoFormProgress currentStep={3} totalSteps={4} label={translate('create.suggestPlace')} />
    {/*
      3b.2 (décision D1). Une suggestion d'explorateur ne porte AUCUNE image.

      Cet écran avait un sélecteur de galerie, un appareil photo, un éditeur de
      filtres et un téléversement vers media-service. Daryl a tranché : l'image de
      couverture ne concerne que le lieu publié par un PARTENAIRE, à la création
      et à la modification. Une suggestion est une proposition à vérifier, pas une
      fiche : les photos viendront du partenaire ou de l'équipe, après validation.

      Ce qui disparaît avec le sélecteur : un explorateur n'a plus de raison de
      téléverser quoi que ce soit depuis ce parcours — donc plus de métadonnées à
      retirer, plus de GPS à craindre, et une étape de moins avant l'envoi.
    */}
    <YeyamoFormStep title={translate('create.addAFewDetails')} description={translate('create.oneSentenceIsEnoughOurTeamReviews')}>
      <View className="gap-5">
        <Input label={translate('create.descriptionOptional')} value={description} onChangeText={setDescription} placeholder={translate('create.whatVisitorsCanDiscoverHowToGet')} multiline />
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
