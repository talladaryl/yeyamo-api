import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { FlatList, Platform, Text, View } from 'react-native';
import type { NativeScrollEvent, NativeSyntheticEvent } from 'react-native';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { Icon } from '@/components/ui/Icon';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';

export interface CarouselMediaItem {
  id: string;
  type: 'image' | 'video';
  url: string;
  thumbnailUrl?: string | null;
}

export interface MediaCarouselProps {
  items: CarouselMediaItem[];
  width: number;
  height: number;
  /** true quand la publication est l'élément actif du Feed */
  isActive: boolean;
  onIndexChange?: (index: number) => void;
  /** contenu superposé commun (double-tap, etc.), passé tel quel */
  children?: ReactNode;
  /**
   * Distance between the pagination dots and the bottom of the carousel.
   * The Feed overlays a caption panel and an action column on the media, so the
   * dots have to sit above them; the post detail screen has nothing below and
   * keeps the default.
   */
  indicatorBottomInset?: number;
  /**
   * Playback speed for video pages. The Feed lets the viewer change it from the
   * share sheet, and that setting has to survive the move of video playback
   * into this component.
   */
  playbackRate?: number;
  /** Mutes every video page. The Feed card exposes this as a speaker toggle. */
  muted?: boolean;
  testID?: string;
}

const DOT_SIZE = 6;
const DOT_GAP = 6;
const OVERLAY_BACKGROUND = 'rgba(0, 0, 0, 0.55)';
const INACTIVE_DOT = 'rgba(255, 255, 255, 0.45)';
const UNAVAILABLE_BACKGROUND = '#1F1F1F';
const UNAVAILABLE_ICON = '#9CA3AF';
const UNAVAILABLE_TEXT = '#D1D5DB';

/**
 * Horizontal pager over every media of a publication.
 *
 * <p>A publication with several media used to render only `media[0]`. This
 * component renders all of them, and deliberately falls back to a plain single
 * render when there is exactly one, so that the overwhelming majority of
 * publications look and behave exactly as before: no list, no indicators, no
 * extra scroll view competing with the vertical Feed.</p>
 */
export function MediaCarousel({
  items,
  width,
  height,
  isActive,
  onIndexChange,
  children,
  indicatorBottomInset = 12,
  playbackRate = 1,
  muted = false,
  testID,
}: MediaCarouselProps) {
  const [index, setIndex] = useState(0);
  const listRef = useRef<FlatList<CarouselMediaItem>>(null);

  // Identity of the media set, not of the array: the Feed rebuilds the array on
  // every render, and resetting on the array reference would scroll the
  // carousel back to its first page on every unrelated state change.
  const signature = useMemo(() => items.map((item) => item.id).join('|'), [items]);

  useEffect(() => {
    setIndex(0);
    listRef.current?.scrollToOffset({ offset: 0, animated: false });
  }, [signature]);

  const handleMomentumScrollEnd = useCallback(
    (event: NativeSyntheticEvent<NativeScrollEvent>) => {
      if (width <= 0) return;
      const raw = Math.round(event.nativeEvent.contentOffset.x / width);
      const next = Math.min(Math.max(raw, 0), items.length - 1);
      if (next === index) return;
      setIndex(next);
      onIndexChange?.(next);
    },
    [index, items.length, onIndexChange, width],
  );

  const getItemLayout = useCallback(
    (_data: ArrayLike<CarouselMediaItem> | null | undefined, itemIndex: number) => ({
      length: width,
      offset: width * itemIndex,
      index: itemIndex,
    }),
    [width],
  );

  if (items.length === 0) return null;

  // One media: rendered directly. No FlatList, no counter, no dots — identical
  // to the previous behaviour for every single-media publication.
  if (items.length === 1) {
    return (
      <View style={{ width, height }} testID={testID}>
        <CarouselPage
          item={items[0]}
          width={width}
          height={height}
          shouldPlay={isActive}
          playbackRate={playbackRate}
          muted={muted}
        />
        {children}
      </View>
    );
  }

  return (
    <View style={{ width, height }} testID={testID}>
      <FlatList
        ref={listRef}
        data={items}
        keyExtractor={(item) => item.id}
        renderItem={({ item, index: pageIndex }) => (
          <CarouselPage
            item={item}
            width={width}
            height={height}
            shouldPlay={isActive && pageIndex === index}
            playbackRate={playbackRate}
            muted={muted}
          />
        )}
        horizontal
        pagingEnabled
        showsHorizontalScrollIndicator={false}
        // A vertical swipe started on the carousel must scroll the Feed, not
        // fight the horizontal pager for the gesture.
        directionalLockEnabled
        nestedScrollEnabled={Platform.OS === 'android'}
        onMomentumScrollEnd={handleMomentumScrollEnd}
        getItemLayout={getItemLayout}
        initialNumToRender={1}
        windowSize={3}
        removeClippedSubviews={false}
      />

      <View
        className="absolute right-3 top-3 rounded-xl px-2 py-1"
        style={{ backgroundColor: OVERLAY_BACKGROUND }}
        pointerEvents="none"
      >
        <Text className="text-xs font-semibold text-white">{`${index + 1}/${items.length}`}</Text>
      </View>

      <View
        className="absolute left-0 right-0 flex-row items-center justify-center"
        style={{ bottom: indicatorBottomInset, gap: DOT_GAP }}
        pointerEvents="none"
      >
        {items.map((item, dotIndex) => (
          <View
            key={item.id}
            style={{
              width: DOT_SIZE,
              height: DOT_SIZE,
              borderRadius: DOT_SIZE / 2,
              backgroundColor: dotIndex === index ? '#FFFFFF' : INACTIVE_DOT,
            }}
          />
        ))}
      </View>

      {children}
    </View>
  );
}

