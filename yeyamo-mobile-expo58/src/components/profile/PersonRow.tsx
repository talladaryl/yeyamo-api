import { useTypedT } from '@/features/language/useT';
import { Pressable, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Avatar } from '@/components/ui/Avatar';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { useThemeStore } from '@/features/theme/theme.store';
import { resolveFeedAuthorNavigation, type ViewerSocialIdentity } from '@/features/feed/feed.identity';
import { profileHref } from '@/utils/profile-route';
import type { EntityId } from '@/types/api.types';

/**
 * Une personne affichée dans une liste ou une fiche, avec sa photo et son nom
 * (C6c X1).
 *
 * <p>La photo ET le nom ouvrent son profil. Le sien ouvre l'onglet profil. Un
 * compte supprimé ou non résolu n'est pas cliquable du tout — plutôt que de
 * mener à un écran « profil introuvable ». La décision vient de
 * `resolveFeedAuthorNavigation`, le seul endroit du produit qui tranche la
 * propriété et la destination d'un auteur.</p>
 *
 * <p>Avatar rond garanti par le composant partagé : `expo-image` n'applique pas
 * `className`, donc le cercle vient de son style (C6b A2).</p>
 */

export interface PersonRowProps {
  viewer: ViewerSocialIdentity;
  authUserId?: string | null;
  profileId?: EntityId | null;
  displayName: string;
  avatarUrl?: string | null;
  certified?: boolean;
  /** « Organisateur », « Participant »… affiché au-dessus du nom. */
  role?: string;
  size?: 'sm' | 'md';
  /** Compte supprimé : aucune action, et le nom le dit. */
  deleted?: boolean;
}

export function PersonRow({
  viewer, authUserId, profileId, displayName, avatarUrl, certified = false, role, size = 'md', deleted = false,
}: PersonRowProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const navigation = resolveFeedAuthorNavigation(viewer, { authUserId, profileId });
  const reachable = !deleted && navigation.destination !== 'UNRESOLVED_AUTHOR';

  const open = () => {
    if (!reachable) return;
    if (navigation.destination === 'OWN_PROFILE_TAB') {
      router.push('/(tabs)/profile');
      return;
    }
    router.push(profileHref({ id: navigation.profileId, username: String(navigation.profileId ?? '') }) as never);
  };

  const name = deleted ? translate('profile.deletedAccount') : displayName;

  return (
    <View className="flex-row items-center gap-3">
      <Pressable
        onPress={open}
        disabled={!reachable}
        hitSlop={6}
        accessibilityRole={reachable ? 'button' : undefined}
        accessibilityLabel={reachable ? translate('posts.openV0SProfile', { v0: String(name) }) : undefined}
      >
        <Avatar uri={deleted ? null : avatarUrl} displayName={name} size={size} />
      </Pressable>
      <View className="flex-1">
        {role ? <Text className="text-xs font-semibold uppercase" style={{ color: colors.textSecondary }}>{role}</Text> : null}
        <Pressable onPress={open} disabled={!reachable} hitSlop={6} accessibilityRole={reachable ? 'button' : undefined}>
          <View className="flex-row items-center gap-1.5">
            <Text className="text-sm font-semibold" numberOfLines={1} style={{ color: reachable ? colors.text : colors.textSecondary }}>
              {name}
            </Text>
            {certified && !deleted ? <CertifiedBadge size="sm" /> : null}
          </View>
        </Pressable>
      </View>
    </View>
  );
}
