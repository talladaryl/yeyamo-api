import { useTypedT } from '@/features/language/useT';
// ÉCRAN 5 - Suggestions à suivre
import { useState } from 'react';
import { View, Text, FlatList } from 'react-native';
import { useRouter, Stack } from 'expo-router';
import { profileHref } from '@/utils/profile-route';
import { Icon } from '@/components/ui/Icon';
import { SuggestionCard } from '@/components/social/SuggestionCard';
import { useFollowActions, useSocialSuggestions } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';

export default function SuggestionsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { data: suggestions = [] } = useSocialSuggestions();
  const { follow } = useFollowActions();
  const [dismissedIds, setDismissedIds] = useState<string[]>([]);
  const visibleSuggestions = suggestions.filter((item) => !dismissedIds.includes(String(item.id)));

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: colors.background },
          headerTintColor: colors.text,
          headerTitle: translate('profile.suggestedAccounts'),
        }}
      />

      {/* Header Info */}
      <View className="px-4 py-4 border-b" style={{ borderColor: colors.border }}>
        <Text className="font-bold text-lg mb-1" style={{ color: colors.text }}>{translate('explore.home.forYou')}</Text>
        <Text className="text-sm" style={{ color: colors.textSecondary }}>
          {translate('profile.findPeopleWhoShareYourInterests')}
        </Text>
      </View>

      {/* Suggestions List */}
      <FlatList
        data={visibleSuggestions}
        keyExtractor={(item) => item.id.toString()}
        renderItem={({ item }) => (
          <SuggestionCard
            user={item}
            onPress={() => router.push(profileHref(item))}
            onFollowPress={() => follow.mutate(item.id)}
            onDismiss={() => setDismissedIds((current) => [...current, String(item.id)])}
          />
        )}
        ListEmptyComponent={
          <View className="items-center justify-center py-12">
            <Icon library="ionicons" name="people-outline" size={64} color={colors.elevated} />
            <Text className="text-sm mt-4" style={{ color: colors.textSecondary }}>{translate('profile.noSuggestionsAvailable')}</Text>
          </View>
        }
      />
    </View>
  );
}
