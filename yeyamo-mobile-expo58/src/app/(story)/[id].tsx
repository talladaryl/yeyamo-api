import { formatTimeAgo } from '@/features/language/format';
import { useTypedT, useAppLanguage } from '@/features/language/useT';
import { memo, useCallback, useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Alert, Dimensions, Platform, Pressable, ScrollView, StatusBar, StyleSheet, Text, TouchableOpacity, View, type TextStyle } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { openDetail } from '@/features/navigation/modal-stack';
import { Feather, Ionicons } from '@expo/vector-icons';
import { VideoView, useVideoPlayer } from 'expo-video';
import { LinearGradient } from 'expo-linear-gradient';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { AndroidLightSystemBars } from '@/components/navigation/AndroidLightSystemBars';
import { MediaImage } from '@/components/media/MediaImage';
import { useSharedPost } from '@/features/post/usePost';
import { Avatar } from '@/components/ui/Avatar';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { StoryViewersSheet } from '@/components/story/StoryViewersSheet';
import { StoryActionsSheet } from '@/components/story/StoryActionsSheet';
import { themeColors } from '@/constants/theme';
import { FeedReportSheet } from '@/components/feed/FeedReportSheet';
import { socialApi } from '@/features/social/social.api';
import { isProfileUuid } from '@/utils/profile-route';
import { getUserMessage } from '@/services/api/errors';
import { useAuthStore } from '@/features/auth/auth.store';
import { useDeleteStory, useMarkStoryViewed, useStories, useStoryDetail, STORIES_QUERY_KEY } from '@/features/story/useStory';
import { useQueryClient } from '@tanstack/react-query';
import type { Story, StoryCaptionFont, StoryCaptionStyle } from '@/features/story/types';
import { traceStoryRuntime } from '@/features/social/social.runtime-trace';
import { useExclusiveVideoPlayback } from '@/features/media/usePlayback';
import { usePlaybackGate } from '@/features/media/usePlaybackGate';

const { width, height } = Dimensions.get('window');

/**
 * La video d'une story.
 *
 * <p>CP 1.2. La lecture passe par le controleur : elle s'arrete donc aussi quand
 * l'ecran perd le focus -- un profil ouvert depuis la story, par exemple -- ou
 * quand l'application passe en arriere-plan. Avant, seules les feuilles de la
 * visionneuse mettaient en pause, et le son continuait par-dessus l'ecran
 * suivant.</p>
 */
const StoryVideo = memo(function StoryVideo({ storyId, uri, thumbnailUrl, paused }: { storyId: string; uri: string; thumbnailUrl?: string | null; paused: boolean }) {
  const translate = useTypedT();
  const player = useVideoPlayer(uri, (instance) => {
    instance.loop = false;
  });
  useExclusiveVideoPlayback(`story:${storyId}`, player, !paused);

  /** CP 1.3. Vrai jusqu'a la premiere image : la vignette tient l'affiche. */
  const [posterVisible, setPosterVisible] = useState(true);
  useEffect(() => { setPosterVisible(true); }, [uri]);
  useEffect(() => {
    const subscription = player.addListener('statusChange', (payload) => {
      if (payload.status === 'readyToPlay' || payload.status === 'error') setPosterVisible(false);
    });
    return () => subscription.remove();
  }, [player]);

  return (
    <View style={{ width, height }}>
      <VideoView player={player} style={{ width, height }} contentFit="contain" nativeControls={false} />
      {posterVisible && thumbnailUrl ? (
        <MediaImage
          mediaId={`${storyId}-poster`}
          uri={thumbnailUrl}
          kind="content"
          style={[StoryStyles.poster, { width, height }]}
          contentFit="contain"
          accessibilityLabel={translate('stories.storyImage')}
        />
      ) : null}
    </View>
  );
});

const StoryStyles = StyleSheet.create({ poster: { position: 'absolute', left: 0, top: 0 } });

