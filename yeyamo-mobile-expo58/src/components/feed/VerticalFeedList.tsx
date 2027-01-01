import { useTypedT } from '@/features/language/useT';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, FlatList, RefreshControl, Text, View } from 'react-native';
import { useYeyamoTabBarMetrics } from '@/components/navigation/tabBarMetrics';
import { useRouter } from 'expo-router';
import type { ListRenderItemInfo, ViewToken } from 'react-native';
import { useQueryClient } from '@tanstack/react-query';
import { FeedShareSheet } from './FeedShareSheet';
import { SponsoredFeedCard } from './SponsoredFeedCard';
import { VerticalFeedItem } from './VerticalFeedItem';
import { sameArrayIfUnchanged, sameSetIfUnchanged } from '@/features/feed/structural-sharing';
import { CommentsSheet, type CommentsSheetHandle } from './CommentsSheet';
import { PostActionsSheet, type PostAction, type PostActionsSheetHandle } from './PostActionsSheet';
import { CaptionEditSheet, type CaptionEditSheetHandle } from './CaptionEditSheet';
import { ConfirmDeleteSheet, type ConfirmDeleteSheetHandle } from './ConfirmDeleteSheet';
import { FeedEphemeralMessage } from './FeedEphemeralMessage';
import { useTrackAdImpression } from '@/features/ads/useAds';
import { useAuthStore } from '@/features/auth/auth.store';
import { useConversations, useResolveOutingGroup, useSendMessage } from '@/features/chat/useChat';
import {
  removeFeedPost,
  restoreFeedPosts,
  setFeedPostCaption,
  setFeedPostSavedState,
  useLikePost,
} from '@/features/feed/useFeed';
import { feedApi } from '@/features/feed/feed.api';
import { feedService } from '@/features/feed/feed.service';
import { postShareUrl } from '@/features/feed/feed.share';
import { isSponsoredFeedItem, type FeedItem, type FeedPost } from '@/features/feed/types';
import { ownPostActions } from '@/features/post/own-post-actions';
import { useOwnPostActions, useOwnPostState } from '@/features/post/usePost';
import { useCreateStory } from '@/features/story/useStory';
import { randomUuid } from '@/utils/id';
import { useCurrentViewerContentIdentity, useFollowActions } from '@/features/social/useSocial';
import { traceFeedRuntime, traceInteractionRuntime, traceMessageRuntime, traceSocialRuntime } from '@/features/social/social.runtime-trace';
import { resolveFeedAuthorNavigation } from '@/features/feed/feed.identity';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import { usePlaybackGate } from '@/features/media/usePlaybackGate';
import { shouldVideoPlay } from '@/features/media/playback';
import type { AppApiError, EntityId } from '@/types/api.types';
import { Button } from '@/components/ui/Button';
import { FeedReportSheet } from './FeedReportSheet';

type VerticalFeedListProps = {
  posts: FeedItem[];
  onEndReached?: () => void;
  onRefresh?: () => void;
  refreshing?: boolean;
  isFetchingNextPage?: boolean;
  nextPageError?: string | null;
  onRetryNextPage?: () => void;
  /**
   * Refs vers les boutons J'aime et commentaire de la PREMIERE carte, pour le
   * guide de premiere utilisation (C2 G1). La premiere carte est celle que le
   * guide montre, puisqu'il ne s'affiche qu'a l'arrivee sur le fil.
   */
  firstItemActionRefs?: { like?: React.RefObject<View | null>; comment?: React.RefObject<View | null> };
  /**
   * C3 M3.3. Suspend toute lecture, sans demonter la liste.
   *
   * <p>Porte ce que la liste ne peut pas savoir d'elle-meme : une modale
   * plein ecran posee par l'ecran, comme le guide de premiere utilisation.
   * `useFocusEffect` ne la voit pas -- une modale ne change pas d'ecran.</p>
   */
  suspended?: boolean;
};

/**
 * Ce qui separe le texte du fil du bord haut de la barre de navigation (H2 3.x).
 *
 * <p>Nomme pour que ce reglage visuel soit modifiable d'un seul endroit : le
 * panneau d'information, la colonne d'actions et les points du carrousel s'en
 * deduisent tous.</p>
 */
const FEED_OVERLAY_GAP = 0;

