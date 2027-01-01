import { useTypedT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Toggle } from '@/components/ui/Toggle';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';

type Visibility = 'public' | 'friends';

export default function EventSettingsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initialForm = useRef(useCreateStore.getState().eventForm).current;
  const initialSettings = useRef(useCreateStore.getState().eventSettings).current;
  const setEventForm = useCreateStore((state) => state.setEventForm);
  const setEventSettings = useCreateStore((state) => state.setEventSettings);
  const [visibility, setVisibility] = useState<Visibility>(initialSettings.visibility === 'friends' ? 'friends' : 'public');
  const [commentsParticipantsOnly, setCommentsParticipantsOnly] = useState(initialSettings.allow_comments_participants_only ?? false);
  const [showParticipants, setShowParticipants] = useState(initialSettings.show_participants_list ?? true);
  const [sharingEnabled, setSharingEnabled] = useState(initialSettings.allow_share_outside ?? false);
  const [shareToFeed, setShareToFeed] = useState(initialForm.share_to_feed ?? false);
  const [shareToStory, setShareToStory] = useState(initialForm.share_to_story ?? false);

  const continueToReview = () => {
    setEventSettings({
      visibility,
      allow_comments_participants_only: commentsParticipantsOnly,
      show_participants_list: showParticipants,
      allow_share_outside: sharingEnabled,
    });
    setEventForm({ share_to_feed: shareToFeed, share_to_story: shareToStory });
    router.push('/(create)/event-review');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToReview} continueLabel={translate('create.reviewOuting')} />}>
    <YeyamoFormProgress currentStep={4} totalSteps={5} label={translate('create.createAnOuting')} />
    <YeyamoFormStep title={translate('create.whoCanSeeYourOuting')} description={translate('create.theseAreTheTwoVisibilityOptionsCurrently')}>
      <View className="gap-5">
        <View className="gap-3">
          <VisibilityCard active={visibility === 'public'} title={translate('create.everyone')} description={translate('create.anyoneOnYeyamoCanDiscoverThisOuting')} onPress={() => setVisibility('public')} />
          <VisibilityCard active={visibility === 'friends'} title={translate('create.inviteOnly')} description={translate('create.thisOutingIsPrivateOnlyInvitedPeople')} onPress={() => setVisibility('friends')} />
        </View>
        <View className="rounded-2xl border px-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
          <Toggle label={translate('create.showParticipantList')} value={showParticipants} onValueChange={setShowParticipants} />
          <Toggle label={translate('create.onlyParticipantsCanComment')} value={commentsParticipantsOnly} onValueChange={setCommentsParticipantsOnly} />
          <Toggle label={translate('create.allowSharingThisOuting')} value={sharingEnabled} onValueChange={setSharingEnabled} />
        </View>
        <View className="rounded-2xl border px-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
          <Toggle label={translate('create.alsoShareToFeed')} value={shareToFeed} onValueChange={setShareToFeed} />
          <Toggle label={translate('create.alsoShareToStory')} value={shareToStory} onValueChange={setShareToStory} />
          <Text className="pb-4 text-xs leading-5" style={{ color: colors.textSecondary }}>{translate('create.yourSharingPreferencesWillBeSavedSharing')}</Text>
        </View>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}

function VisibilityCard({ active, title, description, onPress }: { active: boolean; title: string; description: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} accessibilityRole="radio" accessibilityState={{ selected: active }} className="rounded-2xl border p-4" style={{ borderColor: active ? colors.primary : colors.border, backgroundColor: active ? colors.accentSoft : colors.surface }}>
    <Text className="text-base font-bold" style={{ color: colors.text }}>{title}</Text>
    <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{description}</Text>
  </TouchableOpacity>;
}
