import { useTypedT } from '@/features/language/useT';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { RefreshControl, ScrollView, Share, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useYeyamoTabBarHeight } from '@/components/navigation/useYeyamoTabBarHeight';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Avatar } from '@/components/ui/Avatar';
import { NameWithBadge } from '@/components/ui/NameWithBadge';
import { PartnerRoleTag } from '@/components/ui/PartnerRoleTag';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import { usePartnerRoleSync } from '@/features/auth/usePartnerRoleSync';
import { useAppIsActive } from '@/hooks/useAppIsActive';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { YeyamoModal } from '@/components/ui/YeyamoModal';
import { PublicationGrid } from '@/components/profile/PublicationGrid';
import { StoryRing } from '@/components/story/StoryRing';
import { useAuth } from '@/features/auth/useAuth';
import { useProfileSettings } from '@/features/settings/useSettings';
import { ProfileCounters } from '@/components/profile/ProfileCounters';
import { useProfileCounters, useProfileStats, useUserLikedPublications, useUserPublications, useUserSavedPublications } from '@/features/profile/useProfile';
import { useUserCollections } from '@/features/collections/useCollections';
import { useThemeStore } from '@/features/theme/theme.store';
import { useStories } from '@/features/story/useStory';
import { traceProfileRuntime, traceStoryRuntime } from '@/features/social/social.runtime-trace';
import type { UserPublication } from '@/features/profile/types';

type ProfileTab = 'posts' | 'reposts' | 'collections' | 'likes' | 'saved';

function getProfileTabs(translate: ReturnType<typeof useTypedT>): { id: ProfileTab; label: string; icon: string; activeIcon: string }[] {
  return [
  { id: 'posts', label: translate('profile.publications'), icon: 'grid-outline', activeIcon: 'grid' },
  { id: 'reposts', label: translate('profile.reposts'), icon: 'repeat-outline', activeIcon: 'repeat' },
  { id: 'collections', label: translate('navigation.yourCollections'), icon: 'albums-outline', activeIcon: 'albums' },
  { id: 'likes', label: translate('navigation.likes'), icon: 'heart-outline', activeIcon: 'heart' },
  { id: 'saved', label: translate('profile.favorites'), icon: 'bookmark-outline', activeIcon: 'bookmark' },
];
}

