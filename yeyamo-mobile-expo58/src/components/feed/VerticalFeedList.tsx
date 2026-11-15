import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, FlatList, KeyboardAvoidingView, Modal, Platform, RefreshControl, Text, View } from 'react-native';
import { useYeyamoTabBarHeight } from '@/components/navigation/useYeyamoTabBarHeight';
import { useFocusEffect, useRouter } from 'expo-router';
import type { ListRenderItemInfo, ViewToken } from 'react-native';
import { FeedShareSheet } from './FeedShareSheet';
import { SponsoredFeedCard } from './SponsoredFeedCard';
import { VerticalFeedItem } from './VerticalFeedItem';
import { useTrackAdImpression } from '@/features/ads/useAds';
import { useAuthStore } from '@/features/auth/auth.store';
import { useConversations, useResolveOutingGroup, useSendMessage } from '@/features/chat/useChat';
import { useLikePost } from '@/features/feed/useFeed';
import { feedService } from '@/features/feed/feed.service';
import { isSponsoredFeedItem, type FeedItem, type FeedPost } from '@/features/feed/types';
import { useCurrentViewerContentIdentity, useFollowActions } from '@/features/social/useSocial';
import { traceFeedRuntime, traceInteractionRuntime, traceMessageRuntime, traceSocialRuntime } from '@/features/social/social.runtime-trace';
import { resolveFeedAuthorNavigation } from '@/features/feed/feed.identity';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import { useAppIsActive } from '@/hooks/useAppIsActive';
import type { AppApiError, EntityId } from '@/types/api.types';
import { Button } from '@/components/ui/Button';
import { CommentsThread } from '@/components/comments/CommentsThread';
import { FeedReportSheet } from './FeedReportSheet';

type VerticalFeedListProps = {
  posts: FeedItem[];
  onEndReached?: () => void;
  onRefresh?: () => void;
  refreshing?: boolean;
  isFetchingNextPage?: boolean;
  nextPageError?: string | null;
  onRetryNextPage?: () => void;
};

