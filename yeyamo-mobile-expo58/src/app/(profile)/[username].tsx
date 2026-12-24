import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Share, Text, TouchableOpacity, View } from 'react-native';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { Avatar } from '@/components/ui/Avatar';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { PublicationGrid } from '@/components/profile/PublicationGrid';
import { NameWithBadge } from '@/components/ui/NameWithBadge';
import { PartnerRoleTag } from '@/components/ui/PartnerRoleTag';
import { ProfileSafetySheet } from '@/components/profile/ProfileSafetySheet';
import { StoryRing } from '@/components/story/StoryRing';
import { authService } from '@/features/auth/auth.service';
import { useAuthStore } from '@/features/auth/auth.store';
import { useAuth } from '@/features/auth/useAuth';
import { useCreateConversation } from '@/features/chat/useChat';
import type { UserProfile } from '@/features/profile/types';
import { usePublicProfilePublications } from '@/features/profile/useProfile';
import { useFollowActions, useProfileIdByHandle, usePublicSocialProfile, useSocialSafetyActions, useUserSearch } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';
import { useStories } from '@/features/story/useStory';
import { traceProfileRuntime, traceStoryRuntime } from '@/features/social/social.runtime-trace';
import { normalizeApiError } from '@/services/api/errors';
import { isProfileUuid } from '@/utils/profile-route';

type ProfileFailure = 'not-found' | 'connection' | 'session' | 'unavailable' | 'blocked-by-viewer';

/**
 * Les onglets du profil d'un autre utilisateur (C4 T6).
 *
 * <p>Les memes que sur son propre profil, dans le meme ordre et avec les memes
 * icones. « Republications » y figure pour que la structure soit la meme d'un
 * profil a l'autre -- un onglet present ici et absent la se lit comme un
 * defaut.</p>
 */
const PUBLIC_PROFILE_TABS = [
  { id: 'posts', label: 'Publications', icon: 'grid-outline', activeIcon: 'grid' },
  { id: 'reposts', label: 'Republications', icon: 'repeat-outline', activeIcon: 'repeat' },
] as const;

type PublicProfileTab = (typeof PUBLIC_PROFILE_TABS)[number]['id'];

const FAILURE_TEXT: Record<ProfileFailure, { title: string; message?: string }> = {
  'not-found': { title: 'Profil introuvable' },
  connection: { title: 'Connexion impossible', message: 'Vérifiez votre connexion, puis réessayez.' },
  session: { title: 'Session expirée', message: 'Reconnectez-vous pour voir ce profil.' },
  unavailable: { title: 'Profil indisponible', message: 'Ce profil ne peut pas être affiché pour le moment.' },
  /**
   * T2-A 2.3. Celui qui a posé le blocage a le droit de le savoir.
   *
   * <p>Le serveur rend deux codes distincts : `PROFILE_BLOCKED_BY_VIEWER` quand
   * c'est le spectateur qui bloque, `PROFILE_NOT_ACCESSIBLE` dans l'autre sens.
   * Celui qui SUBIT le blocage ne doit rien apprendre — il garde « Profil
   * indisponible », sans bouton.</p>
   */
  'blocked-by-viewer': {
    title: 'Vous avez bloqué ce compte',
    message: 'Débloquez-le pour revoir son profil, ses publications et lui écrire.',
  },
};

function profileFailure(query: { error: unknown; fetchStatus: string }): ProfileFailure {
  // Hors ligne, la requete est en pause : ni erreur, ni donnees.
  if (query.fetchStatus === 'paused') return 'connection';
  if (!query.error) return 'not-found';
  const { status, code, kind } = normalizeApiError(query.error);
  if (status === 401 || code === 'SESSION_CLOSED') return 'session';
  // T2-A 2.3. Le seul cas où l'on nomme la cause : c'est le spectateur qui bloque.
  if (code === 'PROFILE_BLOCKED_BY_VIEWER') return 'blocked-by-viewer';
  if (status === 404) return 'not-found';
  if (kind === 'network' || kind === 'timeout' || kind === 'service_unavailable') return 'connection';
  return 'unavailable';
}

