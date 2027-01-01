import { forwardRef, useCallback, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Keyboard, Platform, Text, TouchableOpacity, View } from 'react-native';
import {
  BottomSheetBackdrop,
  BottomSheetFlatList,
  BottomSheetFooter,
  BottomSheetModal,
  type BottomSheetBackdropProps,
  type BottomSheetFooterProps,
} from '@gorhom/bottom-sheet';
import Animated, { useAnimatedStyle } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useQueryClient } from '@tanstack/react-query';
import { CommentItem } from '@/components/comments/CommentItem';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useRouter } from 'expo-router';
import { useAuthStore } from '@/features/auth/auth.store';
import { useCurrentViewerContentIdentity } from '@/features/social/useSocial';
import { commentAuthorDestination } from '@/features/comments/comment-navigation';
import { profileHref } from '@/utils/profile-route';
import type { Comment } from '@/features/comments/types';
import { commentCountLabel, visibleCommentCount } from '@/features/comments/comment-count';
import { feedApi } from '@/features/feed/feed.api';
import { incrementFeedCommentCount } from '@/features/feed/useFeed';
import { usePostDetail } from '@/features/post/usePost';
import { traceInteractionRuntime } from '@/features/social/social.runtime-trace';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAndroidKeyboardHeight } from '@/hooks/useAndroidKeyboardHeight';
import { getUserMessage } from '@/services/api/errors';
import { useAppLanguage, useT } from '@/features/language/useT';
import { SheetTextInput, sheetKeyboardProps, useSheetKeyboardHeight } from './sheetKeyboard';

/** `CommentRequest` in interaction-service: `@NotBlank @Size(max=2000)`. */
export const COMMENT_BODY_LIMIT = 2000;
/** The counter appears from 80 % of the server limit. */
const COUNTER_THRESHOLD = Math.round(COMMENT_BODY_LIMIT * 0.8);
const SNAP_POINTS = ['60%'];
const SHEET_RADIUS = 16;
const INPUT_MAX_LINES = 4;
const INPUT_LINE_HEIGHT = 20;
/** Height reserved under the list so the last comment clears the composer. */
const COMPOSER_RESERVED_HEIGHT = 96;

type CommentReaction = Pick<Comment, 'likes_count' | 'is_liked'>;

export interface CommentsSheetHandle {
  present: (postId: string) => void;
  dismiss: () => void;
}

/**
 * Comments at 60 % of the screen.
 *
 * <p>Android: the library moves the sheet above the keyboard and back, see
 * `sheetKeyboard.ts`. Everything below describes iOS, where the top edge does
 * not move when the keyboard opens.</p>
 *
 * <p>The composer is a plain `react-native` TextInput, never
 * `BottomSheetTextInput`. That is the whole mechanism: `@gorhom/bottom-sheet`
 * 5.2.14 switches its keyboard state to `SHOWN` only once
 * `animatedKeyboardState.target` is set, and the only code that ever sets it is
 * `BottomSheetTextInput.handleOnFocus`
 * (`node_modules/@gorhom/bottom-sheet/src/components/bottomSheetTextInput/BottomSheetTextInput.tsx:32-43`).
 * With a plain input, `useAnimatedKeyboard.handleKeyboardEvent` caches the show
 * event and returns early
 * (`node_modules/@gorhom/bottom-sheet/src/hooks/useAnimatedKeyboard.ts:66-74`),
 * so the three repositioning branches of `BottomSheet.tsx:822-858` — all gated
 * on `KEYBOARD_STATUS.SHOWN` — never run and the sheet keeps its detent.</p>
 *
 * <p>The composer is therefore lifted by this component itself, from the
 * keyboard height reported by Reanimated's `useAnimatedKeyboard()`.</p>
 */
export const CommentsSheet = forwardRef<CommentsSheetHandle, { onDismiss?: () => void }>(
  function CommentsSheet({ onDismiss }, ref) {
    const sheetRef = useRef<BottomSheetModal>(null);
    const [postId, setPostId] = useState<string | null>(null);

    useImperativeHandle(ref, () => ({
      present: (nextPostId: string) => {
        setPostId(nextPostId);
        sheetRef.current?.present();
      },
      dismiss: () => sheetRef.current?.dismiss(),
    }), []);

    return (
      <CommentsSheetBody
        sheetRef={sheetRef}
        postId={postId}
        onDismiss={() => {
          setPostId(null);
          onDismiss?.();
        }}
      />
    );
  },
);