export function VerticalFeedList({ posts, onEndReached, onRefresh, refreshing = false, isFetchingNextPage = false, nextPageError, onRetryNextPage }: VerticalFeedListProps) {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerAuthUserId = useAuthStore((state) => state.user?.id ? String(state.user.id) : null);
  const { data: viewerIdentity } = useCurrentViewerContentIdentity();
  const [activeIndex, setActiveIndex] = useState(0);
  const [itemHeight, setItemHeight] = useState(0);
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
  const [playbackRates, setPlaybackRates] = useState<Record<string, number>>({});
  const [sharePost, setSharePost] = useState<FeedPost | null>(null);
  const [reportPost, setReportPost] = useState<FeedPost | null>(null);
  const [commentsPostId, setCommentsPostId] = useState<string | null>(null);
  const { mutate: toggleLike } = useLikePost();
  const { follow, unfollow } = useFollowActions();
  const { data: conversations = [] } = useConversations();
  const sendMessage = useSendMessage();
  const resolveOutingGroup = useResolveOutingGroup();
  const trackImpression = useTrackAdImpression();
  const tabBarHeight = useYeyamoTabBarHeight();
  const bottomOverlayInset = tabBarHeight + 18;
  const visiblePosts = useMemo(
    () => posts.filter((post) => isSponsoredFeedItem(post) || !hiddenPostIds.has(post.id)),
    [hiddenPostIds, posts],
  );

  // Les onglets d'expo-router restent montes quand on en change : sans garde de
  // focus, `activeIndex` ne bouge pas en quittant le Feed, `shouldPlay` reste
  // vrai et la video continue de jouer, son compris (cf. RAPPORT_15 D1).
  const [isScreenFocused, setIsScreenFocused] = useState(true);
  useFocusEffect(useCallback(() => {
    setIsScreenFocused(true);
    return () => setIsScreenFocused(false);
  }, []));
  const appIsActive = useAppIsActive();
  const feedActive = isScreenFocused && appIsActive;

  useEffect(() => {
    setFollowedAuthorIds(new Set(posts
      .filter((post): post is FeedPost => !isSponsoredFeedItem(post))
      .filter((post) => post.author_is_following)
      .map((post) => post.author_profile_id)
      .filter((profileId): profileId is EntityId => profileId !== null && profileId !== undefined)));
  }, [posts]);

  const onViewableItemsChanged = useCallback(
    ({ viewableItems }: { viewableItems: ViewToken[] }) => {
      if (viewableItems.length > 0 && viewableItems[0].index !== null) setActiveIndex(viewableItems[0].index);
      viewableItems.forEach((token) => {
        const item = token.item as FeedItem;
        if (token.isViewable && isSponsoredFeedItem(item) && !trackedDeliveries.current.has(item.delivery_id)) {
          trackedDeliveries.current.add(item.delivery_id);
          trackImpression.mutate(
            { deliveryId: item.delivery_id, impressionTrackingToken: item.impression_tracking_token, viewDurationMs: 1_000 },
            { onError: () => trackedDeliveries.current.delete(item.delivery_id) },
          );
        }
      });
    },
    [trackImpression],
  );

  const viewabilityConfig = useRef({ itemVisiblePercentThreshold: 50, minimumViewTime: 1_000 }).current;

  const viewer = useMemo(() => ({
    authUserId: viewerAuthUserId,
    profileId: viewerIdentity?.profileId ?? null,
  }), [viewerAuthUserId, viewerIdentity?.profileId]);

  const handleAuthorPress = useCallback((post: FeedPost) => {
    const navigation = resolveFeedAuthorNavigation(viewer, {
      authUserId: post.author_auth_user_id,
      profileId: post.author_profile_id,
    });
    traceFeedRuntime('FEED_PROFILE_NAVIGATION', {
      viewerAuthUserId, viewerProfileId: viewer.profileId,
      postAuthorAuthUserId: post.author_auth_user_id ?? null,
      postAuthorProfileId: post.author_profile_id ?? null,
      isOwnPost: navigation.isOwnPost, destination: navigation.destination,
      postId: String(post.id),
    });
    if (navigation.destination === 'OWN_PROFILE_TAB') router.push('/(tabs)/profile');
    else if (navigation.destination === 'PUBLIC_PROFILE' && navigation.profileId) router.push(`/(profile)/${navigation.profileId}`);
    else Alert.alert('Profil indisponible', "L'auteur de cette publication n'a pas encore de profil social utilisable.");
  }, [router, viewer, viewerAuthUserId]);

  const handleFollow = useCallback(async (post: FeedPost) => {
    const navigation = resolveFeedAuthorNavigation(viewer, {
      authUserId: post.author_auth_user_id,
      profileId: post.author_profile_id,
    });
    const authorId = navigation.profileId;
    if (!authorId) {
      traceSocialRuntime('FOLLOW_TARGET_UNRESOLVED', {
        flow: 'follow', viewerAuthUserId, viewerProfileId: viewer.profileId,
        targetAuthUserId: post.author_auth_user_id ?? null, targetProfileId: null, postId: String(post.id),
      });
      return;
    }
    traceSocialRuntime('FOLLOW_TARGET_RESOLVED', {
      flow: 'follow', viewerAuthUserId, viewerProfileId: viewer.profileId,
      targetAuthUserId: post.author_auth_user_id ?? null, targetProfileId: String(authorId),
      isSelf: navigation.isOwnPost, postId: String(post.id),
    });
    if (navigation.isOwnPost) return;
    const wasFollowing = followedAuthorIds.has(authorId);
    setFollowedAuthorIds((current) => {
      const next = new Set(current);
      if (wasFollowing) next.delete(authorId);
      else next.add(authorId);
      return next;
    });

    if (isDemo) return;
    try {
      await (wasFollowing ? unfollow.mutateAsync(authorId) : follow.mutateAsync(authorId));
    } catch (error) {
      const apiError = error as AppApiError;
      traceSocialRuntime('FOLLOW_ERROR', {
        flow: 'follow', status: apiError.status ?? null, serverCode: apiError.code ?? null,
        serverMessage: apiError.message ?? null, targetProfileId: String(authorId),
        correlationId: apiError.correlationId ?? null,
      });
      setFollowedAuthorIds((current) => {
        const next = new Set(current);
        if (wasFollowing) next.add(authorId);
        else next.delete(authorId);
        return next;
      });
      Alert.alert('Action impossible', "Votre abonnement n'a pas pu être mis à jour.");
    }
  }, [follow, followedAuthorIds, isDemo, unfollow, viewer, viewerAuthUserId]);

  const applySaved = useCallback((postId: EntityId, saved: boolean) => {
    const next = new Set(savedPostIdsRef.current);
    if (saved) next.add(postId);
    else next.delete(postId);
    savedPostIdsRef.current = next;
    setSavedPostIds(next);
  }, []);

  /**
   * L'enregistrement n'etait qu'un etat local : il etait perdu au rechargement
   * du Feed alors que `PUT/DELETE /interactions/posts/{id}/favorite` existe et
   * que l'ecran de detail l'appelle deja (cf. RAPPORT_15, constat 11).
   */
  const toggleSaved = useCallback((postId: EntityId) => {
    const wasSaved = savedPostIdsRef.current.has(postId);
    applySaved(postId, !wasSaved);
    if (isDemo) return;
    traceInteractionRuntime('SAVE_REQUEST', {
      flow: 'save', postId: String(postId), viewerUserId: viewerAuthUserId, beforeSaved: wasSaved,
    });
    void feedService.toggleSave(postId, wasSaved)
      .then(() => traceInteractionRuntime('SAVE_RESPONSE', {
        flow: 'save', postId: String(postId), viewerUserId: viewerAuthUserId, afterSaved: !wasSaved,
      }))
      .catch((error: unknown) => {
        const apiError = error as AppApiError;
        traceInteractionRuntime('SAVE_ROLLBACK', {
          flow: 'save', postId: String(postId), viewerUserId: viewerAuthUserId,
          restoredSaved: wasSaved, status: apiError.status ?? null, serverCode: apiError.code ?? null,
        });
        applySaved(postId, wasSaved);
        Alert.alert('Enregistrement impossible', getUserMessage(error));
      });
  }, [applySaved, isDemo, viewerAuthUserId]);

  const handleOpenOutingGroup = useCallback(async (post: FeedPost) => {
    const outingId = post.reference_type === 'EVENT' ? post.reference_id : null;
    if (!outingId || resolveOutingGroup.isPending) return;
    traceMessageRuntime('OUTING_GROUP_NAVIGATION_REQUEST', { outingId, source: 'feed', postId: String(post.id) });
    try {
      const group = await resolveOutingGroup.mutateAsync(outingId);
      traceMessageRuntime('OUTING_GROUP_NAVIGATION_SUCCESS', { outingId, source: 'feed', conversationId: String(group.id) });
      router.push(`/(chat)/${group.id}`);
    } catch (error) {
      const apiError = error as AppApiError;
      traceMessageRuntime('OUTING_GROUP_NAVIGATION_ERROR', { outingId, source: 'feed', status: apiError.status ?? null, code: apiError.code ?? null });
      const message = apiError.status === 403
        ? 'Participez d’abord à cette sortie pour accéder à son groupe.'
        : apiError.status === 404
          ? 'Le groupe de cette sortie est encore en cours de préparation. Réessayez dans un instant.'
          : 'Le groupe n’a pas pu être ouvert. Réessayez plus tard.';
      Alert.alert('Groupe indisponible', message);
    }
  }, [resolveOutingGroup, router]);

  const renderItem = useCallback(({ item, index }: ListRenderItemInfo<FeedItem>) => {
    if (isSponsoredFeedItem(item)) {
      return <SponsoredFeedCard item={item} height={itemHeight} isActive={feedActive && index === activeIndex} bottomOverlayInset={bottomOverlayInset} />;
    }
    const navigation = resolveFeedAuthorNavigation(viewer, {
      authUserId: item.author_auth_user_id,
      profileId: item.author_profile_id,
    });
    return <VerticalFeedItem
      post={item}
      height={itemHeight}
      bottomOverlayInset={bottomOverlayInset}
      isActive={feedActive && index === activeIndex}
      isFollowing={Boolean(item.author_profile_id && followedAuthorIds.has(item.author_profile_id))}
      canFollow={!navigation.isOwnPost && navigation.profileId !== null}
      isSaved={savedPostIds.has(item.id)}
      playbackRate={playbackRates[String(item.id)] ?? 1}
      onFollow={() => void handleFollow(item)}
      onAuthorPress={() => handleAuthorPress(item)}
      onLike={() => {
        const postId = String(item.id);
        if (likeMutationsInFlight.current.has(postId)) return;
        likeMutationsInFlight.current.add(postId);
        toggleLike(
          { postId: item.id, isLiked: item.is_liked },
          { onSettled: () => likeMutationsInFlight.current.delete(postId) },
        );
      }}
      onComment={() => setCommentsPostId(String(item.id))}
      onShare={() => setSharePost(item)}
      onSave={() => toggleSaved(item.id)}
      onOpenOutingGroup={item.reference_type === 'EVENT' && item.reference_id ? () => void handleOpenOutingGroup(item) : undefined}
    />;
  }, [activeIndex, bottomOverlayInset, feedActive, followedAuthorIds, handleAuthorPress, handleFollow, handleOpenOutingGroup, itemHeight, playbackRates, savedPostIds, toggleLike, toggleSaved, viewer]);

  return (
    <View className="flex-1" onLayout={(event) => setItemHeight(Math.round(event.nativeEvent.layout.height))}>
      {itemHeight > 0 ? (
        <FlatList
          style={{ flex: 1 }}
          data={visiblePosts}
          keyExtractor={(item) => String(item.id)}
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
          getItemLayout={(_data, index) => ({ length: itemHeight, offset: itemHeight * index, index })}
          removeClippedSubviews={false}
          initialNumToRender={2}
          maxToRenderPerBatch={3}
          windowSize={3}
          refreshControl={onRefresh ? <RefreshControl refreshing={refreshing} onRefresh={onRefresh} tintColor={colors.primary} /> : undefined}
          ListFooterComponent={isFetchingNextPage ? <View className="items-center py-6"><Text className="text-sm" style={{ color: colors.textSecondary }}>Chargement des publications…</Text></View> : nextPageError ? <View className="px-5 py-5"><Text className="mb-3 text-center text-sm" style={{ color: colors.textSecondary }}>{nextPageError}</Text>{onRetryNextPage ? <Button label="Réessayer" variant="secondary" onPress={onRetryNextPage} /> : null}</View> : null}
          ListEmptyComponent={(
            <View className="flex-1 items-center justify-center px-8 py-20">
              <Text className="text-center text-base font-semibold" style={{ color: colors.text }}>Aucune publication pour le moment</Text>
              <Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>Les nouvelles découvertes apparaîtront ici.</Text>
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
            { conversation_id: conversationId, body: `Découvre cette publication sur Yeyamo\nhttps://yeyamo.app/posts/${sharePost.id}` },
            {
              onSuccess: () => {
                setSharePost(null);
                Alert.alert('Envoyé', 'La publication a été envoyée.');
              },
              onError: () => Alert.alert('Envoi impossible', "La publication n'a pas pu être envoyée."),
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
          if (!sharePost) return;
          const postId = sharePost.id;
          setInterestedPostIds((current) => {
            const next = new Set(current);
            if (next.has(postId)) next.delete(postId);
            else next.add(postId);
            return next;
          });
        }}
        onNotInterested={() => {
          if (!sharePost) return;
          const postId = sharePost.id;
          setSharePost(null);
          setHiddenPostIds((current) => new Set(current).add(postId));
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

      <Modal visible={Boolean(commentsPostId)} transparent animationType="slide" onRequestClose={() => setCommentsPostId(null)}>
        <KeyboardAvoidingView className="flex-1 justify-end" behavior={Platform.OS === 'ios' ? 'padding' : 'height'} keyboardVerticalOffset={0}>
          <View className="overflow-hidden rounded-t-[28px] border-t" style={{ height: Math.max(300, Math.round((itemHeight - tabBarHeight) * 0.54)), backgroundColor: colors.surfaceElevated, borderColor: colors.border, shadowColor: '#000000', shadowOpacity: 0.28, shadowRadius: 16, elevation: 12 }}>
            {commentsPostId ? <CommentsThread postId={commentsPostId} onClose={() => setCommentsPostId(null)} presentation="sheet" /> : null}
          </View>
        </KeyboardAvoidingView>
      </Modal>
    </View>
  );
}
