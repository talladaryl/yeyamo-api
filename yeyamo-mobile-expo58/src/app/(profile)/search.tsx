import { useTypedT } from '@/features/language/useT';
import { useEffect, useState } from 'react';
import { FlatList, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Stack, useRouter } from 'expo-router';
import { profileHref } from '@/utils/profile-route';
import { Icon } from '@/components/ui/Icon';
import { UserSearchCard } from '@/components/social/UserSearchCard';
import { useFollowActions, useUserSearch } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';

export default function SearchUsersScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [searchQuery, setSearchQuery] = useState('');
  const [debouncedQuery, setDebouncedQuery] = useState('');
  useEffect(() => {
    const timer = setTimeout(() => setDebouncedQuery(searchQuery.trim()), 300);
    return () => clearTimeout(timer);
  }, [searchQuery]);
  const { data: results = [], isLoading, isError, refetch } = useUserSearch(debouncedQuery);
  const { follow } = useFollowActions();

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen options={{ headerShown: true, headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.text, headerTitle: translate('profile.search') }} />
      <View className="border-b px-4 py-3" style={{ borderColor: colors.border }}>
        <View className="flex-row items-center gap-3 rounded-xl px-4 py-2.5" style={{ backgroundColor: colors.card }}>
          <Icon library="ionicons" name="search" size={20} color={colors.textMuted} />
          <TextInput value={searchQuery} onChangeText={setSearchQuery} placeholder={translate('profile.searchUsers')} placeholderTextColor={colors.textMuted} className="flex-1 text-sm" style={{ color: colors.text }} autoFocus returnKeyType="search" />
          {searchQuery ? <TouchableOpacity onPress={() => setSearchQuery('')} accessibilityLabel={translate('chat.clearSearch')}><Icon library="ionicons" name="close-circle" size={20} color={colors.textMuted} /></TouchableOpacity> : null}
        </View>
      </View>
      <FlatList data={results} keyExtractor={(item) => String(item.id)} keyboardShouldPersistTaps="handled" renderItem={({ item }) => <UserSearchCard user={item} onPress={() => router.push(profileHref(item))} onFollowPress={() => follow.mutate(item.id)} />} ListHeaderComponent={searchQuery.trim() ? <Text className="px-4 pb-2 pt-4 text-sm font-semibold" style={{ color: colors.textSecondary }}>{results.length} {translate('profile.result')}{results.length > 1 ? 's' : ''}</Text> : null} ListEmptyComponent={<View className="items-center px-8 py-20"><Icon library="ionicons" name={isError ? 'cloud-offline-outline' : 'search-outline'} size={48} color={colors.textMuted} /><Text className="mt-4 text-center" style={{ color: colors.textSecondary }}>{isLoading ? translate('profile.searching') : isError ? translate('explore.searchUnavailable') : searchQuery.trim() ? translate('profile.noUsersFound') : translate('profile.enterANameOrUsername')}</Text>{isError ? <TouchableOpacity onPress={() => void refetch()} className="mt-4 rounded-xl px-4 py-3" style={{ backgroundColor: colors.primary }}><Text className="font-bold text-white">{translate('common.retry')}</Text></TouchableOpacity> : null}</View>} />
    </View>
  );
}
