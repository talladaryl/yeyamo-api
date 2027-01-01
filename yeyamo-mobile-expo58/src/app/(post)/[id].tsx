import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Alert, Dimensions, Platform, Pressable, ScrollView, Share, Text, TextInput, TouchableOpacity, View, useWindowDimensions } from 'react-native';
import { useLocalSearchParams, useRouter, type Href } from 'expo-router';
import { openDetail } from '@/features/navigation/modal-stack';
import { mediaFrame } from '@/features/feed/media-frame';
import { Avatar } from '@/components/ui/Avatar';
import { useCurrentViewerContentIdentity } from '@/features/social/useSocial';
import { commentAuthorDestination } from '@/features/comments/comment-navigation';
import { profileHref } from '@/utils/profile-route';
import { formatPostDate } from '@/utils/datetime';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { Ionicons } from '@expo/vector-icons';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { useQueryClient } from '@tanstack/react-query';
import { useThemeStore } from '@/features/theme/theme.store';
import { useDeletePost, useOwnPostActions, usePostDetail } from '@/features/post/usePost';
import type { PostComment } from '@/features/feed/types';
import { feedService } from '@/features/feed/feed.service';
import { feedApi } from '@/features/feed/feed.api';
import { incrementFeedCommentCount, setFeedPostLikeState, setFeedPostSavedState } from '@/features/feed/useFeed';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePlaybackGate } from '@/features/media/usePlaybackGate';
import { useAndroidKeyboardHeight } from '@/hooks/useAndroidKeyboardHeight';
import { traceFeedRuntime, traceInteractionRuntime } from '@/features/social/social.runtime-trace';
import { postShareUrl } from '@/features/feed/feed.share';
import { resolveFeedAuthorNavigation } from '@/features/feed/feed.identity';
import { OwnPostActionsSheet } from '@/components/post/OwnPostActionsSheet';
import { PostReferenceCard } from '@/components/post/PostReferenceCard';
import { CaptionEditSheet, type CaptionEditSheetHandle } from '@/components/feed/CaptionEditSheet';
import { ConfirmDeleteSheet, type ConfirmDeleteSheetHandle } from '@/components/feed/ConfirmDeleteSheet';
import type { OwnPostActionKey } from '@/features/post/own-post-actions';
import { useCreateStory } from '@/features/story/useStory';
import { randomUuid } from '@/utils/id';
import { getUserMessage } from '@/services/api/errors';

const { width } = Dimensions.get('window');

