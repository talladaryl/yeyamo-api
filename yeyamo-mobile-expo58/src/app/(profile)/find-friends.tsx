import { useTypedT } from '@/features/language/useT';
// ÉCRAN 6 - Suggestions d'amis
import { useState } from 'react';
import { View, Text, FlatList } from 'react-native';
import { useRouter, Stack } from 'expo-router';
import { profileHref } from '@/utils/profile-route';
import { Icon } from '@/components/ui/Icon';
import { SuggestionCard } from '@/components/social/SuggestionCard';
import { useFollowActions, useFriendSuggestions } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';

export default function FindFriendsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { data: friendSuggestions = [] } = useFriendSuggestions();
  const { follow } = useFollowActions();
  const [dismissedIds, setDismissedIds] = useState<string[]>([]);
  const visibleSuggestions = friendSuggestions.filter((item) => !dismissedIds.includes(String(item.id)));

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: colors.background },
          headerTintColor: colors.text,
          headerTitle: translate('profile.findFriends'),
        }}
      />

      {/* Header Info */}
      <View className="px-4 py-4 border-b" style={{ borderColor: colors.border }}>
        <Text className="mb-1 text-lg font-bold" style={{ color: colors.text }}>{translate('profile.findYourFriends')}</Text>
        <Text className="text-sm" style={{ color: colors.textSecondary }}>
          {translate('profile.exploreSuggestionsFromYeyamo')}
        </Text>
      </View>

      {/* Suggestions List */}
      <View className="px-4 py-2">
        <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>{translate('profile.mutualFriends')}</Text>
      </View>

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
            <Icon library="ionicons" name="people-circle-outline" size={64} color={colors.elevated} />
            <Text className="text-sm mt-4 text-center px-8" style={{ color: colors.textSecondary }}>
              {translate('profile.noSuggestionsRightNow')}
            </Text>
          </View>
        }
      />
    </View>
  );
}