const DEFAULT_CAPTION_STYLE: StoryCaptionStyle = {
  font_family: 'SYSTEM', bold: false, italic: false, underline: false, strikethrough: false,
};

function captionFontFamily(font: StoryCaptionFont): string | undefined {
  if (font === 'SERIF') return Platform.select({ ios: 'Georgia', android: 'serif', default: 'serif' });
  if (font === 'MONOSPACE') return Platform.select({ ios: 'Courier', android: 'monospace', default: 'monospace' });
  if (font === 'SANS_SERIF') return Platform.select({ ios: 'Helvetica Neue', android: 'sans-serif', default: 'sans-serif' });
  if (font === 'CONDENSED') return Platform.select({ ios: 'Avenir Next Condensed', android: 'sans-serif-condensed', default: 'sans-serif' });
  return undefined;
}

function captionTextStyle(style: StoryCaptionStyle | undefined): TextStyle {
  const resolved = style ?? DEFAULT_CAPTION_STYLE;
  const textDecorationLine = resolved.underline && resolved.strikethrough
    ? 'underline line-through'
    : resolved.underline ? 'underline' : resolved.strikethrough ? 'line-through' : 'none';
  return {
    fontFamily: captionFontFamily(resolved.font_family),
    fontWeight: resolved.bold ? '700' : '400',
    fontStyle: resolved.italic ? 'italic' : 'normal',
    textDecorationLine,
  };
}

/**
 * La hauteur reservee au bouton « Vues », gap compris (G3 R52).
 *
 * <p>44 points de cible touchable plus 12 d'ecart : la legende commence
 * au-dessus, elle ne le recouvre plus.</p>
 */
const VIEWS_BUTTON_CLEARANCE = 56;

function StoryCaption({ story, bottomInset, onExpandedChange }: { story: Story; bottomInset: number; onExpandedChange: (expanded: boolean) => void }) {
  const translate = useTypedT();
  const [expanded, setExpanded] = useState(false);
  const expandable = (story.text?.length ?? 0) > 120;

  useEffect(() => {
    setExpanded(false);
    onExpandedChange(false);
  }, [onExpandedChange, story.id]);

  if (!story.text) return null;
  const toggle = () => {
    const next = !expanded;
    setExpanded(next);
    onExpandedChange(next);
  };
  return (
    <View className="absolute left-4 right-4 rounded-2xl bg-black/60 px-4 py-3" style={{ bottom: bottomInset + 16 }}>
      <ScrollView style={{ maxHeight: expanded ? height * 0.38 : 92 }} scrollEnabled={expanded} showsVerticalScrollIndicator={false}>
        <Text numberOfLines={expanded ? undefined : 3} className="text-center text-lg leading-6 text-white" style={captionTextStyle(story.caption_style)}>{story.text}</Text>
      </ScrollView>
      {expandable ? <TouchableOpacity onPress={toggle} className="mt-2 self-center justify-center px-4" style={{ minHeight: 44 }} hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }} accessibilityRole="button" accessibilityState={{ expanded }}><Text className="text-sm font-bold text-white">{expanded ? translate('stories.showLess') : translate('stories.showMore')}</Text></TouchableOpacity> : null}
    </View>
  );
}



function storyDurationMs(story: Story) {
  const preferred = story.media.type === 'video' && story.media.duration_seconds
    ? story.media.duration_seconds
    : story.duration_seconds;
  return Math.min(60, Math.max(5, preferred || 5)) * 1000;
}

