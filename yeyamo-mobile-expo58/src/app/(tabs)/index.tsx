import { useTypedT } from '@/features/language/useT';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AccessibilityInfo, Platform, Text, TouchableOpacity, View } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { AndroidLightSystemBars } from '@/components/navigation/AndroidLightSystemBars';
import { VerticalFeedList } from '@/components/feed/VerticalFeedList';
import { sameArrayIfUnchanged } from '@/features/feed/structural-sharing';
import { Icon } from '@/components/ui/Icon';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { useFeed } from '@/features/feed/useFeed';
import { isSponsoredFeedItem, type FeedAudience, type FeedItem } from '@/features/feed/types';
import { useAuthStore } from '@/features/auth/auth.store';
import { traceFeedRuntime } from '@/features/social/social.runtime-trace';
import { useFollowing } from '@/features/social/useSocial';
import { WelcomeMessage } from '@/components/onboarding/WelcomeMessage';
import { CoachMarks } from '@/components/coachmarks/CoachMarks';
import { FEED_COACHMARKS_KEY, hasSeenCoachMarks } from '@/components/coachmarks/storage';
import type { CoachMarkStep } from '@/components/coachmarks/types';
import { COACHMARKS_ENABLED } from '@/config/features';

function deduplicateFeed(items: FeedItem[]) {
  const seen = new Set<string>();
  return items.filter((item) => {
    const key = `${isSponsoredFeedItem(item) ? 'sponsored' : 'post'}:${String(item.id)}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

function FeedSystemBars() {
  return Platform.OS === 'android' ? <AndroidLightSystemBars /> : <StatusBar style="light" />;
}

export default function FeedScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
  const user = useAuthStore((state) => state.user);
  const [audience, setAudience] = useState<FeedAudience>('FOR_YOU');
  const feed = useFeed(audience);
  const following = useFollowing(audience === 'FOLLOWING');

  /*
   * F6.4 c. La liste aplatie garde son tableau quand son contenu n'a pas change.
   *
   * <p>`flatMap` puis `filter` rendent deux tableaux neufs a chaque fois, meme
   * quand le rafraichissement rapporte exactement les memes publications. La
   * bibliotheque a pourtant deja partage la structure des donnees : chaque
   * publication inchangee EST le meme objet. Il ne manquait que de le dire au
   * tableau qui les porte, sans quoi la liste recoit une donnee differente a
   * chaque rafraichissement et reparcourt toutes ses cellules.</p>
   */
  const previousPosts = useRef<FeedItem[]>([]);
  const posts = useMemo<FeedItem[]>(() => {
    const flattened = deduplicateFeed(feed.data?.pages.flatMap((page) => page.data) ?? []);
    const shared = sameArrayIfUnchanged(previousPosts.current, flattened);
    previousPosts.current = shared;
    return shared;
  }, [feed.data]);

  /*
   * F6.4 c. Les trois rappels passes a la liste sont STABLES.
   *
   * <p>Ecrits en ligne, ils changeaient de reference a chaque rendu de cet
   * ecran, donc la liste se redessinait meme quand rien d'autre n'avait bouge.
   * `feed` est un objet recree par la bibliotheque a chaque rendu : les rappels
   * passent donc par une reference, pour ne dependre de rien.</p>
   */
  const feedRef = useRef(feed);
  feedRef.current = feed;
  const handleEndReached = useCallback(() => {
    const current = feedRef.current;
    if (current.hasNextPage && !current.isFetchingNextPage) void current.fetchNextPage();
  }, []);
  const handleRefresh = useCallback(() => { void feedRef.current.refetch(); }, []);
  const handleRetryNextPage = useCallback(() => { void feedRef.current.fetchNextPage(); }, []);

  // ─── Guide de premiere utilisation (C2 G1) ──────────────────────────────────
  // Une seule fois par appareil, APRES la bienvenue, et seulement si le fil a du
  // contenu : une etape « Appuyez ici pour aimer » sans publication a l'ecran ne
  // montrerait rien. Si le fil est vide, `coachMarksEligible` reste vrai et le
  // guide attend simplement la prochaine fois qu'il y a du contenu.
  const likeRef = useRef<View | null>(null);
  const commentRef = useRef<View | null>(null);
  const actionRefs = useMemo(() => ({ like: likeRef, comment: commentRef }), []);
  const [welcomeDone, setWelcomeDone] = useState(false);
  const [coachMarksEligible, setCoachMarksEligible] = useState(false);
  const [coachMarksDone, setCoachMarksDone] = useState(false);
  const onWelcomeDone = useCallback(() => setWelcomeDone(true), []);

  useEffect(() => {
    if (!COACHMARKS_ENABLED) return undefined;
    let cancelled = false;
    void (async () => {
      const [seen, screenReader] = await Promise.all([
        hasSeenCoachMarks(FEED_COACHMARKS_KEY),
        // Un lecteur d'ecran annonce deja chaque bouton : le guide n'apporte rien
        // et masquerait l'ecran. En cas de doute, on s'abstient.
        AccessibilityInfo.isScreenReaderEnabled().catch(() => true),
      ]);
      if (!cancelled && !seen && !screenReader) setCoachMarksEligible(true);
    })();
    return () => { cancelled = true; };
  }, []);

  /**
   * C3 M3.3. Vrai pendant le guide : la video du fil se met en pause.
   *
   * <p>Calcule ici, et non dans la liste : le guide est une modale posee par cet
   * ecran, et `useFocusEffect` ne la voit pas -- une modale ne change pas
   * d'ecran. Sans cela, la video jouait derriere le voile, son compris.</p>
   */
  const coachMarkSteps = useMemo<CoachMarkStep[]>(() => [
    { id: 'swipe', titleKey: 'coachmarks.swipeUp', variant: 'gesture-swipe-up' },
    { id: 'like', titleKey: 'coachmarks.like', variant: 'spotlight', targetRef: likeRef },
    { id: 'comment', titleKey: 'coachmarks.comment', variant: 'spotlight', targetRef: commentRef },
  ], []);

  // The audience switcher lives in the header below. Returning early for the
  // loading, error and empty states used to drop that header, which left an
  // account following nobody with no way back to "Pour vous". The header is
  // therefore rendered in every feed state and only the body varies.
  if (!isHydrated || !isAuthenticated) {
    return <View className="flex-1 bg-black"><FeedSystemBars /><LoadingState label={translate('navigation.loadingYourFeed')} /></View>;
  }

  // C3 M7. UNE seule expression decide de l'affichage du guide, et elle est lue
  // a deux endroits : la modale, et la mise en pause du fil. La dupliquer
  // laisserait les deux divergeer au premier changement.
  const coachMarksShowing = COACHMARKS_ENABLED && coachMarksEligible && !coachMarksDone
    && welcomeDone && posts.length > 0;

  const followsNobody = audience === 'FOLLOWING' && following.data?.length === 0;
  const emptyTitle = followsNobody ? translate('feed.followNobody') : audience === 'FOLLOWING' ? translate('feed.noFollowingPosts') : translate('feed.noPosts');
  const emptyMessage = followsNobody ? translate('feed.followHint') : audience === 'FOLLOWING' ? translate('feed.followingSilent') : translate('navigation.exploreYeyamoOrCheckBackLater');

  return <View className="flex-1 bg-black">
    <FeedSystemBars />
    {/* C1 S5. Le fil est le premier ecran ou la personne arrive apres son
        inscription : le message d'accueil s'y montre une fois, par compte et par
        appareil. Il ne depend pas de l'etat du fil -- il s'affiche aussi quand le
        fil est vide, ce qui est le cas le plus probable d'un compte neuf. */}
    {user ? <WelcomeMessage userId={String(user.id)} displayName={user.display_name} onDone={onWelcomeDone} /> : null}
    {feed.isLoading
      ? <LoadingState label={translate('navigation.loadingYourFeed')} />
      : feed.isError && posts.length === 0
        ? <ErrorState title={translate('navigation.couldntLoadTheFeed')} message={feed.error.message} retry={() => void feed.refetch()} />
        : posts.length === 0
          ? <EmptyState title={emptyTitle} message={emptyMessage} />
          : <VerticalFeedList
              posts={posts}
              firstItemActionRefs={actionRefs}
              suspended={coachMarksShowing}
              onEndReached={handleEndReached}
              onRefresh={handleRefresh}
              refreshing={feed.isRefetching && !feed.isFetchingNextPage}
              isFetchingNextPage={feed.isFetchingNextPage}
              nextPageError={feed.isFetchNextPageError ? feed.error.message : null}
              onRetryNextPage={handleRetryNextPage}
            />}

    <SafeAreaView pointerEvents="box-none" edges={['top']} className="absolute left-0 right-0 top-0 z-20">
      <View pointerEvents="box-none" className="h-16 flex-row items-center justify-between px-4">
        <View pointerEvents="box-none" className="absolute left-0 right-0 items-center">
          <View className="flex-row items-center rounded-full bg-black/35 p-1" accessibilityRole="tablist">
            {([
              ['FOR_YOU', translate('explore.home.forYou')],
              ['FOLLOWING', translate('profile.following')],
            ] as const).map(([mode, label]) => {
              const active = audience === mode;
              return <TouchableOpacity
                key={mode}
                onPress={() => {
                  setAudience(mode);
                  traceFeedRuntime('FEED_MODE_CHANGED', { flow: 'feed', mode });
                }}
                className={`rounded-full px-3 py-2 ${active ? 'bg-white/25' : ''}`}
                accessibilityRole="tab"
                accessibilityState={{ selected: active }}
                accessibilityLabel={label}
              ><Text className={`text-xs ${active ? 'font-extrabold text-white' : 'font-semibold text-white/75'}`}>{label}</Text></TouchableOpacity>;
            })}
          </View>
        </View>
        <View />
        {/* L'actualisation passe uniquement par le tirer-pour-actualiser du
            RefreshControl de VerticalFeedList, qui appelle deja feed.refetch(). */}
        <View className="flex-row items-center gap-2">
          <TouchableOpacity onPress={() => router.push('/(explore)/search')} className="h-11 w-11 items-center justify-center" activeOpacity={0.75} accessibilityLabel={translate('common.search')}><Icon name="search" size={27} color="#FFFFFF" /></TouchableOpacity>
          <TouchableOpacity onPress={() => router.push('/(social-graph)/passport')} className="h-11 w-11 items-center justify-center rounded-full border border-white/70 bg-[#EF4444]" style={{ shadowColor: '#000000', shadowOpacity: 0.35, shadowRadius: 5, elevation: 5 }} activeOpacity={0.8} accessibilityLabel={translate('navigation.openYourYeyamoPassport')}><Icon name="id-card-outline" size={23} color="#FFFFFF" /></TouchableOpacity>
        </View>
      </View>
    </SafeAreaView>

    {/* C3 M7. Monte SEULEMENT quand il doit s'afficher. Rendu en permanence, il
        gardait une `Modal` dans l'arbre du fil en toutes circonstances, et chaque
        remontage de l'ecran remontait aussi le guide. */}
    {coachMarksShowing ? (
      <CoachMarks
        storageKey={FEED_COACHMARKS_KEY}
        steps={coachMarkSteps}
        visible
        onFinish={() => setCoachMarksDone(true)}
      />
    ) : null}
  </View>;
}