function CommentsSheetBody({
  sheetRef,
  postId,
  onDismiss,
}: {
  sheetRef: React.RefObject<BottomSheetModal | null>;
  postId: string | null;
  onDismiss: () => void;
}) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  const keyboardHeight = useSheetKeyboardHeight();
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const router = useRouter();
  // C6b C1. La meme identite que le fil : l'identifiant d'authentification ne
  // suffit pas, un commentaire porte l'identifiant de PROFIL de son auteur.
  const { data: viewerIdentity } = useCurrentViewerContentIdentity();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);

  const keyboardVisibleRef = useRef(false);
  const listRef = useRef<React.ElementRef<typeof BottomSheetFlatList> | null>(null);
  const [localComments, setLocalComments] = useState<Comment[]>([]);
  const [replyingTo, setReplyingTo] = useState<Comment | null>(null);
  const [reactionOverrides, setReactionOverrides] = useState<Record<string, CommentReaction>>({});

  const { data: post, isLoading, isError, refetch } = usePostDetail(postId ?? '');

  useEffect(() => {
    if (!postId) return;
    setLocalComments([]);
    setReplyingTo(null);
    setReactionOverrides({});
    traceInteractionRuntime('COMMENT_OPEN', { flow: 'comment', postId, viewerId: user?.id ?? null, presentation: 'sheet' });
  }, [postId, user?.id]);

  // Same shape as the previous CommentsThread: the server list of
  // GET /interactions/posts/{id}/comments?limit=50 — there is no pagination to
  // preserve — plus the comments just sent, which the refetch then absorbs.
  const comments = useMemo<Comment[]>(() => {
    const serverComments = (post?.comments ?? []).map((item) => ({
      id: item.id,
      post_id: postId ?? '',
      user: item.author,
      content: item.text,
      likes_count: reactionOverrides[String(item.id)]?.likes_count ?? item.likes_count,
      replies_count: 0,
      is_liked: reactionOverrides[String(item.id)]?.is_liked ?? item.is_liked,
      parent_id: item.parent_id ?? null,
      created_at: item.created_at,
    }));
    const serverIds = new Set(serverComments.map((comment) => String(comment.id)));
    return [...serverComments, ...localComments.filter((comment) => !serverIds.has(String(comment.id)))];
  }, [localComments, post?.comments, postId, reactionOverrides]);

  const roots = useMemo(() => comments.filter((comment) => !comment.parent_id), [comments]);
  const repliesByParent = useMemo(() => comments.reduce<Record<string, Comment[]>>((result, comment) => {
    if (comment.parent_id) (result[String(comment.parent_id)] ??= []).push(comment);
    return result;
  }, {}), [comments]);

  const toggleCommentLike = useCallback(async (comment: Comment) => {
    try {
      traceInteractionRuntime('COMMENT_LIKE_REQUEST', { flow: 'comment', postId, commentId: String(comment.id), beforeLiked: comment.is_liked });
      const response = comment.is_liked
        ? await feedApi.unlikeComment(comment.id)
        : await feedApi.likeComment(comment.id);
      setReactionOverrides((current) => ({ ...current, [String(comment.id)]: { likes_count: response.likeCount, is_liked: response.liked } }));
    } catch {
      // A failed reaction keeps the server value; nothing to roll back.
    }
  }, [postId]);

  const handleSubmitted = useCallback(async (created: Comment) => {
    setLocalComments((current) => [...current, created]);
    setReplyingTo(null);
    if (postId) incrementFeedCommentCount(queryClient, postId, 1);
    // The newest comment belongs at the top of the thread.
    listRef.current?.scrollToOffset({ offset: 0, animated: true });
    await refetch();
  }, [postId, queryClient, refetch]);

  /**
   * C6b C1. L'appui sur l'auteur d'un commentaire ouvre son profil.
   *
   * <p>La feuille est fermee AVANT de naviguer : une feuille modale laissee
   * ouverte recouvre l'ecran d'arrivee. Un auteur non resolu -- compte supprime,
   * identifiant qui n'est pas un profil -- ne rend aucun gestionnaire, donc
   * rien n'est cliquable et rien ne peut planter.</p>
   */
  const authorPressHandler = useCallback((comment: Comment) => {
    const navigation = commentAuthorDestination(
      { authUserId: user?.id == null ? null : String(user.id), profileId: viewerIdentity?.profileId ?? null },
      comment,
    );
    if (navigation.destination === 'UNRESOLVED_AUTHOR') return undefined;
    return () => {
      sheetRef.current?.dismiss();
      if (navigation.destination === 'OWN_PROFILE_TAB') {
        router.push('/(tabs)/profile');
        return;
      }
      router.push(profileHref({ id: navigation.profileId, username: String(navigation.profileId ?? '') }));
    };
  }, [router, sheetRef, user?.id, viewerIdentity?.profileId]);

  const renderBackdrop = useCallback((props: BottomSheetBackdropProps) => (
    <BottomSheetBackdrop {...props} appearsOnIndex={0} disappearsOnIndex={-1} pressBehavior="close" opacity={0.4} />
  ), []);

  /**
   * Two-stage close. `enableBlurKeyboardOnGesture` cannot do it here: it is
   * gated on `KEYBOARD_STATUS.SHOWN`
   * (`useGestureEventsHandlersDefault.tsx:73-75`), which a plain TextInput
   * never produces. So the first pan-down that would close the sheet dismisses
   * the keyboard and snaps back instead; the next one closes.
   */
  const handleAnimate = useCallback((_from: number, to: number) => {
    if (to === -1 && keyboardVisibleRef.current) {
      Keyboard.dismiss();
      keyboardVisibleRef.current = false;
      sheetRef.current?.snapToIndex(0);
    }
  }, [sheetRef]);

  const footerComponent = useCallback((props: BottomSheetFooterProps) => (
    <BottomSheetFooter {...props} bottomInset={0}>
      {postId ? (
        <CommentComposer
          postId={postId}
          // C6c X3. L'auteur a fermé les commentaires : la saisie est remplacée
          // par une phrase, les commentaires déjà écrits restent lisibles. Le
          // refus réel vient du serveur (403 COMMENTS_DISABLED).
          commentsEnabled={post?.comments_enabled !== false}
          isDemo={isDemo}
          viewer={user}
          replyingTo={replyingTo}
          onCancelReply={() => setReplyingTo(null)}
          keyboardHeight={keyboardHeight}
          bottomSafeInset={insets.bottom}
          onKeyboardVisibilityChange={(visible) => { keyboardVisibleRef.current = visible; }}
          onSubmitted={handleSubmitted}
        />
      ) : null}
    </BottomSheetFooter>
  ), [handleSubmitted, insets.bottom, isDemo, keyboardHeight, post?.comments_enabled, postId, replyingTo, user]);

  // The footer is absolutely positioned and lifted with the keyboard, so the
  // list reserves both heights to keep the last comment reachable.
  const listFooterStyle = useAnimatedStyle(() => ({
    height: COMPOSER_RESERVED_HEIGHT + Math.max(0, keyboardHeight.get() - insets.bottom),
  }));

  // C6b-2 X2. Le compteur suit la DEFINITION unique : tous les commentaires
  // visibles, reponses comprises -- exactement ce que la liste affiche. Il
  // comptait `roots.length`, donc une publication d'un commentaire et quatre
  // reponses annoncait « 1 commentaire » au-dessus d'une liste de cinq.
  const count = visibleCommentCount(comments);

  return (
    <BottomSheetModal
      ref={sheetRef}
      snapPoints={SNAP_POINTS}
      enableDynamicSizing={false}
      enablePanDownToClose
      // Android: it would close the keyboard as soon as the list is scrolled.
      enableBlurKeyboardOnGesture={Platform.OS !== 'android'}
      {...sheetKeyboardProps(insets.top)}
      onAnimate={handleAnimate}
      onDismiss={onDismiss}
      backdropComponent={renderBackdrop}
      handleIndicatorStyle={{ backgroundColor: colors.textMuted }}
      backgroundStyle={{ backgroundColor: colors.surfaceElevated, borderTopLeftRadius: SHEET_RADIUS, borderTopRightRadius: SHEET_RADIUS }}
      footerComponent={footerComponent}
    >
      <View className="flex-1">
        <View className="flex-row items-center border-b px-3 py-2" style={{ borderColor: colors.border }}>
          <View className="w-11" />
          <Text className="flex-1 text-center text-[16px] font-extrabold" style={{ color: colors.text }}>
            {commentCountLabel(count, language)}
          </Text>
          <TouchableOpacity onPress={() => sheetRef.current?.dismiss()} className="h-11 w-11 items-center justify-center" accessibilityRole="button" accessibilityLabel={t('comments.close')}>
            <Icon library="feather" name="x" size={22} color={colors.text} />
          </TouchableOpacity>
        </View>

        {isLoading ? (
          <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View>
        ) : isError ? (
          <View className="flex-1 items-center justify-center px-8">
            <Text className="text-center" style={{ color: colors.textSecondary }}>{t('comments.couldntLoadComments')}</Text>
            <TouchableOpacity onPress={() => void refetch()} className="mt-4"><Text className="font-bold" style={{ color: colors.primary }}>{t('common.retry')}</Text></TouchableOpacity>
          </View>
        ) : (
          <BottomSheetFlatList
            ref={listRef}
            data={roots}
            keyExtractor={(item: Comment) => String(item.id)}
            renderItem={({ item }: { item: Comment }) => (
              <View>
                <CommentItem comment={item} onPressAuthor={authorPressHandler(item)} onReply={() => setReplyingTo(item)} onLike={() => void toggleCommentLike(item)} />
                {(repliesByParent[String(item.id)] ?? []).map((reply) => (
                  <View key={String(reply.id)} className="ml-7 border-l" style={{ borderColor: colors.borderSoft }}>
                    <CommentItem comment={reply} onPressAuthor={authorPressHandler(reply)} onReply={() => setReplyingTo(item)} onLike={() => void toggleCommentLike(reply)} />
                  </View>
                ))}
              </View>
            )}
            ItemSeparatorComponent={() => <View className="mx-4 h-px" style={{ backgroundColor: colors.borderSoft }} />}
            // Tapping a comment action must not steal the keyboard, and
            // scrolling the list must never dismiss it.
            keyboardShouldPersistTaps="handled"
            keyboardDismissMode="none"
            contentContainerStyle={{ flexGrow: roots.length === 0 ? 1 : undefined }}
            ListFooterComponent={<Animated.View style={listFooterStyle} />}
            ListEmptyComponent={(
              <View className="flex-1 items-center justify-center px-6">
                <Text className="text-center" style={{ color: colors.textSecondary }}>{t('feed.noCommentsYetBeTheFirst')}</Text>
              </View>
            )}
          />
        )}
      </View>
    </BottomSheetModal>
  );
}