type CarouselPageProps = {
  item: CarouselMediaItem;
  width: number;
  height: number;
  shouldPlay: boolean;
  playbackRate: number;
  muted: boolean;
};

/** Dispatches to the image or the video renderer; hooks cannot be conditional. */
function CarouselPage({ item, width, height, shouldPlay, playbackRate, muted }: CarouselPageProps) {
  if (item.type === 'video') {
    return <CarouselVideoPage item={item} width={width} height={height} shouldPlay={shouldPlay} playbackRate={playbackRate} muted={muted} />;
  }
  return <CarouselImagePage item={item} width={width} height={height} />;
}

/**
 * A media whose file is gone, or whose thumbnail failed, used to render as a
 * plain black rectangle with nothing to read. Media lost before the storage
 * volume was fixed are still referenced by rows marked READY, so this is a
 * state users actually reach.
 */
function MediaUnavailable({ width, height, icon, label }: { width: number; height: number; icon: string; label: string }) {
  return (
    <View style={{ width, height, backgroundColor: UNAVAILABLE_BACKGROUND }} className="items-center justify-center px-6">
      <Icon library="feather" name={icon} size={32} color={UNAVAILABLE_ICON} />
      <Text className="mt-2 text-center text-sm" style={{ color: UNAVAILABLE_TEXT }}>{label}</Text>
    </View>
  );
}

/** Dark poster with a play glyph, instead of a black rectangle. */
function VideoPoster({ width, height }: { width: number; height: number }) {
  return (
    <View style={{ width, height, backgroundColor: UNAVAILABLE_BACKGROUND }} className="items-center justify-center">
      <Icon library="feather" name="play" size={40} color="rgba(255, 255, 255, 0.8)" />
    </View>
  );
}

function CarouselImagePage({ item, width, height }: { item: CarouselMediaItem; width: number; height: number }) {
  const [failed, setFailed] = useState(false);

  if (failed) return <MediaUnavailable width={width} height={height} icon="image" label="Image indisponible" />;

  return (
    <Image
      source={{ uri: item.url }}
      style={{ width, height }}
      contentFit="cover"
      onError={(event) => {
        traceMediaRuntime('MEDIA_LOAD_ERROR', { mediaId: item.id, message: event?.error ?? 'unknown' });
        setFailed(true);
      }}
    />
  );
}

/**
 * One video page.
 *
 * <p>The source is attached only while the page is the one being shown on an
 * active post. Giving a source to every mounted page would hold several
 * decoders open at once on an iPhone, for pages the viewer may never reach.</p>
 */
function CarouselVideoPage({ item, width, height, shouldPlay, playbackRate, muted }: CarouselPageProps) {
  const [playbackFailed, setPlaybackFailed] = useState(false);
  const [posterFailed, setPosterFailed] = useState(false);
  const player = useVideoPlayer(shouldPlay ? item.url : null, (instance) => {
    instance.loop = true;
    instance.playbackRate = playbackRate;
    instance.muted = muted;
  });

  // expo-video reports a load failure through the player, not through the view:
  // a 404 on the original leaves VideoView showing nothing at all.
  useEffect(() => {
    const subscription = player.addListener('statusChange', (payload) => {
      if (payload.status !== 'error') return;
      traceMediaRuntime('MEDIA_PLAYBACK_ERROR', {
        mediaId: item.id,
        message: payload.error?.message ?? 'unknown',
      });
      setPlaybackFailed(true);
    });
    return () => subscription.remove();
  }, [item.id, player]);

  // A new page means a new source: clear the previous failure.
  useEffect(() => { setPlaybackFailed(false); setPosterFailed(false); }, [item.url]);

  useEffect(() => {
    if (shouldPlay) player.play();
    else player.pause();
  }, [player, shouldPlay]);

  useEffect(() => {
    player.playbackRate = playbackRate;
  }, [playbackRate, player]);

  useEffect(() => {
    player.muted = muted;
  }, [muted, player]);

  if (!shouldPlay) {
    // Poster while the page is off-screen or the post is not active. Without a
    // usable thumbnail, a play glyph on a dark tile says "video" rather than
    // leaving an unexplained black rectangle.
    if (!item.thumbnailUrl || posterFailed) return <VideoPoster width={width} height={height} />;
    return (
      <Image
        source={{ uri: item.thumbnailUrl }}
        style={{ width, height }}
        contentFit="cover"
        onError={() => setPosterFailed(true)}
      />
    );
  }

  if (playbackFailed) {
    return <MediaUnavailable width={width} height={height} icon="video-off" label="Vidéo indisponible" />;
  }

  return <VideoView player={player} style={{ width, height }} contentFit="cover" nativeControls={false} />;
}