export default function StoryViewerScreen() {
  const language = useAppLanguage();
  const translate = useTypedT();
  const { id, storyIds } = useLocalSearchParams<{ id: string; storyIds?: string }>();
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { data: stories = [] } = useStories();
  const detail = useStoryDetail(id);
  const { mutate: markViewed } = useMarkStoryViewed();
  const deleteStory = useDeleteStory();
  const queryClient = useQueryClient();
  const [index, setIndex] = useState(0);
  const [isPaused, setIsPaused] = useState(false);
  const [progress, setProgress] = useState(0);
  const [viewersOpen, setViewersOpen] = useState(false);
  /** C6b-2 S1. Menu « ⋯ » ouvert : la story est en pause, minuterie et video. */
  const [menuOpen, setMenuOpen] = useState(false);
  const [reportOpen, setReportOpen] = useState(false);
  const [actionBusy, setActionBusy] = useState(false);
  const viewerAuthUserId = useAuthStore((state) => state.user?.id);
  /**
   * CP 1.2. Focus de l'ecran et premier plan de l'application.
   *
   * <p>La visionneuse reste MONTEE sous l'ecran qu'on ouvre depuis elle : sans
   * cette garde, la minuterie continuait de faire defiler les stories et la
   * video continuait de rendre son son.</p>
   */
  const { active: screenActive } = usePlaybackGate();

  const requestedIds = useMemo(() => (storyIds ? storyIds.split(',').filter(Boolean) : [id]).map(String), [id, storyIds]);
  const sequence = useMemo(() => {
    const byId = new Map(stories.map((story) => [String(story.id), story]));
    const resolved = requestedIds.map((storyId) => byId.get(storyId)).filter((story): story is Story => Boolean(story));
    return resolved.length ? resolved : detail.data ? [detail.data] : [];
  }, [detail.data, requestedIds, stories]);
  const sequenceKey = sequence.map((story) => String(story.id)).join(',');
  const currentStory = sequence[index];
  const currentStoryId = currentStory?.id;
  const currentStoryViewed = currentStory?.viewed;
  /*
   * C6c P4. La publication partagée par cette story, si elle est encore lisible.
   * Une publication supprimée ou archivée répond 404 : la story reste visible,
   * sans étiquette. C'est la lecture qui tranche, jamais le seul champ.
   */
  const sharedPostId = currentStory?.shared_post_id ?? null;
  const sharedPost = useSharedPost(sharedPostId);
  const duration = currentStory ? storyDurationMs(currentStory) : 5_000;
  // Sa propre story : l'oeil et la liste des vues n'existent que la. Les deux
  // identifiants doivent etre presents -- deux valeurs absentes ne font pas
  // une egalite.
  const isOwnStory = Boolean(viewerAuthUserId) && Boolean(currentStory?.author_auth_user_id)
    && String(currentStory?.author_auth_user_id) === String(viewerAuthUserId);

  useEffect(() => {
    const selectedIndex = sequence.findIndex((story) => String(story.id) === String(id));
    if (selectedIndex >= 0) setIndex(selectedIndex);
  }, [id, sequence, sequenceKey]);

  useEffect(() => {
    setProgress(0);
    setIsPaused(false);
    setViewersOpen(false);
    setMenuOpen(false);
    setReportOpen(false);
    if (currentStoryId && !currentStoryViewed) {
      traceStoryRuntime('STORY_VIEWER_OPEN', { flow: 'story-viewer', storyId: String(currentStoryId) });
      markViewed(currentStoryId, {
        onSuccess: () => traceStoryRuntime('STORY_VIEWER_RESULT', { flow: 'story-viewer', storyId: String(currentStoryId), receivedState: 'viewed' }),
      });
    }
  }, [currentStoryId, currentStoryViewed, markViewed]);

  // A state updater must stay pure: React may call it more than once per
  // commit, so navigating from inside it is a side effect in the wrong place.
  // The next index is computed from `index` in scope and navigation happens
  // directly in the handler.
  const goPrevious = useCallback(() => {
    if (index > 0) {
      setIndex(index - 1);
      return;
    }
    router.back();
  }, [index, router]);

  const goNext = useCallback(() => {
    if (index < sequence.length - 1) {
      setIndex(index + 1);
      return;
    }
    router.back();
  }, [index, router, sequence.length]);

  useEffect(() => {
    if (!currentStoryId || !screenActive || isPaused || viewersOpen || menuOpen || reportOpen) return;
    const startedAt = Date.now() - progress * duration;
    const timer = setInterval(() => {
      const next = Math.min(1, (Date.now() - startedAt) / duration);
      setProgress(next);
      if (next >= 1) goNext();
    }, 50);
    return () => clearInterval(timer);
  }, [currentStoryId, duration, goNext, isPaused, progress, screenActive, viewersOpen, menuOpen, reportOpen]);

  /**
   * C6b-2 S1. Supprimer SA story.
   *
   * <p>Le serveur verifie la propriete (403) et l'existence (404) ; le cache est
   * mis a jour par `useDeleteStory`, donc l'anneau et la grille du profil
   * perdent la story sans rechargement. On passe ensuite a la suivante du meme
   * auteur, et s'il n'y en a plus, on ferme.</p>
   */
  const confirmDelete = useCallback(() => {
    if (!currentStoryId) return;
    Alert.alert(translate('stories.deleteThisStory'), undefined, [
      { text: translate('common.cancel'), style: 'cancel' },
      {
        text: translate('common.delete'),
        style: 'destructive',
        onPress: () => {
          setActionBusy(true);
          deleteStory.mutate(currentStoryId, {
            onSuccess: () => {
              setActionBusy(false);
              setMenuOpen(false);
              const remaining = sequence.filter((story) => String(story.id) !== String(currentStoryId));
              if (remaining.length === 0) { router.back(); return; }
              setIndex((current) => Math.min(current, remaining.length - 1));
              setProgress(0);
            },
            onError: (error: unknown) => {
              setActionBusy(false);
              setMenuOpen(false);
              Alert.alert(translate('chat.couldntDelete'), getUserMessage(error));
            },
          });
        },
      },
    ]);
  }, [translate, currentStoryId, deleteStory, router, sequence]);

  /**
   * C6b-2 S3. La sourdine EXISTANTE de user-service (`PUT /users/social/{id}/mute`).
   *
   * <p>Elle masque deja les publications de la personne dans le fil
   * (feed-service). L'anneau de stories la respecte desormais aussi, cote
   * mobile : `useStories` ecarte les auteurs mis en sourdine.</p>
   */
  const muteAuthor = useCallback(() => {
    const profileId = currentStory?.author?.id;
    if (!isProfileUuid(profileId)) { setMenuOpen(false); return; }
    setActionBusy(true);
    void socialApi.muteUser(profileId)
      .then(async () => {
        await queryClient.invalidateQueries({ queryKey: ['social'], exact: false });
        await queryClient.invalidateQueries({ queryKey: STORIES_QUERY_KEY, exact: false });
        setActionBusy(false);
        setMenuOpen(false);
        router.back();
      })
      .catch((error: unknown) => {
        setActionBusy(false);
        setMenuOpen(false);
        Alert.alert(translate('stories.couldntMute'), getUserMessage(error));
      });
  }, [translate, currentStory?.author?.id, queryClient, router]);

  if (detail.isLoading && !currentStory) {
    return <View className="flex-1 items-center justify-center bg-black"><StatusBar hidden /><AndroidLightSystemBars /><ActivityIndicator color="#FFFFFF" /></View>;
  }

  if (!currentStory) {
    return (
      <View className="flex-1 items-center justify-center bg-black px-8">
        <StatusBar hidden /><AndroidLightSystemBars />
        <Text className="text-center text-base text-white">{translate('stories.thisStoryIsNoLongerAvailable')}</Text>
        <TouchableOpacity onPress={() => router.back()} className="mt-5 rounded-full bg-white px-5 py-3" accessibilityRole="button">
          <Text className="font-bold text-black">{translate('common.back')}</Text>
        </TouchableOpacity>
      </View>
    );
  }

  return (
    <View className="flex-1 bg-black">
      <StatusBar hidden /><AndroidLightSystemBars />
      {currentStory.media.type === 'video'
        ? <StoryVideo storyId={String(currentStory.id)} uri={currentStory.media.url} thumbnailUrl={currentStory.media.thumbnail_url} paused={!screenActive || isPaused || viewersOpen || menuOpen || reportOpen} />
        : <MediaImage
            mediaId={String(currentStory.media.id)}
            uri={currentStory.media.url}
            fallbackUri={currentStory.media.thumbnail_url}
            kind="content"
            placeholderUri={currentStory.media.thumbnail_url}
            style={{ width, height }}
            contentFit="contain"
            accessibilityLabel={translate('stories.storyImage')}
          />}

      <LinearGradient colors={['rgba(0,0,0,0.65)', 'transparent']} style={{ position: 'absolute', top: 0, left: 0, right: 0, height: 170 }} pointerEvents="none" />
      <LinearGradient colors={['transparent', 'rgba(0,0,0,0.5)']} style={{ position: 'absolute', bottom: 0, left: 0, right: 0, height: 230 }} pointerEvents="none" />

      <View className="absolute inset-0 flex-row">
        <Pressable className="flex-1" onPress={goPrevious} onPressIn={() => setIsPaused(true)} onPressOut={() => setIsPaused(false)} accessibilityLabel={translate('stories.previousStory')} />
        <Pressable className="flex-1" onPress={goNext} onPressIn={() => setIsPaused(true)} onPressOut={() => setIsPaused(false)} accessibilityLabel={translate('stories.nextStory')} />
      </View>

      <View className="absolute left-4 right-4 top-12 flex-row gap-1.5" pointerEvents="none">
        {sequence.map((story, storyIndex) => {
          const segmentProgress = storyIndex < index ? 1 : storyIndex === index ? progress : 0;
          return <View key={String(story.id)} className="h-0.5 flex-1 overflow-hidden rounded-full bg-white/30"><View className="h-full rounded-full bg-white" style={{ width: `${segmentProgress * 100}%` }} /></View>;
        })}
      </View>

      <View className="absolute left-4 right-4 top-16 flex-row items-center justify-between">
        <View className="flex-row items-center gap-3 flex-1">
          {/* C6b A2/S5. La photo de l'auteur est un CERCLE, pose par le style du
              composant partage : `className="rounded-full"` n'etait pas applique
              par `expo-image`. */}
          <View className="rounded-full border-2 border-white"><Avatar uri={currentStory.author.avatar_url} displayName={currentStory.author.display_name} size={36} /></View>
          <View className="flex-1">
            <View className="flex-row items-center gap-1">
              <Text className="text-base font-semibold text-white">{currentStory.author.display_name}</Text>
              {/* CP 3.1. Le badge dans l'en-tete de la story. */}
              {currentStory.author.certified ? <View className="ml-1"><CertifiedBadge size="sm" /></View> : null}
              {currentStory.author.is_verified ? <Ionicons name="checkmark-circle" size={14} color="#60A5FA" /> : null}
            </View>
            <Text className="text-xs text-white/80">{formatTimeAgo(currentStory.created_at, language)}</Text>
          </View>
        </View>
        <View className="flex-row items-center gap-2">
          {/*
            AP 2.7 c. La pastille porte 62 % d'opacite, et non plus 35 %.

            Le calcul, en entier. Une story peut etre une photo claire : au pire,
            du BLANC sous l'icone. A 35 %, le fond compose reste un gris clair
            (0,65 x 255), et une icone blanche dessus donne 2,4:1 -- tres au-dessous
            des 4,5:1 que `accessibility.ts:14` fixe. Il faut une luminance
            relative de 0,183 au plus, soit au moins 53,5 % de noir. Le jeton
            `themeColors.dark.overlay` en porte 62 % : la composition sur du blanc
            donne 5,8:1, et sur un fond deja sombre le contraste ne peut que
            monter. La couleur vient du theme, et plus d'une classe ecrite a la
            main.
          */}
          <TouchableOpacity onPress={() => setMenuOpen(true)} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: themeColors.dark.overlay }} accessibilityRole="button" accessibilityLabel={translate('stories.storyOptions')}>
            <Feather name="more-horizontal" size={22} color={themeColors.dark.text} />
          </TouchableOpacity>
          <TouchableOpacity onPress={() => router.back()} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: themeColors.dark.overlay }} accessibilityLabel={translate('stories.closeStory')}>
            <Ionicons name="close" size={25} color={themeColors.dark.text} />
          </TouchableOpacity>
        </View>
      </View>

      {isOwnStory ? (
        <TouchableOpacity
          onPress={() => setViewersOpen(true)}
          accessibilityRole="button"
          accessibilityLabel={translate('stories.seeWhoViewedThisStoryV0View', { v0: String(currentStory.views_count) })}
          className="absolute left-4 flex-row items-center gap-2 rounded-xl bg-black/45 px-4"
          /*
           * G3 R52. 44 points de haut : c'est la cible minimale, et le bouton en
           * faisait environ 32 (`py-2` autour d'une icone de 16). Le rayon reste
           * a 12 au moins, comme la charte le demande.
           */
          style={{ bottom: insets.bottom + 16, minHeight: 44 }}
          hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
        >
          <Feather name="eye" size={16} color="#FFFFFF" />
          <Text className="text-sm font-semibold text-white">{currentStory.views_count}</Text>
        </TouchableOpacity>
      ) : null}

      {sharedPostId && sharedPost.data ? (
        <TouchableOpacity
          onPress={() => openDetail(`/(post)/${sharedPostId}` as never)}
          accessibilityRole="button"
          accessibilityLabel={translate('stories.viewSharedPost')}
          className="absolute right-4 flex-row items-center gap-2 rounded-xl bg-black/45 px-3 py-2"
          style={{ bottom: insets.bottom + 16 }}
        >
          <Feather name="image" size={16} color="#FFFFFF" />
          <Text className="text-sm font-semibold text-white">{translate('stories.viewPost')}</Text>
        </TouchableOpacity>
      ) : null}

      {/*
        G3 R52. La legende commence AU-DESSUS du bouton « Vues ».
 
        <p>Les deux etaient poses au meme `bottom` -- `insets.bottom + 16` --, et
        la legende s'etend sur toute la largeur (`left-4 right-4`) : elle
        recouvrait donc entierement le bouton, qui n'existe que sur sa propre
        story. On ne pouvait plus l'atteindre des qu'une story portait un
        texte.</p>
      */}
      <StoryCaption
        story={currentStory}
        bottomInset={insets.bottom + (isOwnStory ? VIEWS_BUTTON_CLEARANCE : 0)}
        onExpandedChange={setIsPaused}
      />

      <StoryViewersSheet
        visible={viewersOpen}
        storyId={isOwnStory ? currentStoryId : undefined}
        onClose={() => setViewersOpen(false)}
      />

      <StoryActionsSheet
        visible={menuOpen}
        isOwnStory={isOwnStory}
        authorName={currentStory.author.display_name}
        busy={actionBusy}
        onClose={() => setMenuOpen(false)}
        onDelete={confirmDelete}
        onMute={muteAuthor}
        onReport={() => { setMenuOpen(false); setReportOpen(true); }}
      />

      {/* C6b-2 S4. La feuille de signalement du fil, avec une cible STORY : meme
          endpoint, memes motifs, aucun second systeme. */}
      <FeedReportSheet
        visible={reportOpen}
        target={currentStoryId ? { type: 'STORY', id: String(currentStoryId), heading: translate('stories.reportThisStory') } : null}
        onClose={() => setReportOpen(false)}
      />
    </View>
  );
}