export default function PublicProfileScreen() {
  const params = useLocalSearchParams<{ username?: string | string[] }>();
  const username = Array.isArray(params.username) ? params.username[0] : params.username ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { user: currentUser } = useAuth();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const storiesQuery = useStories();
  const [isFollowing, setFollowing] = useState(false);
  const [safetySheetOpen, setSafetySheetOpen] = useState(false);
  const [selectedTab, setSelectedTab] = useState<PublicProfileTab>('posts');
  const routeIsProfileUuid = isProfileUuid(username);
  /**
   * T2-D 1.2. Un « @identifiant » est resolu par le SERVEUR.
   *
   * <p>L'ecran le resolvait par la recherche, sur un identifiant que
   * l'application avait elle-meme calcule a partir du nom affiche. Un ALIAS --
   * l'ancien identifiant d'un partenaire renomme -- n'est le nom d'affichage de
   * personne : la recherche ne le trouvait pas, et un lien partage avant le
   * renommage menait a « Profil introuvable ». `GET /users/handle/{handle}` lit
   * l'identifiant courant puis les alias.</p>
   *
   * <p>La recherche reste en DERNIER recours, et seulement si la resolution n'a
   * designe personne : le mode demo n'a pas de serveur, et un compte dont le
   * rattrapage n'est pas encore passe n'a pas encore d'identifiant public. Aucun
   * profil atteignable avant cette correction ne cesse donc de l'etre.</p>
   */
  const handleResolution = useProfileIdByHandle(routeIsProfileUuid ? undefined : username);
  const resolvedProfileId = routeIsProfileUuid ? username : handleResolution.data ?? undefined;
  const directProfile = usePublicSocialProfile(resolvedProfileId);
  /**
   * La resolution a REFUSE, elle n'a pas rendu « personne ».
   *
   * <p>`/users/handle/{handle}` rend 403 pour un profil efface ou masque pendant
   * le delai de suppression. Ce refus doit s'afficher tel quel : chercher le nom
   * ensuite reviendrait a dire « introuvable » d'un compte dont le serveur vient
   * de dire autre chose. Un blocage, lui, ne passe pas par la -- il est rendu par
   * `/users/social/profiles/{id}`, donc apres resolution, et
   * `PROFILE_BLOCKED_BY_VIEWER` arrive bien jusqu'a l'ecran.</p>
   */
  const handleRefused = !routeIsProfileUuid && handleResolution.isError;
  const handleResolvedNobody = !routeIsProfileUuid
    && !handleResolution.isLoading
    && !handleResolution.isError
    && !resolvedProfileId;
  const search = useUserSearch(handleResolvedNobody ? username : '');
  // Une seule correspondance exacte, sinon rien : suivre, bloquer ou signaler
  // viserait le compte d'une autre personne.
  const exactMatches = (search.data ?? []).filter((item) => item.username === username);
  const profileQuery = resolvedProfileId ? directProfile : handleRefused ? handleResolution : search;
  const searchResult = resolvedProfileId
    ? directProfile.data
    : exactMatches.length === 1 ? exactMatches[0] : undefined;
  // Tant que l'identifiant n'est pas resolu, l'ecran charge : afficher
  // « Profil introuvable » entre-temps serait un faux refus.
  const isLoading = (!routeIsProfileUuid && handleResolution.isLoading) || profileQuery.isLoading;
  const publicPosts = usePublicProfilePublications(searchResult?.content_author_id);
  const { follow, unfollow } = useFollowActions();
  // T2-A 2.3. Pour retirer son propre blocage depuis l'ecran de refus.
  const { unblock } = useSocialSafetyActions();
  const createConversation = useCreateConversation();
  const isOwnProfile = Boolean(
    currentUser
    // Hors demo, `username` est fabrique : un homonyme ouvrirait mon profil.
    && ((isDemo && currentUser.username === username) || searchResult?.content_author_id === String(currentUser.id)),
  );

  useEffect(() => {
    if (isOwnProfile) router.replace('/(tabs)/profile');
  }, [isOwnProfile, router]);

  const profile = useMemo<UserProfile | null>(() => {
    if (!searchResult) return null;
    return {
      id: searchResult.id,
      username: searchResult.username,
      display_name: searchResult.display_name,
      avatar_url: searchResult.avatar_url,
      cover_url: null,
      bio: searchResult.bio ?? null,
      city: null,
      is_verified: searchResult.is_verified,
      is_partner: searchResult.user_type === 'partner',
      // C5 K2. `certified` vient du serveur : un partenaire en attente ou
      // suspendu est bien `is_partner`, sans porter le badge.
      certified: searchResult.certified === true,
      followers_count: searchResult.followers_count ?? 0,
      following_count: searchResult.following_count ?? 0,
      posts_count: publicPosts.data?.length ?? 0,
      is_following: searchResult.is_following,
      is_followed_by: false,
      created_at: '',
      // T2-A 1.3. Un compte privé est nommé ; seul son contenu reste fermé.
      content_visible: searchResult.content_visible !== false,
    };
  }, [publicPosts.data?.length, searchResult]);

  useEffect(() => {
    if (profile) setFollowing(profile.is_following);
  }, [profile]);

  const profileStories = profile ? (storiesQuery.data ?? []).filter((story) => String(story.author.id) === String(profile.id)) : [];
  const profileStory = profileStories.find((story) => !story.viewed) ?? profileStories[0];

  if (isOwnProfile || isLoading || (Boolean(searchResult?.content_author_id) && publicPosts.isLoading)) {
    return <SafeScreen><Stack.Screen options={{ headerShown: false }} /><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View></SafeScreen>;
  }
  const failure = profileFailure(profileQuery);
  const reconnect = async () => {
    await authService.clearLocalSession();
    router.replace('/(auth)/login');
  };
  if (!profile) return <SafeScreen><Stack.Screen options={{ headerShown: false }} /><View className="flex-row items-center px-3 py-2"><TouchableOpacity onPress={() => router.canGoBack() ? router.back() : router.replace('/(tabs)')} className="h-11 w-11 items-center justify-center" accessibilityLabel="Retour"><Icon name="chevron-back" size={26} color={colors.text} /></TouchableOpacity></View><View className="flex-1 items-center justify-center px-8"><Icon name="person-circle-outline" size={64} color={colors.textMuted} /><Text className="mt-4 text-lg font-bold" style={{ color: colors.text }}>{FAILURE_TEXT[failure].title}</Text>{FAILURE_TEXT[failure].message ? <Text className="mt-2 text-center" style={{ color: colors.textSecondary }}>{FAILURE_TEXT[failure].message}</Text> : null}{failure === 'session' ? <View className="mt-5"><Button label="Se reconnecter" onPress={() => void reconnect()} /></View> : failure === 'blocked-by-viewer' ? <View className="mt-5"><Button label="Débloquer" isLoading={unblock.isPending} disabled={unblock.isPending} onPress={() => unblock.mutate(resolvedProfileId ?? username, { onSuccess: () => void profileQuery.refetch() })} /></View> : failure !== 'not-found' ? <View className="mt-5"><Button label="Réessayer" onPress={() => void profileQuery.refetch()} /></View> : null}</View></SafeScreen>;

  const toggleFollow = () => {
    const next = !isFollowing;
    setFollowing(next);
    (next ? follow : unfollow).mutate(profile.id, { onError: () => setFollowing(!next) });
  };
  const openConversation = async () => {
    const recipientAuthUserId = searchResult?.content_author_id;
    if (!recipientAuthUserId) {
      Alert.alert('Conversation indisponible', 'Ce profil ne peut pas encore être contacté.');
      return;
    }
    try { const conversation = await createConversation.mutateAsync(recipientAuthUserId); router.push(`/(chat)/${conversation.data.id}`); }
    catch { Alert.alert('Conversation impossible', "La conversation n'a pas pu être créée."); }
  };
  const shareProfile = async () => {
    try { await Share.share({ title: profile.display_name, message: `Découvre ${profile.display_name} sur Yeyamo : https://yeyamo.app/@${profile.username}`, url: `https://yeyamo.app/@${profile.username}` }); }
    catch { Alert.alert('Partage impossible', "Le profil n'a pas pu être partagé."); }
  };

  return <SafeScreen style={{ backgroundColor: colors.background }}>
    <Stack.Screen options={{ headerShown: false }} />
    <ScrollView showsVerticalScrollIndicator={false} stickyHeaderIndices={[2]}>
      <View className="h-14 flex-row items-center px-3"><TouchableOpacity onPress={() => router.canGoBack() ? router.back() : router.replace('/(tabs)')} className="h-11 w-11 items-center justify-center" accessibilityLabel="Retour"><Icon name="chevron-back" size={27} color={colors.text} /></TouchableOpacity><Text className="flex-1 text-center text-base font-extrabold" style={{ color: colors.text }} numberOfLines={1}>{profile.display_name}</Text><TouchableOpacity onPress={() => void shareProfile()} className="h-11 w-11 items-center justify-center" accessibilityLabel="Partager ce profil"><Icon name="arrow-redo-outline" size={26} color={colors.text} /></TouchableOpacity><TouchableOpacity onPress={() => setSafetySheetOpen(true)} className="h-11 w-11 items-center justify-center" accessibilityLabel="Plus d’options"><Icon name="ellipsis-horizontal" size={25} color={colors.text} /></TouchableOpacity></View>
      <View className="items-center px-5 pb-5 pt-3">
        {profileStory ? <StoryRing uri={profile.avatar_url} displayName={profile.display_name} size={102} isViewed={profileStory.viewed} onPress={() => { traceStoryRuntime('STORY_RING_RESOLUTION', { flow: 'public-profile', storyId: String(profileStory.id), profileId: String(profile.id), active: true }); router.push({ pathname: '/(story)/[id]', params: { id: String(profileStory.id), storyIds: profileStories.map((story) => String(story.id)).join(',') } }); }} /> : <Avatar uri={profile.avatar_url} displayName={profile.display_name} size={96} />}
        <View className="mt-3"><NameWithBadge name={profile.display_name} certified={profile.certified} verified={profile.is_verified} size="lg" textClassName="text-xl font-extrabold" textStyle={{ color: colors.text }} /></View>
        {/* T2-D D2. « Partenaire » est un TYPE DE COMPTE, pas un suffixe du nom :
            il se lit sous le nom, jamais accolé à l'identifiant. */}
        {profile.certified ? <View className="mt-2 flex-row items-center"><PartnerRoleTag /></View> : null}
        {profile.bio ? <Text className="mt-3 max-w-[330px] text-center text-sm leading-5" style={{ color: colors.text }}>{profile.bio}</Text> : null}
        {/* T2-A, contrôle de la phase 1. Contenu fermé, aucun compteur : le serveur
            ne les rend plus (`UserProfileSummaryResponse` les met à zéro), et
            afficher « 0 abonné » pour un compte qui en a quarante serait une
            contre-vérité. Le nom, l'avatar et le badge, eux, restent. */}
        {profile.content_visible === false
          ? null
          : <View className="mt-5 w-full flex-row items-center justify-center"><ProfileMetric value={profile.following_count} label="Abonnements" /><MetricDivider /><ProfileMetric value={profile.followers_count} label="Abonnés" /><MetricDivider /><ProfileMetric value={profile.posts_count} label="Publications" /></View>}
        <View className="mt-5 w-full flex-row gap-2"><TouchableOpacity onPress={toggleFollow} disabled={follow.isPending || unfollow.isPending} className={`flex-1 items-center rounded-xl py-3 ${isFollowing ? '' : 'bg-[#EF4444]'}`} style={isFollowing ? { backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border } : undefined}><Text className="font-extrabold" style={{ color: isFollowing ? colors.text : '#FFFFFF' }}>{isFollowing ? 'Abonné' : 'Suivre'}</Text></TouchableOpacity><TouchableOpacity onPress={() => void openConversation()} disabled={createConversation.isPending} className="flex-1 items-center rounded-xl border py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-extrabold" style={{ color: colors.text }}>{createConversation.isPending ? 'Ouverture…' : 'Message'}</Text></TouchableOpacity></View>
      </View>
      <View className="flex-row border-b" style={{ backgroundColor: colors.background, borderColor: colors.border }}>
        {PUBLIC_PROFILE_TABS.map((tab) => {
          const active = selectedTab === tab.id;
          return (
            <TouchableOpacity
              key={tab.id}
              onPress={() => setSelectedTab(tab.id)}
              className="flex-1 items-center border-b-2 py-3"
              style={{ borderColor: active ? colors.primary : 'transparent' }}
              accessibilityRole="tab"
              accessibilityState={{ selected: active }}
              accessibilityLabel={tab.label}
            >
              <Icon name={active ? tab.activeIcon : tab.icon} size={24} color={active ? colors.primary : colors.textMuted} />
            </TouchableOpacity>
          );
        })}
      </View>
      {profile.content_visible === false ? (
        /* T2-A 1.3. Un compte privé reste NOMMÉ. L'en-tête au-dessus porte son
           nom, son avatar, son badge et le bouton « Suivre » ; seul son contenu
           est fermé, et il est dit. Auparavant le serveur refusait ce profil
           d'un 403, et l'écran affichait « Profil indisponible » pour un compte
           parfaitement actif — c'est exactement ce qu'un ancien compte en
           FOLLOWERS_ONLY produisait. */
        <View className="items-center px-8 py-20">
          <Icon name="lock-closed-outline" size={42} color={colors.textMuted} />
          <Text className="mt-4 text-base font-bold" style={{ color: colors.text }}>Ce compte est privé</Text>
          <Text className="mt-1 text-center text-sm" style={{ color: colors.textSecondary }}>
            Abonnez-vous pour voir ses publications, ses abonnés et ses abonnements.
          </Text>
        </View>
      ) : selectedTab === 'reposts' ? (
        /* C4 T6. Les republications n'existent pas encore : aucune route de
           l'API ne les rend, et le profil de la personne elle-meme affiche le
           meme etat vide. L'onglet est la pour que la structure soit la meme
           d'un profil a l'autre ; le jour ou l'API existera, c'est ici que la
           grille viendra -- la MEME que pour les publications. */
        <View className="items-center px-8 py-20">
          <Icon name="repeat-outline" size={42} color={colors.textMuted} />
          <Text className="mt-4 text-base font-bold" style={{ color: colors.text }}>Aucune republication</Text>
          <Text className="mt-1 text-center text-sm" style={{ color: colors.textSecondary }}>Les republications de ce profil apparaitront ici.</Text>
        </View>
      ) : publicPosts.isError ? <View className="items-center px-8 py-20"><Icon name="alert-circle-outline" size={42} color={colors.textMuted} /><Text className="mt-4 text-base font-bold" style={{ color: colors.text }}>Publications indisponibles</Text></View> : (publicPosts.data ?? []).length ? <PublicationGrid publications={publicPosts.data ?? []} onPressPublication={(post) => { traceProfileRuntime('PROFILE_GRID_ITEM_PRESS', { flow: 'public-profile', viewerAuthUserId: currentUser?.id ?? null, profileId: String(profile.id), postId: String(post.id), selectedTab: 'posts', destination: '/(post)/' + post.id }); router.push(('/(post)/' + post.id) as never); }} /> : <View className="items-center px-8 py-20"><Icon name="grid-outline" size={42} color={colors.textMuted} /><Text className="mt-4 text-base font-bold" style={{ color: colors.text }}>Aucune publication</Text><Text className="mt-1 text-center text-sm" style={{ color: colors.textSecondary }}>Les publications publiques de ce profil apparaitront ici.</Text></View>}
    </ScrollView>
    <ProfileSafetySheet visible={safetySheetOpen} onClose={() => setSafetySheetOpen(false)} profileId={String(profile.id)} displayName={profile.display_name} />
  </SafeScreen>;
}

function ProfileMetric({ value, label }: { value: number; label: string }) { const colors = useThemeStore((state) => state.colors); const formatted = value > 999 ? `${(value / 1000).toFixed(value > 9999 ? 0 : 1)}K` : String(value); return <View className="flex-1 items-center"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{formatted}</Text><Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{label}</Text></View>; }
function MetricDivider() { const colors = useThemeStore((state) => state.colors); return <View className="h-8 w-px" style={{ backgroundColor: colors.border }} />; }
