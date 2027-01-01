import { useTypedT } from '@/features/language/useT';
import { Alert, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';

export default function ArtworkStory() {
  const translate = useTypedT();
  const router = useRouter();
  const draft = useCreateStore((state) => state.artworkDraft);
  const setDraft = useCreateStore((state) => state.setArtworkDraft);
  const valid = Boolean(draft.story?.trim());
  const next = () => {
    if (!valid) {
      Alert.alert(translate('create.storyRequired'), translate('create.addTheStoryOrOriginOfThis'));
      return;
    }
    router.push('/(create)/artwork/culture');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={next} disabled={!valid} />}>
    <View className="px-4 pt-5"><YeyamoFormProgress currentStep={2} totalSteps={7} label={translate('create.createArtwork')} /></View>
    <YeyamoFormStep title={translate('create.theStoryBehindThePiece')} description={translate('create.storiesFromTheWorkshopMakeEveryPiece')}>
      <View className="gap-4">
        <Input label={translate('create.storyAndMeaning')} value={draft.story ?? ''} onChangeText={(value) => setDraft({ story: value })} placeholder={translate('create.originsTraditionsUses')} multiline maxLength={2000} returnKeyType="default" blurOnSubmit={false} />
        <Input label={translate('create.yearCreated')} value={draft.yearCreated ? String(draft.yearCreated) : ''} onChangeText={(value) => setDraft({ yearCreated: value ? Number(value) : undefined })} placeholder="2026" keyboardType="number-pad" />
        <Input label={translate('create.origin')} value={draft.productionTime ?? ''} onChangeText={(value) => setDraft({ productionTime: value })} placeholder={translate('create.productionTimeOrSteps')} returnKeyType="done" />
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
