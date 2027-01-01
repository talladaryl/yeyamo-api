import { useTypedT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { Alert, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Toggle } from '@/components/ui/Toggle';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';

export default function EventOrganizationScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initialForm = useRef(useCreateStore.getState().eventForm).current;
  const initialSettings = useRef(useCreateStore.getState().eventSettings).current;
  const setEventForm = useCreateStore((state) => state.setEventForm);
  const setEventSettings = useCreateStore((state) => state.setEventSettings);
  const [capacity, setCapacity] = useState(String(initialForm.max_participants ?? 20));
  const [allowStrangers, setAllowStrangers] = useState(initialSettings.allow_strangers ?? true);

  const adjustCapacity = (amount: number) => {
    const next = Math.max(1, Math.min(999, (Number(capacity) || 1) + amount));
    setCapacity(String(next));
  };

  const continueToVisibility = () => {
    const parsedCapacity = Number(capacity);
    if (!Number.isInteger(parsedCapacity) || parsedCapacity < 1 || parsedCapacity > 999) {
      Alert.alert(translate('create.invalidCapacity'), translate('create.chooseBetween1And999Participants'));
      return;
    }
    setEventForm({ max_participants: parsedCapacity });
    setEventSettings({ allow_strangers: allowStrangers });
    router.push('/(create)/event-settings');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToVisibility} />}>
    <YeyamoFormProgress currentStep={3} totalSteps={5} label={translate('create.createAnOuting')} />
    <YeyamoFormStep title={translate('create.organizeYourOuting')} description={translate('create.setHowManyPeopleCanJoin')}>
      <View className="gap-5">
        <View className="rounded-2xl border p-5" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
          <Text className="text-base font-bold" style={{ color: colors.text }}>{translate('create.maximumParticipants')}</Text>
          <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{translate('create.registrationClosesWhenThisLimitIsReached')}</Text>
          <View className="mt-5 flex-row items-center justify-between gap-3">
            <Button label="−" variant="secondary" size="lg" fullWidth={false} onPress={() => adjustCapacity(-1)} accessibilityHint={translate('create.decreaseCapacity')} />
            <View className="w-28"><Input label={translate('create.capacity')} value={capacity} onChangeText={setCapacity} keyboardType="number-pad" textAlign="center" maxLength={3} /></View>
            <Button label="+" variant="secondary" size="lg" fullWidth={false} onPress={() => adjustCapacity(1)} accessibilityHint={translate('create.increaseCapacity')} />
          </View>
        </View>
        <View className="rounded-2xl border px-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
          <Toggle label={translate('create.letPeopleJoinWithoutAnInvitation')} value={allowStrangers} onValueChange={setAllowStrangers} />
          <Text className="pb-4 text-xs leading-5" style={{ color: colors.textSecondary }}>{allowStrangers ? translate('create.peopleWhoDiscoverYourOutingCanAsk') : translate('create.onlyPeopleYouInviteCanJoin')}</Text>
        </View>
        <View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.accentSoft }}>
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('create.outingsDontSupportAgeRestrictionsAutomaticGroups')}</Text>
        </View>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