export default function ProfileScreen() {
  const translate = useTypedT();
  const PROFILE_TABS = getProfileTabs(translate);
  const router = useRouter();
  const { user } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  // C5 K1. Daryl a REVU la decision de C3 M1.4 : un partenaire non approuve ne
  // publie plus « comme un explorateur », il ne publie pas du tout. C'est le
  // layout du groupe `(create)` qui le refuse maintenant, donc cette entree n'a
  // plus a arbitrer -- elle mene au hub, qui affiche l'ecran d'attente. C'est
  // precisement cette double decision qui produisait le defaut mesure : le
  // bouton « + » attendait, et celui du profil ouvrait le parcours. Le garde
  // n'est donc plus consulte ICI, et son appel a disparu avec son arbitrage.
  const tabBarHeight = useYeyamoTabBarHeight();
  const profile = useProfileSettings();
  const publications = useUserPublications();
  const stats = useProfileStats();
  /*
   * G3 R55. Le MEME crochet que le profil public : les quatre compteurs disent
   * la meme chose des deux cotes. `publications` revient avec un vrai total,
   * compte par content-service -- P4 l'avait retire parce qu'il valait la taille
   * de la page deja chargee.
   */
  const counters = useProfileCounters(user?.id);
  const publicationCount = counters.data?.publications ?? null;
  const stories = useStories();
  const [selectedTab, setSelectedTab] = useState<ProfileTab>('posts');
  const collections = useUserCollections(selectedTab === 'collections');
  const likes = useUserLikedPublications(selectedTab === 'likes');
  const saved = useUserSavedPublications(selectedTab === 'saved');
  const [storyChooserOpen, setStoryChooserOpen] = useState(false);

  const data = profile.data;
  const posts = useMemo(() => publications.data ?? [], [publications.data]);
  const likedPosts = useMemo(() => likes.data ?? [], [likes.data]);
  const savedPosts = useMemo(() => saved.data ?? [], [saved.data]);
  const displayedPosts = selectedTab === 'likes' ? likedPosts : selectedTab === 'saved' ? savedPosts : posts;
  const ownStories = useMemo(
    () => (stories.data ?? []).filter((story) => String(story.author_auth_user_id) === String(user?.id)),
    [stories.data, user?.id],
  );
  const ownStory = ownStories.find((story) => !story.viewed) ?? ownStories[0];
  const refreshing = publications.isRefetching || profile.isRefetching || stats.isRefetching || (selectedTab === 'likes' && likes.isRefetching) || (selectedTab === 'saved' && saved.isRefetching) || (selectedTab === 'collections' && collections.isRefetching);

  /**
   * CP 3.2. L'approbation se voit sans reinstaller ni se reconnecter.
   *
   * <p>Le role `PARTNER` n'entre dans le jeton qu'au renouvellement, et le jeton
   * vit trente minutes : sans declencheur, un partenaire approuve pendant qu'il
   * utilisait l'application attendait jusqu'a une demi-heure. `usePartnerRoleSync`
   * le renouvelle a l'ouverture de cet ecran et a chaque retour au premier plan.
   * Ce n'est PAS le garde de creation qui est consulte ici -- il ne l'est
   * volontairement plus sur cet ecran --, seulement le statut, lu depuis la meme
   * requete deja en cache.</p>
   */
  const isPartnerAccount = user?.user_type === 'partner';
  const partnerAccess = usePartnerAccess(isPartnerAccount);
  usePartnerRoleSync(partnerAccess.status);
  const appIsActive = useAppIsActive();

  // Le profil se relit au retour au premier plan : c'est lui qui porte
  // `certified`, donc le badge et l'etiquette « Partenaire ».
  useEffect(() => {
    if (!appIsActive || !isPartnerAccount) return;
    void profile.refetch();
    // `profile.refetch` est stable, mais l'inclure ferait relire a chaque rendu.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [appIsActive, isPartnerAccount]);

  useEffect(() => {
    traceProfileRuntime('PROFILE_LOAD', { flow: 'profile', viewerAuthUserId: user?.id ?? null, profileStatus: profile.status, postsStatus: publications.status });
  }, [profile.status, publications.status, user?.id]);

  useEffect(() => {
    if (!data || !user) return;
    traceProfileRuntime('PROFILE_IDENTITY_RESOLVED', { flow: 'profile', viewerAuthUserId: user.id, profileId: user.id, hasAvatar: Boolean(data.avatar_url), hasBio: Boolean(data.bio) });
  }, [data, user]);

  useEffect(() => {
    const selectedPosts = selectedTab === 'likes' ? likedPosts : selectedTab === 'saved' ? savedPosts : posts;
    traceProfileRuntime('PROFILE_GRID_STATE', {
      viewerAuthUserId: user?.id ?? null,
      profileId: user?.id ?? null,
      selectedTab,
      rawPostCount: selectedPosts.length,
      mappedPostCount: selectedPosts.length,
      mediaResolvedCount: selectedPosts.filter((post) => Boolean(post.media_url)).length,
      renderableCount: selectedPosts.length,
      queryStatus: selectedTab === 'likes' ? likes.status : selectedTab === 'saved' ? saved.status : publications.status,
      isFetching: selectedTab === 'likes' ? likes.isFetching : selectedTab === 'saved' ? saved.isFetching : publications.isFetching,
      isRefreshing: refreshing,
    });
    traceProfileRuntime('PROFILE_GRID_RENDER', { flow: 'profile', viewerAuthUserId: user?.id ?? null, selectedTab, postCount: selectedPosts.length, hasOwnActiveStory: Boolean(ownStory) });
  }, [likedPosts, likes.isFetching, likes.status, ownStory, posts, publications.isFetching, publications.status, refreshing, saved.isFetching, saved.status, savedPosts, selectedTab, user?.id]);

  useEffect(() => {
    if (selectedTab !== 'reposts') return;
    traceProfileRuntime('PROFILE_REPOSTS_REQUEST', { flow: 'profile', source: 'backend-contract-missing' });
    traceProfileRuntime('PROFILE_REPOSTS_RESPONSE', { flow: 'profile', status: 'MISSING', postCount: 0 });
  }, [selectedTab]);

  useEffect(() => {
    if (selectedTab !== 'collections') return;
    traceProfileRuntime('PROFILE_COLLECTIONS_REQUEST', { flow: 'profile', viewerAuthUserId: user?.id ?? null });
  }, [selectedTab, user?.id]);

  useEffect(() => {
    if (selectedTab !== 'collections' || !collections.isSuccess) return;
    traceProfileRuntime('PROFILE_COLLECTIONS_RESPONSE', { flow: 'profile', collectionCount: collections.data.length });
  }, [collections.data, collections.isSuccess, selectedTab]);

  const selectTab = useCallback((tab: ProfileTab) => {
    setSelectedTab(tab);
    traceProfileRuntime('PROFILE_TAB_CHANGED', { flow: 'profile', selectedTab: tab, viewerAuthUserId: user?.id ?? null });
  }, [user?.id]);

  const refresh = useCallback(async () => {
    traceProfileRuntime('PROFILE_REFRESH_START', { flow: 'profile', selectedTab, viewerAuthUserId: user?.id ?? null });
    const activeTabRefetch = selectedTab === 'likes' ? likes.refetch : selectedTab === 'saved' ? saved.refetch : selectedTab === 'collections' ? collections.refetch : undefined;
    await Promise.all([profile.refetch(), publications.refetch(), stats.refetch(), activeTabRefetch?.()]);
    traceProfileRuntime('PROFILE_REFRESH_COMPLETE', { flow: 'profile', selectedTab, viewerAuthUserId: user?.id ?? null });
  }, [collections.refetch, likes.refetch, profile, publications, saved.refetch, selectedTab, stats, user?.id]);

  const onPublicationPress = useCallback((post: UserPublication) => {
    const destination = `/(post)/${post.id}`;
    traceProfileRuntime('PROFILE_GRID_ITEM_PRESS', {
      viewerAuthUserId: user?.id ?? null,
      profileId: user?.id ?? null,
      postId: String(post.id),
      mediaId: post.media_id == null ? null : String(post.media_id),
      mediaType: post.media_type ?? post.type,
      selectedTab,
      destination,
    });
    router.push(`/(post)/${post.id}`);
  }, [router, selectedTab, user?.id]);

  if (!user) return null;
  if (profile.isLoading) return <LoadingState label={translate('profile.loadingProfile')} />;
  if (profile.isError || !data) return <ErrorState title={translate('profile.profileUnavailable')} message={translate('navigation.couldntLoadYourDetails')} retry={() => void profile.refetch()} />;

  const share = () => void Share.share({ title: translate('navigation.v0SProfile', { v0: String(data.display_name) }), message: translate('navigation.discoverV0SProfileOnYeyamo', { v0: String(data.display_name) }), url: `https://yeyamo.app/@${data.username}` });
  const openOwnStory = () => {
    if (!ownStory) return;
    traceStoryRuntime('STORY_RING_RESOLUTION', { flow: 'profile', storyId: String(ownStory.id), profileId: String(ownStory.author.id), active: true });
    router.push({ pathname: '/(story)/[id]', params: { id: String(ownStory.id), storyIds: ownStories.map((story) => String(story.id)).join(',') } });
  };
  const openStoryCreator = () => router.push('/(create)/story');
  const openOwnStoryChooser = () => { if (ownStory) setStoryChooserOpen(true); };

  const content = () => {
    // C4 T6. Le meme libelle que sur le profil des autres, et une phrase ecrite
    // pour la personne : l'ancienne parlait d'un « contrat backend persistant ».
    if (selectedTab === 'reposts') return <ProfileEmptyState icon="repeat-outline" title={translate('profile.noReposts')} message={translate('navigation.yourRepostsWillAppearHere')} />;
    if (selectedTab === 'collections') {
      if (collections.isLoading) return <View className="h-40"><LoadingState label={translate('collections.loadingCollections')} /></View>;
      if (collections.isError) return <View className="h-40"><ErrorState title={translate('collections.collectionsUnavailable')} retry={() => void collections.refetch()} /></View>;
      if (!collections.data?.length) return <ProfileEmptyState icon="albums-outline" title={translate('collections.noCollections')} message={translate('navigation.yourPlaceCollectionsWillAppearHere')} />;
      return <View className="gap-2 px-4 py-4">{collections.data.map((collection) => <TouchableOpacity key={collection.id} onPress={() => router.push('/(collections)')} className="rounded-xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }} accessibilityLabel={translate('navigation.openCollectionV0', { v0: String(collection.name) })}><Text className="font-bold" style={{ color: colors.text }}>{collection.name}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{collection.places_count} {translate('navigation.place')}{collection.places_count > 1 ? 'x' : ''} · {collection.visibility === 'public' ? translate('collections.visibilityPublic') : translate('collections.visibilityPrivate')}</Text></TouchableOpacity>)}</View>;
    }
    const query = selectedTab === 'likes' ? likes : publications;
    if (selectedTab === 'saved') {
      if (saved.isLoading) return <View className="h-40"><LoadingState label={translate('navigation.loadingFavorites')} /></View>;
      if (saved.isError) return <View className="h-40"><ErrorState title={translate('navigation.favoritesUnavailable')} retry={() => void saved.refetch()} /></View>;
      if (!savedPosts.length) return <ProfileEmptyState icon="bookmark-outline" title={translate('profile.noFavorites')} message={translate('navigation.savedPostsAppearHere')} />;
      return <PublicationGrid publications={savedPosts} onPressPublication={onPublicationPress} />;
    }
    if (query.isLoading) return <View className="h-40"><LoadingState label={selectedTab === 'likes' ? translate('navigation.loadingLikes') : translate('navigation.loadingPosts')} /></View>;
    if (query.isError) return <View className="h-40"><ErrorState title={selectedTab === 'likes' ? translate('navigation.likesUnavailable') : translate('profile.postsUnavailable')} retry={() => void query.refetch()} /></View>;
    // C1 S3. Un compte neuf arrive forcement ici. L'ancien libelle, « Vos
    // publications reellement creees apparaitront ici », parlait au developpeur et
    // laissait la personne devant un carre vide sans rien a faire : l'etat vide
    // propose maintenant l'action, au meme endroit que le bouton Creer.
    if (!displayedPosts.length) return selectedTab === 'likes'
      ? <ProfileEmptyState icon="heart-outline" title={translate('navigation.noLikedPosts')} message={translate('navigation.postsYouLikeWillAppearHere')} />
      : <ProfileEmptyState icon="grid-outline" title={translate('feed.noPosts')} message={translate('navigation.shareADiscoveryAPlaceOrA')} actionLabel={translate('navigation.createAPost')} onAction={() => router.push(user.user_type === 'partner' ? '/(partner)/choice' : '/(create)/choice')} />;
    return <PublicationGrid publications={displayedPosts} onPressPublication={onPublicationPress} />;
  };

  return (
    <SafeScreen style={{ backgroundColor: colors.background }}>
      <ScrollView contentContainerStyle={{ paddingBottom: tabBarHeight + 18 }} showsVerticalScrollIndicator={false} refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => void refresh()} tintColor={colors.primary} />}>
        <View className="h-14 flex-row items-center px-3">
          <TouchableOpacity onPress={() => router.push('/(profile)/find-friends')} className="h-11 w-11 items-center justify-center" accessibilityLabel={translate('profile.findFriends')}><Icon name="person-add-outline" size={25} color={colors.text} /></TouchableOpacity>
          <Text className="flex-1 text-center font-extrabold" style={{ color: colors.text }}>@{data.username}</Text>
          <TouchableOpacity onPress={share} className="h-11 w-11 items-center justify-center" accessibilityLabel={translate('navigation.shareProfile')}><Icon name="arrow-redo-outline" size={25} color={colors.text} /></TouchableOpacity>
          <TouchableOpacity onPress={() => { traceProfileRuntime('PROFILE_MENU_OPEN', { flow: 'profile', viewerAuthUserId: user.id }); router.push('/(profile)/menu'); }} className="h-11 w-11 items-center justify-center" accessibilityLabel={translate('navigation.openMenu')}><Icon name="menu" size={28} color={colors.text} /></TouchableOpacity>
        </View>
        <View className="items-center px-5 pb-5 pt-4">
          {ownStory ? <StoryRing uri={data.avatar_url} displayName={data.display_name} size={100} isViewed={ownStory.viewed} showAddButton addButtonSize={32} onAddPress={openStoryCreator} onPress={openOwnStoryChooser} /> : <View><Avatar uri={data.avatar_url} displayName={data.display_name} size={100} /><TouchableOpacity onPress={openStoryCreator} className="absolute -bottom-1 -right-1 h-8 w-8 items-center justify-center rounded-full border-2" style={{ borderColor: colors.background, backgroundColor: colors.primary }} accessibilityLabel={translate('navigation.addStory')}><Icon name="add" size={22} color="#FFFFFF" /></TouchableOpacity></View>}
          {/* T2-D D1. Le badge APRÈS le nom, et par le composant unique : c'était
              le seul des treize appels à le placer avant, et son commentaire
              l'assumait. Plus aucun écran ne décide de ce placement. */}
          <View className="mt-4">
            <NameWithBadge
              name={data.display_name}
              certified={data.certified}
              size="lg"
              textClassName="text-xl font-extrabold"
              textStyle={{ color: colors.text }}
            />
          </View>
          {/* T2-D D2. Le pseudo SEUL. « @explorateur » accolé à « Partenaire »
              était la contradiction visible de E1 : l'étiquette descend dans les
              informations du profil, où elle dit un type de compte plutôt que de
              contredire l'identifiant juste à côté. */}
          <View className="mt-1">
            <Text className="text-sm" style={{ color: colors.textSecondary }}>@{data.username}</Text>
          </View>
          {data.certified ? (
            <View className="mt-2 flex-row items-center">
              <PartnerRoleTag />
            </View>
          ) : null}
          {data.bio ? <Text className="mt-3 text-center leading-6" style={{ color: colors.textSecondary }}>{data.bio}</Text> : null}
          {/*
            G3 R55. Les QUATRE compteurs, dans l'ordre de la recette, par le
            composant partagé.

            <p>Cet écran en montrait trois — Abonnements, Abonnés, « J'aime » —
            et le profil public trois autres — Abonnements, Abonnés,
            Publications. Ni le même jeu, ni le même ordre, ni le même
            formateur. « Publications » avait été retiré en P4 parce que son
            compte valait la taille de la page déjà chargée ; il revient avec un
            VRAI total, compté par content-service
            (`GET /posts/authors/{id}/count`).</p>
          */}
          <ProfileCounters
            publications={publicationCount}
            followers={stats.data?.followers_count}
            following={stats.data?.following_count}
            likesReceived={stats.data?.likes_received_count ?? null}
            onFollowersPress={() => router.push('/(profile)/followers')}
            onFollowingPress={() => router.push('/(profile)/following')}
          />
          <View className="mt-5 flex-row gap-2"><TouchableOpacity onPress={() => router.push('/(profile)/edit-profile')} className="min-w-36 items-center rounded-lg border px-5 py-2.5" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{translate('profile.editProfile')}</Text></TouchableOpacity><TouchableOpacity onPress={share} className="h-10 w-11 items-center justify-center rounded-lg border" style={{ backgroundColor: colors.card, borderColor: colors.border }} accessibilityLabel={translate('navigation.shareProfile')}><Icon name="share-outline" size={20} color={colors.text} /></TouchableOpacity></View>
        </View>
        <View className="flex-row border-y" style={{ backgroundColor: colors.background, borderColor: colors.border }}>{PROFILE_TABS.map((tab) => <ProfileTabButton key={tab.id} tab={tab} active={selectedTab === tab.id} onPress={() => selectTab(tab.id)} />)}</View>
        {content()}
      </ScrollView>
      <YeyamoModal visible={storyChooserOpen} onClose={() => setStoryChooserOpen(false)} title={translate('navigation.yourStory')}>
        <View className="gap-2 pb-2">
          <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('navigation.chooseWhatToOpen')}</Text>
          <TouchableOpacity onPress={() => setStoryChooserOpen(false)} className="rounded-xl border px-4 py-3" style={{ borderColor: colors.border, backgroundColor: colors.card }} accessibilityLabel={translate('navigation.viewProfile')}><Text className="font-bold" style={{ color: colors.text }}>{translate('navigation.viewProfile')}</Text></TouchableOpacity>
          <TouchableOpacity onPress={() => { setStoryChooserOpen(false); openOwnStory(); }} className="rounded-xl px-4 py-3" style={{ backgroundColor: colors.primary }} accessibilityLabel={translate('navigation.viewStory')}><Text className="font-bold text-white">{translate('navigation.viewStory')}</Text></TouchableOpacity>
        </View>
      </YeyamoModal>
    </SafeScreen>
  );
}

function ProfileTabButton({ tab, active, onPress }: { tab: (ReturnType<typeof getProfileTabs>)[number]; active: boolean; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="flex-1 items-center border-b-2 py-3" style={{ borderColor: active ? colors.primary : 'transparent' }} accessibilityRole="tab" accessibilityState={{ selected: active }} accessibilityLabel={tab.label}><Icon name={active ? tab.activeIcon : tab.icon} size={23} color={active ? colors.primary : colors.textMuted} /></TouchableOpacity>;
}

function ProfileEmptyState({ icon, title, message, actionLabel, onAction }: { icon: string; title: string; message: string; actionLabel?: string; onAction?: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className={actionLabel ? 'py-8' : 'h-52'}>
      <EmptyState icon={<Icon name={icon} size={42} color={colors.textMuted} />} title={title} message={message} />
      {actionLabel && onAction ? (
        <View className="mt-5 items-center px-10">
          <Button label={actionLabel} onPress={onAction} fullWidth={false} />
        </View>
      ) : null}
    </View>
  );
}

/**
 * Une statistique du profil (P4).
 *
 * <p>L'abrègement était « 1.5K » : un point décimal et un K majuscule, deux
 * conventions anglaises dans une interface entièrement française. `formatCompteFr`
 * écrit « 1,2 k », et il est partagé — le même nombre s'écrit pareil partout.</p>
 */