export default function PostDetailScreen() {
  const translate = useTypedT();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);

  /**
   * C6b C1. Le gestionnaire d'appui sur l'auteur d'un commentaire, ou `undefined`
   * quand il n'y a nulle part ou aller (compte supprime, auteur non resolu).
   */
  const commentAuthorNavigator = (author: PostComment['author']) => {
    const navigation = commentAuthorDestination(
      { authUserId: viewerUserId == null ? null : String(viewerUserId), profileId: viewerIdentity?.profileId ?? null },
      { user: author as never },
    );
    if (navigation.destination === 'UNRESOLVED_AUTHOR') return undefined;
    return () => {
      if (navigation.destination === 'OWN_PROFILE_TAB') {
        openDetail('/(tabs)/profile');
        return;
      }
      openDetail(profileHref({ id: navigation.profileId, username: String(navigation.profileId ?? '') }));
    };
  };
  const queryClient = useQueryClient();
  const viewerUserId = useAuthStore((state) => state.user?.id ?? null);
  // C6b C1. Un commentaire porte l'identifiant de PROFIL de son auteur, pas son
  // identifiant d'authentification : c'est celui-la qu'il faut comparer.
  const { data: viewerIdentity } = useCurrentViewerContentIdentity();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const recordedViewPostId = useRef<string | null>(null);
  const [interactionState, setInteractionState] = useState<{
    postId: string;
    isLiked: boolean;
    isSaved: boolean;
    likesCount: number;
  } | null>(null);
  const [comment, setComment] = useState('');
  const insets = useSafeAreaInsets();
  const androidKeyboardHeight = useAndroidKeyboardHeight();
  const { data: post, isLoading, refetch } = usePostDetail(id);
  /*
   * C6c P1. Le menu « ⋯ » de SA publication, avec les six options de la phase 1.
   * L'état vient de `GET /posts/{id}`, que cet écran lit déjà : il connaît donc
   * l'épingle et l'état des commentaires sans lecture supplémentaire.
   */
  const [menuOpen, setMenuOpen] = useState(false);
  const captionSheetRef = useRef<CaptionEditSheetHandle>(null);
  const confirmDeleteSheetRef = useRef<ConfirmDeleteSheetHandle>(null);
  const { pin: pinPost, setComments: setPostComments, archive: archivePost } = useOwnPostActions();
  const { mutateAsync: createStory } = useCreateStory();
  const { mutateAsync: deletePost } = useDeletePost();
  const isOwnPost = resolveFeedAuthorNavigation(
    { authUserId: viewerUserId == null ? null : String(viewerUserId), profileId: viewerIdentity?.profileId ?? null },
    { authUserId: post?.author_auth_user_id, profileId: post?.author_profile_id },
  ).isOwnPost;
  const commentsEnabled = post?.comments_enabled !== false;

  /** Chaque option du menu, branchée de bout en bout (C6c P1). */
  const handleMenuAction = useCallback((key: OwnPostActionKey) => {
    if (!post) return;
    setMenuOpen(false);
    const postId = String(post.id);
    const failed = (error: unknown) => Alert.alert(translate('adventure.actionFailedTitle'), getUserMessage(error));
    switch (key) {
      case 'pin':
        pinPost.mutate({ postId, pinned: post.pinned !== true }, { onError: failed });
        return;
      case 'edit-caption':
        captionSheetRef.current?.present(post);
        return;
      case 'comments':
        setPostComments.mutate({ postId, enabled: post.comments_enabled === false }, { onError: failed });
        return;
      case 'share-story': {
        const mediaId = post.media?.[0]?.id;
        if (!mediaId) return;
        void createStory({ mediaId, durationSeconds: 15, sharedPostId: postId, idempotencyKey: randomUuid() })
          .catch(failed);
        return;
      }
      case 'archive':
        archivePost.mutate({ postId, archived: post.status !== 'ARCHIVED' }, {
          onSuccess: () => { void refetch(); },
          onError: failed,
        });
        return;
      case 'delete':
        confirmDeleteSheetRef.current?.present(postId);
    }
  }, [translate, archivePost, createStory, pinPost, post, refetch, setPostComments]);

  /** Enregistre la nouvelle description, puis relit la publication. */
  const handleSaveCaption = useCallback(async (postId: string, caption: string) => {
    await feedApi.updatePostCaption(postId, caption);
    await refetch();
  }, [refetch]);

  const handleConfirmDelete = useCallback((postId: string) => {
    void deletePost(postId)
      .then(() => router.back())
      .catch((error: unknown) => Alert.alert(translate('chat.couldntDelete'), getUserMessage(error)));
  }, [translate, deletePost, router]);

  // Videos of the carousel play only while this screen is the focused one, so
  // navigating to the comments or back to the Feed stops the sound. Le focus ne
  // couvre pas la mise en arriere-plan de l'application : sans `appIsActive`,
  // le son continuait apres le passage au multitache (cf. RAPPORT_15 D1).
  // CP 1.2. Une seule garde partagee, au lieu de la paire focus/AppState que
  // chaque ecran recopiait.
  const { active: carouselActive } = usePlaybackGate();

  const { height: windowHeight } = useWindowDimensions();

  const carouselItems = useMemo<CarouselMediaItem[]>(
    () => (post?.media ?? []).map((media) => ({
      id: String(media.id),
      type: media.type,
      url: media.url,
      thumbnailUrl: media.thumbnail_url,
    })),
    [post?.media],
  );

  /**
   * Le cadre du média, règle commune au fil et au détail (T2-D 3.2).
   *
   * <p>Sur les dimensions rendues par media-service, donc connues avant le
   * premier rendu : aucune mesure de l'image chargée, donc aucun saut.</p>
   */
  const detailFrame = useMemo(() => {
    const first = post?.media?.[0];
    return mediaFrame({
      width: first?.width,
      height: first?.height,
      frameWidth: width,
      visibleHeight: windowHeight,
    });
  }, [post?.media, windowHeight]);

  useEffect(() => {
    if (!post || !id || isDemo || recordedViewPostId.current === id) return;
    recordedViewPostId.current = id;
    void feedApi.recordView(id)
      .then(() => queryClient.invalidateQueries({ queryKey: ['profile', 'backend'] }))
      .catch(() => { recordedViewPostId.current = null; });
  }, [id, isDemo, post, queryClient]);

  const currentInteraction = interactionState?.postId === id ? interactionState : null;
  const isLiked = currentInteraction?.isLiked ?? post?.is_liked ?? false;
  const isSaved = currentInteraction?.isSaved ?? post?.is_saved ?? false;
  const likesCount = currentInteraction?.likesCount ?? post?.likes_count ?? 0;

  const handleLike = async () => {
    const previous = isLiked;
    const previousCount = likesCount;
    setInteractionState({
      postId: id,
      isLiked: !previous,
      isSaved,
      likesCount: previousCount + (previous ? -1 : 1),
    });
    try {
      traceInteractionRuntime('LIKE_REQUEST', { flow: 'post-detail', postId: id, viewerUserId, beforeLiked: previous });
      await feedService.toggleLike(id, previous);
      // Targeted rewrite of this one card instead of reloading every Feed page
      // behind the detail screen (cf. RAPPORT_15 D4, cause 1).
      setFeedPostLikeState(queryClient, id, !previous, previousCount + (previous ? -1 : 1));
      await refetch();
      traceInteractionRuntime('LIKE_REFETCH', { flow: 'post-detail', postId: id, viewerUserId, afterLiked: !previous });
    } catch {
      setInteractionState({ postId: id, isLiked: previous, isSaved, likesCount: previousCount });
      Alert.alert(translate('adventure.actionFailedTitle'), translate('posts.couldntSaveYourLike'));
    }
  };

  const handleSave = async () => {
    const previous = isSaved;
    setInteractionState({ postId: id, isLiked, isSaved: !previous, likesCount });
    try {
      await feedService.toggleSave(id, previous);
      setFeedPostSavedState(queryClient, id, !previous);
    } catch {
      setInteractionState({ postId: id, isLiked, isSaved: previous, likesCount });
      Alert.alert(translate('adventure.actionFailedTitle'), translate('posts.couldntSaveThisItem'));
    }
  };

  const handleComment = async () => {
    const body = comment.trim();
    if (!body) return;
    try {
      traceInteractionRuntime('COMMENT_REQUEST', { flow: 'post-detail', postId: id, viewerUserId, bodyLength: body.length });
      await feedApi.addComment(id, body);
      setComment('');
      incrementFeedCommentCount(queryClient, id, 1);
      await refetch();
      traceInteractionRuntime('COMMENT_REFETCH', { flow: 'post-detail', postId: id, viewerUserId });
    } catch {
      Alert.alert(translate('comments.sendErrorTitle'), translate('comments.sendError'));
    }
  };

  const handleShare = async () => {
    const result = await Share.share({ message: postShareUrl(id) });
    if (result.action === Share.sharedAction) {
      try {
        await feedApi.recordShare(id);
      } catch {
        // The native share succeeded; analytics failure must not mislead the user.
      }
    }
  };

  if (isLoading || !post) {
    return (
      <View className="flex-1 items-center justify-center" style={{ backgroundColor: colors.background }}>
        <ActivityIndicator color={colors.primary} />
      </View>
    );
  }

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <ScrollView
        showsVerticalScrollIndicator={false}
        contentContainerStyle={Platform.OS === 'android' ? { paddingBottom: insets.bottom + androidKeyboardHeight } : undefined}
      >
        {/* Author Header */}
        <View className="flex-row items-center justify-between px-4 py-3">
          <View className="flex-row items-center gap-3">
            {/* C6b A2/A3. `className="rounded-full"` n'est pas applique par
                `expo-image` : ces photos etaient CARREES ici, alors qu'elles
                etaient rondes dans la feuille du fil, qui passe par <Avatar>.
                Un seul composant, un cercle garanti par le style. */}
            <Avatar uri={post.author.avatar_url} displayName={post.author.display_name} size="md" />
            <View>
              <View className="flex-row items-center gap-1">
                <View className="flex-row items-center gap-1.5">
                  <Text className="font-semibold text-base" style={{ color: colors.text }}>{post.author.display_name}</Text>
                  {/* C5 K2. Le meme badge qu'au fil, le meme composant. */}
                  {post.author.certified ? <CertifiedBadge size="md" /> : null}
                </View>
                {post.author.is_verified && (
                  <Ionicons name="checkmark-circle" size={16} color="#3B82F6" />
                )}
              </View>
              {/* C4 T5.1. Affichait « 2026-12-08T20:54:04.075442Z » tel quel. */}
              <Text className="text-xs" style={{ color: colors.textSecondary }}>
                {formatPostDate(post.created_at)}
                {/* C6c X3. « Modifié » vient de editedAt, jamais d'une comparaison
                    avec updatedAt, qui bouge aussi pour un archivage. */}
                {post.edited_at ? ' ' + translate('posts.edited') : ''}
                {post.status === 'ARCHIVED' ? ' ' + translate('posts.archived') : ''}
              </Text>
            </View>
          </View>
          {isOwnPost ? (
            <TouchableOpacity
              onPress={() => setMenuOpen(true)}
              hitSlop={10}
              accessibilityRole="button"
              accessibilityLabel={translate('posts.postActions')}
            >
              <Ionicons name="ellipsis-horizontal" size={22} color={colors.text} />
            </TouchableOpacity>
          ) : null}
        </View>

        {/* Post media — every attachment, swipeable.

            T2-D 3.2 : le cadre suit le ratio RÉEL du premier média, borné entre
            9:16 et 1,91:1 et plafonné à 75 % de la hauteur visible. Il valait
            `width * 1.25`, soit 4:5 pour tout le monde : un panorama y perdait
            son sujet exactement comme dans le fil. Les médias suivants sont
            affichés en entier dans ce cadre -- c'est pourquoi `contentFit` passe
            à `contain` dès qu'il y en a plus d'un. */}
        {carouselItems.length ? (
          <MediaCarousel
            items={carouselItems}
            width={width}
            height={detailFrame.height}
            contentFit={detailFrame.contain || carouselItems.length > 1 ? 'contain' : 'cover'}
            isActive={carouselActive}
            onIndexChange={(index) => traceFeedRuntime('CAROUSEL_PAGE_CHANGE', { postId: String(id), index, total: carouselItems.length })}
          />
        ) : null}

        {/* C6c L3. La carte « Associé à », juste sous le média : type, titre figé
            à l'écriture, et ce qu'un appui ouvre. Rien n'est dessiné quand la
            publication n'a pas d'association. */}
        <PostReferenceCard
          className="mx-4 mt-3"
          referenceType={post.reference_type}
          referenceId={post.reference_id}
          referenceTitle={post.reference_title}
          activityKind={post.reference_subtype}
          // T2-D 5.2. Un événement annulé : la carte le dit et n'ouvre plus
          // rien, la publication reste visible.
          referenceState={post.reference_state}
          targetType={post.linkedContent?.type ?? null}
          targetId={post.linkedContent?.id ?? null}
        />

        {/* Action Buttons */}
        <View className="flex-row items-center justify-between px-4 py-3">
          <View className="flex-row items-center gap-4">
            <TouchableOpacity onPress={handleLike} className="flex-row items-center gap-1">
              <Ionicons 
                name={isLiked ? 'heart' : 'heart-outline'} 
                size={26} 
                color={isLiked ? '#EF4444' : colors.text}
              />
              <Text className="font-semibold" style={{ color: colors.text }}>{likesCount}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => router.push(`/(post)/${id}/comments`)} className="flex-row items-center gap-1">
              <Ionicons name="chatbubble-outline" size={24} color={colors.text} />
              <Text className="font-semibold" style={{ color: colors.text }}>{post.comments_count}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => void handleShare()} accessibilityLabel={translate('posts.sharePost')}>
              <Ionicons name="paper-plane-outline" size={24} color={colors.text} />
            </TouchableOpacity>
          </View>
          <TouchableOpacity onPress={handleSave}>
            <Ionicons 
              name={isSaved ? 'bookmark' : 'bookmark-outline'} 
              size={24} 
              color={colors.text}
            />
          </TouchableOpacity>
        </View>

        {/* Caption */}
        <View className="px-4 pb-3">
          <Text className="text-sm leading-5" style={{ color: colors.text }}>
            <Text className="font-semibold">{post.author.display_name} </Text>
            {post.caption}
          </Text>
          {post.place_tag && (
            <TouchableOpacity
              onPress={() => openDetail(`/(places)/${post.place_tag?.id}` as Href)}
              className="flex-row items-center gap-1 mt-2"
              // T2-D 2.1. Ce n'est pas un bouton d'action -- c'est le lieu associé,
              // écrit comme une métadonnée -- mais il s'appuie, et sa ligne ne fait
              // qu'une vingtaine de points. `hitSlop` porte la cible à 44 sans rien
              // changer au dessin.
              hitSlop={{ top: 12, bottom: 12, left: 12, right: 12 }}
              accessibilityRole="button"
              accessibilityLabel={translate('posts.viewPlaceV0', { v0: String(post.place_tag.name) })}
            >
              <Ionicons name="location-outline" size={14} color={colors.textSecondary} />
              <Text className="text-xs" style={{ color: colors.textSecondary }}>{post.place_tag.name}</Text>
            </TouchableOpacity>
          )}
        </View>

        {/* Comments Section */}
        <View className="px-4 pb-4">
          <Text className="font-semibold text-base mb-4" style={{ color: colors.text }}>
            {translate('posts.comments')}{post.comments_count})
          </Text>

          {post.comments?.map((commentItem) => {
            // C6b C1. La photo ET le nom ouvrent le profil ; un compte supprime
            // ou non resolu ne rend aucun gestionnaire, donc rien n'est cliquable.
            const openAuthor = commentAuthorNavigator(commentItem.author);
            return (
            <View key={commentItem.id} className="flex-row items-start gap-3 mb-4">
              <Pressable onPress={openAuthor} disabled={!openAuthor} hitSlop={6}
                accessibilityRole={openAuthor ? 'button' : undefined}
                accessibilityLabel={openAuthor ? translate('posts.openV0SProfile', { v0: String(commentItem.author.display_name) }) : undefined}>
                <Avatar uri={commentItem.author.avatar_url} displayName={commentItem.author.display_name} size="sm" />
              </Pressable>
              <View className="flex-1">
                <View className="rounded-2xl px-3 py-2" style={{ backgroundColor: colors.elevated }}>
                  <View className="flex-row items-center gap-1 mb-1">
                    <Pressable onPress={openAuthor} disabled={!openAuthor} hitSlop={6}
                      accessibilityRole={openAuthor ? 'button' : undefined}>
                      <Text className="font-semibold text-sm" style={{ color: colors.text }}>
                        {commentItem.author.display_name}
                      </Text>
                    </Pressable>
                    {commentItem.author.is_verified && (
                      <Ionicons name="checkmark-circle" size={12} color="#3B82F6" />
                    )}
                  </View>
                  <Text className="text-sm leading-5" style={{ color: colors.text }}>{commentItem.text}</Text>
                </View>
                <View className="flex-row items-center gap-4 mt-1 ml-3">
                  <Text className="text-xs" style={{ color: colors.textSecondary }}>{formatPostDate(commentItem.created_at)}</Text>
                </View>
              </View>
            </View>
            );
          })}
        </View>

        <View className="h-20" />
      </ScrollView>

      {/* Comment Input - Fixed at bottom */}
      {/* Android : la hauteur du clavier exclut la barre de navigation, deja
          couverte par la marge basse. */}
      <View
        className="absolute bottom-0 left-0 right-0 border-t px-4 py-3"
        style={[
          { backgroundColor: colors.background, borderColor: colors.border },
          Platform.OS === 'android' ? { bottom: androidKeyboardHeight, paddingBottom: insets.bottom + 12 } : null,
        ]}
      >
        {/* C6c X3. Commentaires fermés par l'auteur : la saisie disparaît, les
            commentaires déjà écrits restent lisibles au-dessus. Le refus réel
            vient du serveur (403 COMMENTS_DISABLED) ; ceci ne fait que le
            refléter, pour ne pas faire écrire un texte qui serait rejeté. */}
        {commentsEnabled ? (
          <View className="flex-row items-center gap-3">
            <Avatar uri={post.author.avatar_url} displayName={post.author.display_name} size="sm" />
            <View className="flex-1 rounded-full px-4 py-2.5 flex-row items-center" style={{ backgroundColor: colors.elevated }}>
              <TextInput
                value={comment}
                onChangeText={setComment}
                placeholder={translate('explore.detail.addComment')}
                placeholderTextColor={colors.textMuted}
                className="flex-1 text-sm"
                style={{ color: colors.text }}
              />
              {comment.length > 0 && (
                <TouchableOpacity onPress={handleComment}>
                  <Ionicons name="send" size={20} color={colors.primary} />
                </TouchableOpacity>
              )}
            </View>
          </View>
        ) : (
          <View className="min-h-12 items-center justify-center rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
            <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>
              {translate('posts.commentsAreDisabled')}
            </Text>
          </View>
        )}
      </View>

      <OwnPostActionsSheet
        visible={menuOpen}
        state={{
          pinned: post.pinned,
          commentsEnabled: post.comments_enabled,
          hasMedia: (post.media?.length ?? 0) > 0,
          archived: post.status === 'ARCHIVED',
        }}
        onClose={() => setMenuOpen(false)}
        onAction={handleMenuAction}
      />

      <CaptionEditSheet ref={captionSheetRef} onSave={handleSaveCaption} />

      <ConfirmDeleteSheet ref={confirmDeleteSheetRef} onConfirm={handleConfirmDelete} />
    </View>
  );
}
