import { useTypedT } from '@/features/language/useT';
import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';

function getTitles(translate: ReturnType<typeof useTypedT>): Record<string, string> {
  return {
  search: translate('profile.findUsers'),
  suggestions: translate('chat.suggested'),
  'find-friends': translate('profile.findFriends'),
  activity: translate('auth.partnerScreen.activity'),
  'social-settings': translate('profile.networkSettings'),
  followers: translate('profile.followers'),
  following: translate('profile.following'),
  'place-suggestions': translate('profile.myPlaceSuggestions'),
  'notification-settings': translate('profile.notificationPreferences'),
};
}

export default function ProfileLayout() {
  const translate = useTypedT();
  const titles = getTitles(translate);
  const colors = useThemeStore((state) => state.colors);
  const headerOptions = {
    headerShown: true,
    headerStyle: { backgroundColor: colors.background },
    headerTintColor: colors.text,
    headerTitleStyle: { fontSize: 18, fontWeight: '600' as const },
    headerBackTitle: translate('common.back'),
    headerBackTitleVisible: false,
    contentStyle: { backgroundColor: colors.background },
  };

  return (
    <Stack screenOptions={{ ...headerOptions, headerShown: false }}>
      {Object.entries(titles).map(([name, title]) => <Stack.Screen key={name} name={name} options={{ ...headerOptions, title }} />)}
    </Stack>
  );
}