export function VerticalFeedList({ posts, onEndReached, onRefresh, refreshing = false, isFetchingNextPage = false, nextPageError, onRetryNextPage, firstItemActionRefs, suspended = false }: VerticalFeedListProps) {
  const translate = useTypedT();
  const router = useRouter();
  const queryClient = useQueryClient();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerAuthUserId = useAuthStore((state) => state.user?.id ? String(state.user.id) : null);
  const { data: viewerIdentity } = useCurrentViewerContentIdentity();
  const [activeIndex, setActiveIndex] = useState(0);
  const [itemHeight, setItemHeight] = useState(0);
  /*
   * AP 2.6. La largeur du conteneur, mesuree ICI et nulle part ailleurs.
   *
   * <p>Chaque carte appelait `useWindowDimensions()` : autant d'abonnements a
   * `Dimensions` que de cartes montees, et un redessin de toutes a chaque
   * evenement de dimension, sans que `React.memo` puisse l'arreter -- il ne
   * compare que les props, pas ce qu'un hook lit. La mesure se fait maintenant
   * une seule fois, dans le meme `onLayout` que la hauteur.</p>
   */
  const [itemWidth, setItemWidth] = useState(0);
  const trackedDeliveries = useRef<Set<string>>(new Set());
  const likeMutationsInFlight = useRef<Set<string>>(new Set());
  const [savedPostIds, setSavedPostIds] = useState<Set<EntityId>>(
    () => new Set(posts.filter((post) => !isSponsoredFeedItem(post) && post.is_saved).map((post) => post.id)),
  );
  // Miroir synchrone de savedPostIds. `toggleSaved` doit lire l'etat courant
  // sans dependre de sa valeur, sinon il est recree a chaque enregistrement et
  // invalide `renderItem` pour toute la liste (cf. RAPPORT_15 D4, cause 3).
  const savedPostIdsRef = useRef(savedPostIds);
  const [followedAuthorIds, setFollowedAuthorIds] = useState<Set<EntityId>>(new Set());
  const [hiddenPostIds, setHiddenPostIds] = useState<Set<EntityId>>(new Set());
  const [interestedPostIds, setInterestedPostIds] = useState<Set<EntityId>>(new Set());
  // Meme raison que savedPostIdsRef : les gestionnaires doivent lire l'etat
  // courant sans en dependre, sinon ils sont recrees et `renderItem` est
  // invalide pour toute la liste (cf. RAPPORT_15 D4, cause 3).
  const interestedPostIdsRef = useRef(interestedPostIds);
  const [playbackRates, setPlaybackRates] = useState<Record<string, number>>({});
  const [sharePost, setSharePost] = useState<FeedPost | null>(null);
  const [reportPost, setReportPost] = useState<FeedPost | null>(null);
  /** Single tap pauses exactly one card; null means nothing is paused. */
  const [manuallyPausedPostId, setManuallyPausedPostId] = useState<string | null>(null);
  const commentsSheetRef = useRef<CommentsSheetHandle>(null);
  const actionsSheetRef = useRef<PostActionsSheetHandle>(null);
  const captionSheetRef = useRef<CaptionEditSheetHandle>(null);
  const confirmDeleteSheetRef = useRef<ConfirmDeleteSheetHandle>(null);
  const [ephemeralMessage, setEphemeralMessage] = useState<string | null>(null);
  /**
   * La publication dont le menu « ⋯ » est ouvert (C6c P1).
   *
   * <p>Sert à lire son état réel — épinglée, commentaires ouverts — que la carte
   * du fil ne porte pas. La lecture n'a lieu que pendant l'ouverture du menu.</p>
   */
  const [menuPostId, setMenuPostId] = useState<string | null>(null);
  const ownPostState = useOwnPostState(menuPostId);
  const { pin: pinPost, setComments: setPostComments, archive: archivePost } = useOwnPostActions();
  const { mutateAsync: createStory } = useCreateStory();
  const { mutate: toggleLike } = useLikePost();
  const { follow, unfollow } = useFollowActions();
  const { data: conversations = [] } = useConversations();
  const sendMessage = useSendMessage();
  const resolveOutingGroup = useResolveOutingGroup();
  const trackImpression = useTrackAdImpression();
  const tabBar = useYeyamoTabBarMetrics();
  /*
   * H2 3.x. L'ecart entre le panneau d'information et la barre de navigation.
   *
   * <p>Il valait 18, auxquels le panneau ajoutait ses propres 8 et la barre sa
   * respiration de 8 : le nom de l'auteur et la legende flottaient donc 34 points
   * au-dessus du bord haut de la barre -- trop haut, l'ecran paraissait coupe en
   * deux. A 0 ici, l'ecart tombe a 12 points (8 du panneau + 4 de respiration de
   * la barre), et le texte vient se poser pres de la barre sans la toucher.</p>
   *
   * <p>La marge de securite des deux plateformes n'entre PAS dans cet ecart :
   * elle est comptee sous la barre, dans `tabBar.obstruction`
   * (`tabBarMetrics.ts:74`, qui additionne `useSafeAreaInsets().bottom`). La
   * baisser ici ne fait donc jamais passer quoi que ce soit sous le menu du
   * telephone.</p>
   */
  const bottomOverlayInset = tabBar.obstruction + FEED_OVERLAY_GAP;
  /*
   * F6.4 c. `filter` rend TOUJOURS un tableau neuf, meme quand il ne retire
   * rien -- et il ne retire rien tant qu'aucune publication n'a ete masquee,
   * c'est-a-dire presque toujours. La liste recevait donc une nouvelle donnee a
   * chaque rafraichissement, ce qui lui fait reparcourir ses cellules.
   */
  const previousVisible = useRef<FeedItem[]>([]);
  const visiblePosts = useMemo(() => {
    const filtered = posts.filter((post) => isSponsoredFeedItem(post) || !hiddenPostIds.has(post.id));
    const shared = sameArrayIfUnchanged(previousVisible.current, filtered);
    previousVisible.current = shared;
    return shared;
  }, [hiddenPostIds, posts]);

  // Les onglets d'expo-router restent montes quand on en change : sans garde de
  // focus, `activeIndex` ne bouge pas en quittant le Feed, `shouldPlay` reste
  // vrai et la video continue de jouer, son compris (cf. RAPPORT_15 D1).
  // CP 1.2. La meme garde que tous les autres ecrans, et les deux booleens
  // bruts : la decision par carte est rendue par `shouldVideoPlay`, plus bas.
  const gate = usePlaybackGate();
  /**
   * C3 M3.3. Vrai quand une feuille recouvre le fil.
   *
   * <p>La feuille des commentaires occupe la plus grande partie de l'ecran, et la
   * video continuait de jouer derriere, son compris, pendant qu'on lisait les
   * commentaires. `useFocusEffect` ne le voit pas : la feuille ne change pas
   * d'ecran, l'onglet garde le focus.</p>
   */
  const [sheetOpen, setSheetOpen] = useState(false);
  // `suspended` vient de l'ecran : il porte ce que la liste ne peut pas savoir,
  // comme le guide de premiere utilisation, qui est une modale plein ecran. Il
  // rejoint `sheetOpen` dans `isCovered`, au moment de decider carte par carte.

  // La publication suivante demarre toujours. La pause manuelle survit en
  // revanche a un passage en arriere-plan ou a un changement d'onglet, car
  // `activeIndex` ne bouge pas dans ces cas.
  useEffect(() => { setManuallyPausedPostId(null); }, [activeIndex]);

  /*
   * F6.4 c. Le MEME ensemble tant que ses membres n'ont pas change.
   *
   * <p>Cet effet se declenche a chaque changement d'identite de `posts`, donc a
   * chaque rafraichissement automatique du fil -- y compris quand le serveur
   * rapporte exactement les memes abonnements. Il posait alors un `Set` neuf
   * pour un contenu identique : nouvel etat, donc rendu de la liste, donc
   * `renderItem` recree, donc passage sur toutes les cellules. Le `React.memo`
   * des cartes tenait ce passage, mais sans aucune marge.</p>
   *
   * <p>La forme fonctionnelle de `setState` est indispensable ici : comparer au
   * `followedAuthorIds` du rendu obligerait a le mettre en dependance, et
   * l'effet se relancerait a chaque fois qu'il se met lui-meme a jour.</p>
   */
  useEffect(() => {
    const next = new Set(posts
      .filter((post): post is FeedPost => !isSponsoredFeedItem(post))
      .filter((post) => post.author_is_following)
      .map((post) => post.author_profile_id)
      .filter((profileId): profileId is EntityId => profileId !== null && profileId !== undefined));
    setFollowedAuthorIds((current) => sameSetIfUnchanged(current, next));
  }, [posts]);

  /**
   * Instantane mutable de tout ce que les gestionnaires doivent lire.
   *
   * <p>Les gestionnaires sont crees une seule fois et prennent `postId` en
   * parametre : sans cet objet, chacun dependrait de l'etat courant, serait
   * recree a chaque enregistrement ou abonnement, invaliderait `renderItem` et
   * ferait redessiner toute la liste (cf. RAPPORT_15 D4, causes 3 et 4).</p>
   */
  const latest = useRef({
    posts: visiblePosts, followedAuthorIds, viewer: { authUserId: viewerAuthUserId, profileId: null as EntityId | null },
    viewerAuthUserId, isDemo, router, toggleLike, follow, unfollow, resolveOutingGroup,
  });

  const viewer = useMemo(() => ({
    authUserId: viewerAuthUserId,
    profileId: viewerIdentity?.profileId ?? null,
  }), [viewerAuthUserId, viewerIdentity?.profileId]);

  latest.current = {
    posts: visiblePosts, followedAuthorIds, viewer, viewerAuthUserId, isDemo, router,
    toggleLike, follow, unfollow, resolveOutingGroup,
  };

  // React Native ne doit jamais recevoir une nouvelle fonction pour
  // `onViewableItemsChanged` : la prop est lue une seule fois au montage.
  const trackImpressionRef = useRef(trackImpression);
  trackImpressionRef.current = trackImpression;
  const onViewableItemsChanged = useRef(({ viewableItems }: { viewableItems: ViewToken[] }) => {
    if (viewableItems.length > 0 && viewableItems[0].index !== null) setActiveIndex(viewableItems[0].index);
    viewableItems.forEach((token) => {
      const item = token.item as FeedItem;
      if (token.isViewable && isSponsoredFeedItem(item) && !trackedDeliveries.current.has(item.delivery_id)) {
        trackedDeliveries.current.add(item.delivery_id);
        trackImpressionRef.current.mutate(
          { deliveryId: item.delivery_id, impressionTrackingToken: item.impression_tracking_token, viewDurationMs: 1_000 },
          { onError: () => trackedDeliveries.current.delete(item.delivery_id) },
        );
      }
    });
  }).current;

  // C3 M3.2. 60 % et non 50 : a 50 %, deux publications a demi visibles
  // satisfont toutes les deux le seuil pendant un defilement lent, et
  // `activeIndex` peut alors osciller -- deux lecteurs demarrent tour a tour.
  // A 60 %, une seule publication peut etre « visible » a un instant donne.
  const viewabilityConfig = useRef({ itemVisiblePercentThreshold: 60, minimumViewTime: 1_000 }).current;

  /** Retrouve la publication organique rendue sous cet identifiant. */
  const findPost = useCallback((postId: string): FeedPost | null => {
    const found = latest.current.posts.find((item) => !isSponsoredFeedItem(item) && String(item.id) === postId);
    return found && !isSponsoredFeedItem(found) ? found : null;
  }, []);

  const handleAuthorPress = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    const current = latest.current;
    const navigation = resolveFeedAuthorNavigation(current.viewer, {
      authUserId: post.author_auth_user_id,
      profileId: post.author_profile_id,
    });
    traceFeedRuntime('FEED_PROFILE_NAVIGATION', {
      viewerAuthUserId: current.viewerAuthUserId, viewerProfileId: current.viewer.profileId,
      postAuthorAuthUserId: post.author_auth_user_id ?? null,
      postAuthorProfileId: post.author_profile_id ?? null,
      isOwnPost: navigation.isOwnPost, destination: navigation.destination,
      postId,
    });
    if (navigation.destination === 'OWN_PROFILE_TAB') current.router.push('/(tabs)/profile');
    else if (navigation.destination === 'PUBLIC_PROFILE' && navigation.profileId) current.router.push(`/(profile)/${navigation.profileId}`);
    else Alert.alert(translate('profile.profileUnavailable'), translate('feed.theAuthorDoesntHaveAnAvailableSocial'));
  }, [translate, findPost]);

  const followAuthorOf = useCallback(async (postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    const current = latest.current;
    const navigation = resolveFeedAuthorNavigation(current.viewer, {
      authUserId: post.author_auth_user_id,
      profileId: post.author_profile_id,
    });
    const authorId = navigation.profileId;
    if (!authorId) {
      traceSocialRuntime('FOLLOW_TARGET_UNRESOLVED', {
        flow: 'follow', viewerAuthUserId: current.viewerAuthUserId, viewerProfileId: current.viewer.profileId,
        targetAuthUserId: post.author_auth_user_id ?? null, targetProfileId: null, postId,
      });
      return;
    }
    traceSocialRuntime('FOLLOW_TARGET_RESOLVED', {
      flow: 'follow', viewerAuthUserId: current.viewerAuthUserId, viewerProfileId: current.viewer.profileId,
      targetAuthUserId: post.author_auth_user_id ?? null, targetProfileId: String(authorId),
      isSelf: navigation.isOwnPost, postId,
    });
    if (navigation.isOwnPost) return;
    const wasFollowing = current.followedAuthorIds.has(authorId);
    setFollowedAuthorIds((existing) => {
      const next = new Set(existing);
      if (wasFollowing) next.delete(authorId);
      else next.add(authorId);
      return next;
    });

    if (current.isDemo) return;
    try {
      await (wasFollowing ? current.unfollow.mutateAsync(authorId) : current.follow.mutateAsync(authorId));
    } catch (error) {
      const apiError = error as AppApiError;
      traceSocialRuntime('FOLLOW_ERROR', {
        flow: 'follow', status: apiError.status ?? null, serverCode: apiError.code ?? null,
        serverMessage: apiError.message ?? null, targetProfileId: String(authorId),
        correlationId: apiError.correlationId ?? null,
      });
      setFollowedAuthorIds((existing) => {
        const next = new Set(existing);
        if (wasFollowing) next.add(authorId);
        else next.delete(authorId);
        return next;
      });
      Alert.alert(translate('adventure.actionFailedTitle'), translate('feed.weCouldntUpdateYourFollowingStatus'));
    }
  }, [translate, findPost]);

  // Stable : le message ephemere se referme seul, et son minuteur ne doit pas
  // etre relance a chaque rendu du Feed.
  const hideEphemeralMessage = useCallback(() => setEphemeralMessage(null), []);

  const applyInterested = useCallback((postId: EntityId, interested: boolean) => {
    const next = new Set(interestedPostIdsRef.current);
    if (interested) next.add(postId);
    else next.delete(postId);
    interestedPostIdsRef.current = next;
    setInterestedPostIds(next);
  }, []);

  /**
   * Retire une publication du fil, de facon optimiste, et la remet si l'appel
   * echoue.
   *
   * <p>Partage par « Pas interesse » et par la suppression : le geste visible
   * est le meme, seul l'appel differe. `hiddenPostIds` couvre la liste rendue,
   * `removeFeedPost` couvre le cache, et l'instantane rendu par ce dernier
   * permet de tout restaurer.</p>
   */
  const hidePost = useCallback((postId: EntityId, successMessage: string, call: () => Promise<unknown>) => {
    const snapshot = removeFeedPost(queryClient, postId);
    setHiddenPostIds((current) => new Set(current).add(postId));
    setEphemeralMessage(successMessage);
    void call().catch((error: unknown) => {
      restoreFeedPosts(queryClient, snapshot);
      setHiddenPostIds((current) => {
        const next = new Set(current);
        next.delete(postId);
        return next;
      });
      setEphemeralMessage(getUserMessage(error));
    });
  }, [queryClient]);

  const applySaved = useCallback((postId: EntityId, saved: boolean) => {
    const next = new Set(savedPostIdsRef.current);
    if (saved) next.add(postId);
    else next.delete(postId);
    savedPostIdsRef.current = next;
    setSavedPostIds(next);
    // Ecriture ciblee dans le cache : l'etat survit au prochain rechargement
    // sans qu'aucune page du Feed ne soit invalidee.
    setFeedPostSavedState(queryClient, postId, saved);
  }, [queryClient]);

  /**
   * L'enregistrement n'etait qu'un etat local : il etait perdu au rechargement
   * du Feed alors que `PUT/DELETE /interactions/posts/{id}/favorite` existe et
   * que l'ecran de detail l'appelle deja (cf. RAPPORT_15, constat 11).
   */
  const toggleSaved = useCallback((postId: EntityId) => {
    const wasSaved = savedPostIdsRef.current.has(postId);
    applySaved(postId, !wasSaved);
    if (latest.current.isDemo) return;
    const viewerId = latest.current.viewerAuthUserId;
    traceInteractionRuntime('SAVE_REQUEST', {
      flow: 'save', postId: String(postId), viewerUserId: viewerId, beforeSaved: wasSaved,
    });
    void feedService.toggleSave(postId, wasSaved)
      .then(() => traceInteractionRuntime('SAVE_RESPONSE', {
        flow: 'save', postId: String(postId), viewerUserId: viewerId, afterSaved: !wasSaved,
      }))
      .catch((error: unknown) => {
        const apiError = error as AppApiError;
        traceInteractionRuntime('SAVE_ROLLBACK', {
          flow: 'save', postId: String(postId), viewerUserId: viewerId,
          restoredSaved: wasSaved, status: apiError.status ?? null, serverCode: apiError.code ?? null,
        });
        applySaved(postId, wasSaved);
        Alert.alert(translate('adventure.saveFailedTitle'), getUserMessage(error));
      });
  }, [translate, applySaved]);

  const openOutingGroupOf = useCallback(async (postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    const outingId = post.reference_type === 'EVENT' ? post.reference_id : null;
    const current = latest.current;
    if (!outingId || current.resolveOutingGroup.isPending) return;
    traceMessageRuntime('OUTING_GROUP_NAVIGATION_REQUEST', { outingId, source: 'feed', postId });
    try {
      const group = await current.resolveOutingGroup.mutateAsync(outingId);
      traceMessageRuntime('OUTING_GROUP_NAVIGATION_SUCCESS', { outingId, source: 'feed', conversationId: String(group.id) });
      current.router.push(`/(chat)/${group.id}`);
    } catch (error) {
      const apiError = error as AppApiError;
      traceMessageRuntime('OUTING_GROUP_NAVIGATION_ERROR', { outingId, source: 'feed', status: apiError.status ?? null, code: apiError.code ?? null });
      const message = apiError.status === 403
        ? translate('feed.joinThisOutingBeforeOpeningItsGroup')
        : apiError.status === 404
          ? translate('events.groupWait')
          : translate('feed.couldntOpenTheGroupTryAgainLater');
      Alert.alert(translate('events.groupError'), message);
    }
  }, [translate, findPost]);

  // ─── Gestionnaires passés aux cartes : créés une seule fois ────────────────
  const handleLike = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    if (likeMutationsInFlight.current.has(postId)) return;
    likeMutationsInFlight.current.add(postId);
    latest.current.toggleLike(
      { postId: post.id, isLiked: post.is_liked },
      { onSettled: () => likeMutationsInFlight.current.delete(postId) },
    );
  }, [findPost]);
  // Le double tape reutilise exactement le chemin du bouton J'aime.
  const handleLikeRef = useRef(handleLike);
  handleLikeRef.current = handleLike;

  const handleComment = useCallback((postId: string) => {
    setSheetOpen(true);
    commentsSheetRef.current?.present(postId);
  }, []);

  const handleTogglePause = useCallback((postId: string) => {
    setManuallyPausedPostId((current) => (current === postId ? null : postId));
  }, []);

  /** Un double tape n'enleve jamais un J'aime : l'animation a deja ete jouee
   *  par la carte, seule la mutation est conditionnelle. */
  const handleDoubleTapLike = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post || post.is_liked) return;
    handleLikeRef.current(postId);
  }, [findPost]);

  const handleLongPress = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    setMenuPostId(postId);
    actionsSheetRef.current?.present(post);
  }, [findPost]);

  const handleChangePlaybackRate = useCallback((postId: string, rate: number) => {
    setPlaybackRates((current) => ({ ...current, [postId]: rate }));
  }, []);

  const handleReport = useCallback((postId: string) => {
    const post = findPost(postId);
    if (post) setReportPost(post);
  }, [findPost]);

  const handleShare = useCallback((postId: string) => {
    const post = findPost(postId);
    if (post) setSharePost(post);
  }, [findPost]);

  /**
   * « Interesse » : rien ne disparait, l'avis nourrit l'affinite du porteur
   * avec cet auteur. L'etat local sert au libelle du menu et de la feuille de
   * partage ; il est pose avant l'appel et retire si le serveur refuse.
   */
  const handleInterested = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    actionsSheetRef.current?.dismiss();
    const wasInterested = interestedPostIdsRef.current.has(post.id);
    applyInterested(post.id, !wasInterested);
    setEphemeralMessage(wasInterested
      ? translate('feed.yourFeedbackWasRemoved')
      : translate('feed.wellShowYouMorePostsLikeThis'));
    if (latest.current.isDemo) return;
    void feedApi.sendPostFeedback(post.id, wasInterested ? 'NOT_INTERESTED' : 'INTERESTED')
      .catch((error: unknown) => {
        applyInterested(post.id, wasInterested);
        setEphemeralMessage(getUserMessage(error));
      });
  }, [translate, applyInterested, findPost]);

  /**
   * « Pas interesse » : la publication quitte le fil de ce porteur, et de lui
   * seul. Le retrait est optimiste et cible — aucune page n'est invalidee — et
   * l'instantane rendu par `removeFeedPost` sert a tout remettre si le serveur
   * refuse.
   */
  const handleNotInterested = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    actionsSheetRef.current?.dismiss();
    hidePost(post.id, translate('feed.weWontRecommendThisPostAgain'), () => latest.current.isDemo
      ? Promise.resolve()
      : feedApi.sendPostFeedback(post.id, 'NOT_INTERESTED'));
  }, [translate, findPost, hidePost]);

  const handleEditCaption = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    actionsSheetRef.current?.dismiss();
    captionSheetRef.current?.present(post);
  }, [findPost]);

  const handleRequestDelete = useCallback((postId: string) => {
    actionsSheetRef.current?.dismiss();
    confirmDeleteSheetRef.current?.present(postId);
  }, []);

  const handleConfirmDelete = useCallback((postId: string) => {
    const post = findPost(postId);
    if (!post) return;
    hidePost(post.id, translate('feed.postDeleted'), () => latest.current.isDemo
      ? Promise.resolve()
      : feedApi.deletePost(post.id));
  }, [translate, findPost, hidePost]);

  /** Enregistre la nouvelle legende et redessine la seule carte concernee. */
  const handleSaveCaption = useCallback(async (postId: string, caption: string) => {
    if (latest.current.isDemo) {
      setFeedPostCaption(queryClient, postId, caption || null, new Date().toISOString());
      setEphemeralMessage(translate('feed.captionUpdated'));
      return;
    }
    const updated = await feedApi.updatePostCaption(postId, caption);
    setFeedPostCaption(queryClient, postId, updated.caption ?? null, updated.editedAt ?? null);
    setEphemeralMessage(translate('feed.captionUpdated'));
  }, [translate, queryClient]);

  /** Épingle ou désépingle, selon l'état lu par le serveur (C6c P3). */
  const handleTogglePin = useCallback((postId: string) => {
    const pinned = ownPostState.data?.pinned === true;
    actionsSheetRef.current?.dismiss();
    pinPost.mutate({ postId, pinned: !pinned }, {
      onSuccess: () => setEphemeralMessage(pinned ? translate('feed.postUnpinned') : translate('feed.postPinnedToYourProfile')),
      // Le serveur refuse la quatrième avec 409 PIN_LIMIT_REACHED et sa propre
      // phrase : l'interface la montre telle quelle.
      onError: (error: unknown) => setEphemeralMessage(getUserMessage(error)),
    });
  }, [translate, ownPostState.data?.pinned, pinPost]);

  /** Ouvre ou ferme les commentaires (C6c X3). */
  const handleToggleComments = useCallback((postId: string) => {
    const enabled = ownPostState.data?.commentsEnabled !== false;
    actionsSheetRef.current?.dismiss();
    setPostComments.mutate({ postId, enabled: !enabled }, {
      onSuccess: () => setEphemeralMessage(enabled ? translate('feed.commentsDisabled') : translate('feed.commentsEnabled')),
      onError: (error: unknown) => setEphemeralMessage(getUserMessage(error)),
    });
  }, [translate, ownPostState.data?.commentsEnabled, setPostComments]);

  /**
   * Partage la publication en story (C6c P4).
   *
   * <p>Le PREMIER média, par son identifiant : aucun fichier n'est renvoyé, la
   * story porte le même `mediaId`. Le serveur vérifie que ce média appartient
   * bien à la publication.</p>
   */
  const handleShareToStory = useCallback((postId: string) => {
    const post = findPost(postId);
    const mediaId = post?.media?.[0]?.id;
    actionsSheetRef.current?.dismiss();
    if (!mediaId) return;
    void createStory({
      mediaId,
      durationSeconds: 15,
      sharedPostId: postId,
      idempotencyKey: randomUuid(),
    })
      .then(() => setEphemeralMessage(translate('feed.sharedToYourStory')))
      .catch((error: unknown) => setEphemeralMessage(getUserMessage(error)));
  }, [translate, createStory, findPost]);

  /** Archive la publication : elle quitte le profil public et le fil (C6c X3). */
  const handleArchive = useCallback((postId: string) => {
    const archived = ownPostState.data?.status === 'ARCHIVED';
    actionsSheetRef.current?.dismiss();
    archivePost.mutate({ postId, archived: !archived }, {
      onSuccess: () => setEphemeralMessage(archived ? translate('feed.postUnarchived') : translate('feed.postArchived')),
      onError: (error: unknown) => setEphemeralMessage(getUserMessage(error)),
    });
  }, [translate, archivePost, ownPostState.data?.status]);

  /**
   * Les actions propres a une publication.
   *
   * <p>Demandees par le menu au moment de l'ouverture : les actions de
   * l'auteur ne doivent apparaitre que sur ses publications, et « Interesse »
   * change de libelle selon l'avis deja donne.</p>
   *
   * <p>C6c P1. Sur ses propres publications, les six options et leur ordre
   * viennent de `ownPostActions`, partagé avec la page de détail : un seul
   * endroit décide de ce menu.</p>
   */
  const extraActionsFor = useCallback((post: FeedPost): PostAction[] => {
    const isOwnPost = resolveFeedAuthorNavigation(latest.current.viewer, {
      authUserId: post.author_auth_user_id,
      profileId: post.author_profile_id,
    }).isOwnPost;
    if (isOwnPost) {
      const state = String(post.id) === menuPostId ? ownPostState.data : undefined;
      const press: Record<string, (postId: string) => void> = {
        pin: handleTogglePin,
        'edit-caption': handleEditCaption,
        comments: handleToggleComments,
        'share-story': handleShareToStory,
        archive: handleArchive,
        delete: handleRequestDelete,
      };
      return ownPostActions({
        pinned: state?.pinned,
        commentsEnabled: state?.commentsEnabled,
        hasMedia: post.media.length > 0,
        // Une publication archivée n'est pas servie par le fil.
        archived: false,
      }).map((action) => ({ ...action, onPress: press[action.key] }));
    }
    return [
      {
        key: 'interested',
        label: interestedPostIdsRef.current.has(post.id) ? translate('feed.removeInterest') : translate('events.interested'),
        icon: 'thumbs-up',
        onPress: handleInterested,
      },
      { key: 'not-interested', label: translate('explore.feedback.notInterested'), icon: 'eye-off', onPress: handleNotInterested },
    ];
  }, [translate, handleArchive, handleEditCaption, handleInterested, handleNotInterested, handleRequestDelete,
      handleShareToStory, handleToggleComments, handleTogglePin, menuPostId, ownPostState.data]);

  const handleSave = useCallback((postId: string) => {
    const post = findPost(postId);
    if (post) toggleSaved(post.id);
  }, [findPost, toggleSaved]);

  const handleFollow = useCallback((postId: string) => { void followAuthorOf(postId); }, [followAuthorOf]);

  const handleOpenOutingGroup = useCallback((postId: string) => { void openOutingGroupOf(postId); }, [openOutingGroupOf]);

  /**
   * Ne transmet que des valeurs simples et des gestionnaires stables : avec le
   * `React.memo` des cartes, seules celles dont une de ces valeurs change sont
   * redessinees, meme si `renderItem` lui-meme est recree.
   */
  const renderItem = useCallback(({ item, index }: ListRenderItemInfo<FeedItem>) => {
    /**
     * CP 1.2. La decision de lecture de CETTE carte, rendue par la regle unique
     * de `features/media/playback`. La pause manuelle n'entre pas ici : elle est
     * transmise a part, pour que la carte garde sa source et sa derniere image.
     */
    const isActive = shouldVideoPlay({
      hasSource: true,
      isVisible: index === activeIndex,
      isScreenFocused: gate.isScreenFocused,
      appIsActive: gate.appIsActive,
      isCovered: sheetOpen || suspended,
    });
    if (isSponsoredFeedItem(item)) {
      return <SponsoredFeedCard item={item} height={itemHeight} isActive={isActive} bottomOverlayInset={bottomOverlayInset} />;
    }
    const navigation = resolveFeedAuthorNavigation(viewer, {
      authUserId: item.author_auth_user_id,
      profileId: item.author_profile_id,
    });
    return <VerticalFeedItem
      post={item}
      actionRefs={index === 0 ? firstItemActionRefs : undefined}
      itemHeight={itemHeight}
      itemWidth={itemWidth}
      bottomOverlayInset={bottomOverlayInset}
      progressBarBottom={tabBar.top}
      progressBarSideInset={tabBar.left}
      isActive={isActive}
      isOwnPost={navigation.isOwnPost}
      isFollowing={Boolean(item.author_profile_id && followedAuthorIds.has(item.author_profile_id))}
      isSaved={savedPostIds.has(item.id)}
      isManuallyPaused={manuallyPausedPostId === String(item.id)}
      playbackRate={playbackRates[String(item.id)] ?? 1}
      onLike={handleLike}
      onComment={handleComment}
      onShare={handleShare}
      onSave={handleSave}
      onFollow={handleFollow}
      onAuthorPress={handleAuthorPress}
      onOpenOutingGroup={handleOpenOutingGroup}
      onTogglePause={handleTogglePause}
      onDoubleTapLike={handleDoubleTapLike}
      onLongPress={handleLongPress}
    />;
  }, [activeIndex, bottomOverlayInset, gate.appIsActive, gate.isScreenFocused, sheetOpen, suspended, firstItemActionRefs, followedAuthorIds, handleAuthorPress, handleComment, handleDoubleTapLike, handleFollow, handleLike, handleLongPress, handleOpenOutingGroup, handleSave, handleShare, handleTogglePause, itemHeight, itemWidth, manuallyPausedPostId, playbackRates, savedPostIds, tabBar.left, tabBar.top, viewer]);

  const keyExtractor = useCallback((item: FeedItem) => String(item.id), []);

  const getItemLayout = useCallback(
    (_data: ArrayLike<FeedItem> | null | undefined, index: number) => ({ length: itemHeight, offset: itemHeight * index, index }),
    [itemHeight],
  );

  return (
    <View className="flex-1" onLayout={(event) => {
      setItemHeight(Math.round(event.nativeEvent.layout.height));
      setItemWidth(Math.round(event.nativeEvent.layout.width));
    }}>
      {itemHeight > 0 ? (
        <FlatList
          style={{ flex: 1 }}
          data={visiblePosts}
          keyExtractor={keyExtractor}
          renderItem={renderItem}
          pagingEnabled
          snapToInterval={itemHeight}
          snapToAlignment="start"
          disableIntervalMomentum
          decelerationRate="fast"
          showsVerticalScrollIndicator={false}
          onEndReached={onEndReached}
          onEndReachedThreshold={0.5}
          onViewableItemsChanged={onViewableItemsChanged}
          viewabilityConfig={viewabilityConfig}
          getItemLayout={getItemLayout}
          removeClippedSubviews={false}
          initialNumToRender={2}
          maxToRenderPerBatch={3}
          windowSize={3}
          refreshControl={onRefresh ? <RefreshControl refreshing={refreshing} onRefresh={onRefresh} tintColor={colors.primary} /> : undefined}
          ListFooterComponent={isFetchingNextPage ? <View className="items-center py-6"><Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('navigation.loadingPosts')}</Text></View> : nextPageError ? <View className="px-5 py-5"><Text className="mb-3 text-center text-sm" style={{ color: colors.textSecondary }}>{nextPageError}</Text>{onRetryNextPage ? <Button label={translate('common.retry')} variant="secondary" onPress={onRetryNextPage} /> : null}</View> : null}
          ListEmptyComponent={(
            <View className="flex-1 items-center justify-center px-8 py-20">
              <Text className="text-center text-base font-semibold" style={{ color: colors.text }}>{translate('feed.noPosts')}</Text>
              <Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>{translate('feed.newDiscoveriesWillAppearHere')}</Text>
            </View>
          )}
        />
      ) : null}

      <FeedShareSheet
        visible={Boolean(sharePost)}
        post={sharePost}
        conversations={conversations}
        playbackRate={sharePost ? (playbackRates[String(sharePost.id)] ?? 1) : 1}
        isSaved={sharePost ? savedPostIds.has(sharePost.id) : false}
        isInterested={sharePost ? interestedPostIds.has(sharePost.id) : false}
        onClose={() => setSharePost(null)}
        onSendToFriend={(conversationId) => {
          if (!sharePost) return;
          sendMessage.mutate(
            { conversation_id: conversationId, body: translate('feed.discoverThisPostOnYeyamoV0', { v0: String(postShareUrl(sharePost.id)) }) },
            {
              onSuccess: () => {
                setSharePost(null);
                Alert.alert(translate('feed.sent'), translate('feed.postSent'));
              },
              onError: () => Alert.alert(translate('comments.sendErrorTitle'), translate('feed.couldntSendThePost')),
            },
          );
        }}
        onPlaybackRateChange={(rate) => {
          if (sharePost) setPlaybackRates((current) => ({ ...current, [String(sharePost.id)]: rate }));
        }}
        onSave={() => {
          if (sharePost) toggleSaved(sharePost.id);
        }}
        onInterested={() => {
          // Meme chemin que le menu d'actions : l'avis part vers le serveur au
          // lieu de rester un etat local perdu au prochain chargement.
          if (sharePost) handleInterested(String(sharePost.id));
        }}
        onNotInterested={() => {
          if (!sharePost) return;
          const target = sharePost;
          setSharePost(null);
          handleNotInterested(String(target.id));
        }}
        onReport={() => {
          if (!sharePost) return;
          const target = sharePost;
          setSharePost(null);
          setReportPost(target);
        }}
      />

      <FeedReportSheet
        visible={Boolean(reportPost)}
        post={reportPost}
        onClose={() => setReportPost(null)}
      />

      <CommentsSheet ref={commentsSheetRef} onDismiss={() => setSheetOpen(false)} />

      <PostActionsSheet
        ref={actionsSheetRef}
        shareUrlFor={(post) => postShareUrl(post.id)}
        isSavedFor={(post) => savedPostIds.has(post.id)}
        isOwnPostFor={(post) => resolveFeedAuthorNavigation(viewer, { authUserId: post.author_auth_user_id, profileId: post.author_profile_id }).isOwnPost}
        playbackRateFor={(post) => playbackRates[String(post.id)] ?? 1}
        onChangePlaybackRate={handleChangePlaybackRate}
        onToggleSave={handleSave}
        onReport={handleReport}
        extraActionsFor={extraActionsFor}
      />

      <CaptionEditSheet ref={captionSheetRef} onSave={handleSaveCaption} />

      <ConfirmDeleteSheet ref={confirmDeleteSheetRef} onConfirm={handleConfirmDelete} />

      <FeedEphemeralMessage
        message={ephemeralMessage}
        bottomInset={bottomOverlayInset}
        onHide={hideEphemeralMessage}
      />
    </View>
  );
}
