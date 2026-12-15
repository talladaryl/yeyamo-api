import { memo, useCallback, useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Dimensions, Platform, Pressable, ScrollView, StatusBar, Text, TouchableOpacity, View, type TextStyle } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { Feather, Ionicons } from '@expo/vector-icons';
import { VideoView, useVideoPlayer } from 'expo-video';
import { LinearGradient } from 'expo-linear-gradient';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { AndroidLightSystemBars } from '@/components/navigation/AndroidLightSystemBars';
import { MediaImage } from '@/components/media/MediaImage';
import { Avatar } from '@/components/ui/Avatar';
import { StoryViewersSheet } from '@/components/story/StoryViewersSheet';
import { useAuthStore } from '@/features/auth/auth.store';
import { useMarkStoryViewed, useStories, useStoryDetail } from '@/features/story/useStory';
import type { Story, StoryCaptionFont, StoryCaptionStyle } from '@/features/story/types';
import { traceStoryRuntime } from '@/features/social/social.runtime-trace';

const { width, height } = Dimensions.get('window');

const StoryVideo = memo(function StoryVideo({ uri, paused }: { uri: string; paused: boolean }) {
  const player = useVideoPlayer(uri, (instance) => {
    instance.loop = false;
  });

  useEffect(() => {
    if (paused) player.pause();
    else player.play();
  }, [paused, player]);

  return <VideoView player={player} style={{ width, height }} contentFit="cover" nativeControls={false} />;
});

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

function StoryCaption({ story, bottomInset, onExpandedChange }: { story: Story; bottomInset: number; onExpandedChange: (expanded: boolean) => void }) {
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
      {expandable ? <TouchableOpacity onPress={toggle} className="mt-2 self-center px-3 py-1" accessibilityRole="button" accessibilityState={{ expanded }}><Text className="text-sm font-bold text-white">{expanded ? 'Voir moins' : 'Voir plus'}</Text></TouchableOpacity> : null}
    </View>
  );
}

function formatCreatedAt(value: string) {
  const minutes = Math.max(0, Math.floor((Date.now() - new Date(value).getTime()) / 60_000));
  if (minutes < 1) return 'À l’instant';
  if (minutes < 60) return `Il y a ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  return `Il y a ${hours} h`;
}

function storyDurationMs(story: Story) {
  const preferred = story.media.type === 'video' && story.media.duration_seconds
    ? story.media.duration_seconds
    : story.duration_seconds;
  return Math.min(60, Math.max(5, preferred || 5)) * 1000;
}

export default function StoryViewerScreen() {
  const { id, storyIds } = useLocalSearchParams<{ id: string; storyIds?: string }>();
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const { data: stories = [] } = useStories();
  const detail = useStoryDetail(id);
  const { mutate: markViewed } = useMarkStoryViewed();
  const [index, setIndex] = useState(0);
  const [isPaused, setIsPaused] = useState(false);
  const [progress, setProgress] = useState(0);
  const [viewersOpen, setViewersOpen] = useState(false);
  const viewerAuthUserId = useAuthStore((state) => state.user?.id);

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
    if (!currentStoryId || isPaused || viewersOpen) return;
    const startedAt = Date.now() - progress * duration;
    const timer = setInterval(() => {
      const next = Math.min(1, (Date.now() - startedAt) / duration);
      setProgress(next);
      if (next >= 1) goNext();
    }, 50);
    return () => clearInterval(timer);
  }, [currentStoryId, duration, goNext, isPaused, progress, viewersOpen]);

  if (detail.isLoading && !currentStory) {
    return <View className="flex-1 items-center justify-center bg-black"><StatusBar hidden /><AndroidLightSystemBars /><ActivityIndicator color="#FFFFFF" /></View>;
  }

  if (!currentStory) {
    return (
      <View className="flex-1 items-center justify-center bg-black px-8">
        <StatusBar hidden /><AndroidLightSystemBars />
        <Text className="text-center text-base text-white">Cette story n’est plus disponible.</Text>
        <TouchableOpacity onPress={() => router.back()} className="mt-5 rounded-full bg-white px-5 py-3" accessibilityRole="button">
          <Text className="font-bold text-black">Retour</Text>
        </TouchableOpacity>
      </View>
    );
  }

  return (
    <View className="flex-1 bg-black">
      <StatusBar hidden /><AndroidLightSystemBars />
      {currentStory.media.type === 'video'
        ? <StoryVideo uri={currentStory.media.url} paused={isPaused} />
        : <MediaImage
            mediaId={String(currentStory.media.id)}
            uri={currentStory.media.url}
            fallbackUri={currentStory.media.thumbnail_url}
            kind="content"
            placeholderUri={currentStory.media.thumbnail_url}
            style={{ width, height }}
            contentFit="cover"
            accessibilityLabel="Image de la story"
          />}

      <LinearGradient colors={['rgba(0,0,0,0.65)', 'transparent']} style={{ position: 'absolute', top: 0, left: 0, right: 0, height: 170 }} pointerEvents="none" />
      <LinearGradient colors={['transparent', 'rgba(0,0,0,0.5)']} style={{ position: 'absolute', bottom: 0, left: 0, right: 0, height: 230 }} pointerEvents="none" />

      <View className="absolute inset-0 flex-row">
        <Pressable className="flex-1" onPress={goPrevious} onPressIn={() => setIsPaused(true)} onPressOut={() => setIsPaused(false)} accessibilityLabel="Story précédente" />
        <Pressable className="flex-1" onPress={goNext} onPressIn={() => setIsPaused(true)} onPressOut={() => setIsPaused(false)} accessibilityLabel="Story suivante" />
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
              {currentStory.author.is_verified ? <Ionicons name="checkmark-circle" size={14} color="#60A5FA" /> : null}
            </View>
            <Text className="text-xs text-white/80">{formatCreatedAt(currentStory.created_at)}</Text>
          </View>
        </View>
        <TouchableOpacity onPress={() => router.back()} className="h-10 w-10 items-center justify-center rounded-full bg-black/35" accessibilityLabel="Fermer la story">
          <Ionicons name="close" size={25} color="#FFFFFF" />
        </TouchableOpacity>
      </View>

      {isOwnStory ? (
        <TouchableOpacity
          onPress={() => setViewersOpen(true)}
          accessibilityRole="button"
          accessibilityLabel={`Voir qui a vu cette story : ${currentStory.views_count} vue(s)`}
          className="absolute left-4 flex-row items-center gap-2 rounded-xl bg-black/45 px-3 py-2"
          style={{ bottom: insets.bottom + 16 }}
        >
          <Feather name="eye" size={16} color="#FFFFFF" />
          <Text className="text-sm font-semibold text-white">{currentStory.views_count}</Text>
        </TouchableOpacity>
      ) : null}

      <StoryCaption story={currentStory} bottomInset={insets.bottom} onExpandedChange={setIsPaused} />

      <StoryViewersSheet
        visible={viewersOpen}
        storyId={isOwnStory ? currentStoryId : undefined}
        onClose={() => setViewersOpen(false)}
      />
    </View>
  );
}