function CommentComposer({
  postId,
  commentsEnabled = true,
  isDemo,
  viewer,
  replyingTo,
  onCancelReply,
  keyboardHeight,
  bottomSafeInset,
  onKeyboardVisibilityChange,
  onSubmitted,
}: {
  postId: string;
  /** Faux quand l'auteur a fermé les commentaires (C6c X3). */
  commentsEnabled?: boolean;
  isDemo: boolean;
  viewer: ReturnType<typeof useAuth>['user'];
  replyingTo: Comment | null;
  onCancelReply: () => void;
  keyboardHeight: { get: () => number };
  bottomSafeInset: number;
  onKeyboardVisibilityChange: (visible: boolean) => void;
  onSubmitted: (created: Comment) => void | Promise<void>;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const [text, setText] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const androidKeyboardOpen = useAndroidKeyboardHeight() > 0;

  // On iOS the sheet itself never moves, so the composer lifts by exactly the part of
  // the keyboard that the bottom safe inset does not already cover.
  const lift = useAnimatedStyle(() => ({
    transform: [{ translateY: -Math.max(0, keyboardHeight.get() - bottomSafeInset) }],
  }));

  const submit = async () => {
    const body = text.trim();
    if (!body || isSubmitting) return;
    setIsSubmitting(true);
    setError(null);
    try {
      const created: Comment = isDemo && viewer
        ? {
            id: `demo-comment-${Date.now()}`,
            post_id: postId,
            user: viewer,
            content: body,
            likes_count: 0,
            replies_count: 0,
            is_liked: false,
            parent_id: replyingTo?.id ?? null,
            created_at: new Date().toISOString(),
          }
        : await feedApi.addComment(postId, body, replyingTo?.id ?? null).then((response) => ({
            id: response.id,
            post_id: postId,
            user: response.author,
            content: response.text,
            likes_count: response.likes_count,
            replies_count: 0,
            is_liked: response.is_liked,
            parent_id: response.parent_id ?? null,
            created_at: response.created_at,
          }));
      // Clear the text but never the focus: the keyboard stays open.
      setText('');
      await onSubmitted(created);
    } catch (requestError) {
      // The text is kept so nothing typed is lost.
      setError(getUserMessage(requestError));
    } finally {
      setIsSubmitting(false);
    }
  };

  const canSend = text.trim().length > 0 && !isSubmitting;

  if (!commentsEnabled) {
    return (
      <Animated.View style={lift}>
        <View
          className="border-t px-3 py-4"
          style={{ backgroundColor: colors.surfaceElevated, borderColor: colors.borderSoft, paddingBottom: Math.max(bottomSafeInset, 12) }}
        >
          <View className="min-h-12 items-center justify-center rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
            <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>
              {t('posts.commentsAreDisabled')}
            </Text>
          </View>
        </View>
      </Animated.View>
    );
  }

  return (
    <Animated.View style={lift}>
      <View
        className="border-t px-3 pt-2"
        style={{ backgroundColor: colors.surfaceElevated, borderColor: colors.borderSoft, paddingBottom: androidKeyboardOpen ? 8 : Math.max(bottomSafeInset, 8) }}
      >
        {/* La feuille reste a son cran et la frappe en cours est conservee :
            fermer le clavier ferait redescendre le champ sous les yeux. */}
        {error ? <View className="mb-2"><InlineErrorBanner message={error} onDismiss={() => setError(null)} dismissKeyboardOnShow={false} /></View> : null}
        {replyingTo ? (
          <View className="mb-2 flex-row items-center justify-between rounded-xl px-3 py-2" style={{ backgroundColor: colors.elevated }}>
            <Text className="flex-1 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>
              {t('chat.replyingTo')} {replyingTo.user.display_name?.trim() || t('auth.user')}
            </Text>
            <TouchableOpacity onPress={onCancelReply} className="ml-2 h-8 w-8 items-center justify-center" accessibilityRole="button" accessibilityLabel={t('chat.cancelReply')}>
              <Icon library="feather" name="x" size={16} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>
        ) : null}
        <View className="flex-row items-end gap-2">
          <SheetTextInput
            value={text}
            onChangeText={(value) => setText(value.slice(0, COMMENT_BODY_LIMIT))}
            onFocus={() => onKeyboardVisibilityChange(true)}
            onBlur={() => onKeyboardVisibilityChange(false)}
            placeholder={t('comments.placeholder')}
            placeholderTextColor={colors.textMuted}
            multiline
            scrollEnabled
            className="flex-1 rounded-xl border px-3 py-2"
            style={{
              backgroundColor: colors.surface,
              borderColor: colors.border,
              color: colors.text,
              maxHeight: INPUT_MAX_LINES * INPUT_LINE_HEIGHT + 20,
              textAlignVertical: 'top',
            }}
          />
          <TouchableOpacity
            onPress={() => void submit()}
            disabled={!canSend}
            className="h-11 w-11 items-center justify-center rounded-xl"
            style={{ backgroundColor: canSend ? colors.primary : colors.elevated, opacity: canSend ? 1 : 0.6 }}
            accessibilityRole="button"
            accessibilityLabel={t('comments.send')}
          >
            {isSubmitting
              ? <ActivityIndicator size="small" color="#FFFFFF" />
              : <Icon library="feather" name="send" size={18} color={canSend ? '#FFFFFF' : colors.textMuted} />}
          </TouchableOpacity>
        </View>
        {text.length >= COUNTER_THRESHOLD ? (
          <Text className="mt-1 text-right text-xs" style={{ color: text.length >= COMMENT_BODY_LIMIT ? colors.primary : colors.textSecondary }}>
            {text.length} / {COMMENT_BODY_LIMIT}
          </Text>
        ) : null}
      </View>
    </Animated.View>
  );
}
