import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { FlatList, View } from 'react-native';
import { useRouter } from 'expo-router';
import { profileHref } from '@/utils/profile-route';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { UserListItem } from '@/components/social/UserListItem';
import { useFollowActions, useFollowers } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';

export default function FollowersScreen() {
  const translate = useTypedT(); const router = useRouter(); const colors = useThemeStore((state) => state.colors); const [search, setSearch] = useState(''); const query = useFollowers(); const { follow, removeFollower } = useFollowActions(); const users = (query.data ?? []).filter((user) => !search || `${user.display_name} ${user.username}`.toLowerCase().includes(search.toLowerCase())); return <View className="flex-1" style={{ backgroundColor: colors.background }}><View className="border-b px-4 py-3" style={{ borderColor: colors.border }}><Input value={search} onChangeText={setSearch} placeholder={translate('profile.searchFollowers')} leftIcon={<Icon library="ionicons" name="search" size={20} color={colors.textMuted} />} /></View>{query.isLoading ? <LoadingState label={translate('profile.loadingFollowers')} /> : query.isError ? <ErrorState title={translate('profile.followersUnavailable')} retry={() => void query.refetch()} /> : <FlatList data={users} keyExtractor={(item) => String(item.id)} renderItem={({ item }) => <UserListItem user={item} onPress={() => router.push(profileHref(item))} onFollowPress={() => follow.mutate(item.id)} onRemovePress={() => removeFollower.mutate(item.id)} showFollowButton={!item.is_following} showRemoveButton />} ListEmptyComponent={<View className="h-64"><EmptyState title={search ? translate('profile.noResults') : translate('profile.noFollowers')} message={search ? translate('profile.noFollowersMatchYourSearch') : translate('profile.yourFollowersWillAppearHere')} icon={<Icon library="ionicons" name="people-outline" size={64} color={colors.textMuted} />} /></View>} />}</View>; }
