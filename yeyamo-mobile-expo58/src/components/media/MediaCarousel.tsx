import { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { ActivityIndicator, FlatList, Platform, StyleSheet, Text, TouchableOpacity, View } from 'react-native';
import type { NativeScrollEvent, NativeSyntheticEvent } from 'react-native';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { Icon } from '@/components/ui/Icon';
import { MediaImage } from '@/components/media/MediaImage';
import { VideoProgressBar } from './VideoProgressBar';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { useExclusiveVideoPlayback } from '@/features/media/usePlayback';
import { useTypedT as useT } from '@/features/language/useT';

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
  /**
   * Comment le média occupe le cadre (T2-D 3.2).
   *
   * <p>`cover` remplit, quitte à recadrer : c'est juste quand le cadre a le
   * ratio du média. `contain` l'affiche EN ENTIER sur le fond plat du cadre, et
   * c'est ce que la règle R-a3 impose dès que le ratio réel sort des bornes ou
   * que le plafond de hauteur a joué -- sans quoi un panorama perdrait son sujet
   * et un portrait très haut serait coupé.</p>
   *
   * <p>`cover` par défaut : le détail d'une publication et la visionneuse de
   * stories gardent leur comportement.</p>
   */
  contentFit?: 'cover' | 'contain';
  /**
   * Ce qui separe la pastille « 2/5 » du haut du CADRE (3b.1 h, D5).
   *
   * <p>12 par defaut : un ecran dont le cadre commence sous un en-tete n'a rien a
   * ajouter. Le FIL, dont le cadre est l'ecran entier, y ajoute la marge de
   * securite du haut, sans quoi la pastille se poserait a cote de l'heure.</p>
   */
  counterTopInset?: number;
  /** true quand la publication est l'élément actif du Feed */
  /**
   * Le libellé lu par les lecteurs d'écran, posé sur le cadre (G3 R35).
   *
   * <p>Il existait, mais sur un `TouchableOpacity` qui enveloppait le carrousel
   * — et ce touchable capturait le balayage horizontal, donc le carrousel ne
   * défilait pas. Le libellé est désormais porté par le carrousel lui-même :
   * l'information reste, sans voler le geste.</p>
   */
  accessibilityLabel?: string;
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
  /**
   * Manual pause asked by a single tap on the media. The page keeps its source
   * and its last frame, so the viewer can still scrub; only playback stops.
   */
  paused?: boolean;
  /**
   * Distance kept between the video progress bar and the bottom of the media
   * area. The bar is rendered only when a progress inset is supplied, which is
   * how the Feed opts in and the post detail screen stays unchanged.
   */
  progressBarBottomInset?: number;
  /**
   * Marges laterales de la barre de progression, pour qu'elle ait exactement la
   * largeur de la barre de navigation. Zero par defaut.
   */
  progressBarSideInset?: number;
  testID?: string;
}

/**
 * La pastille « 1/N » du carrousel (C6c P5).
 *
 * <p>Rendue nulle pour un média unique : la page s'affiche alors directement,
 * sans liste ni indicateur, et une pastille « 1/1 » n'apprendrait rien.</p>
 */
/** Les 12 points de D5 : la pastille est a 12 des bords du cadre. */
export const COUNTER_INSET = 12;

export function carouselCounterLabel(index: number, total: number): string | null {
  if (total <= 1) return null;
  const page = Math.min(Math.max(index, 0), total - 1);
  return `${page + 1}/${total}`;
}

/**
 * La page atteinte après un défilement, bornée à la liste.
 *
 * <p>Extraite du gestionnaire de défilement pour être vérifiable sans rendu :
 * c'est elle qui fait avancer la pastille. Une largeur nulle ou négative ne
 * change pas de page — elle arrive pendant la première mesure de la vue.</p>
 */
export function carouselPageFromOffset(offsetX: number, width: number, total: number): number {
  if (width <= 0 || total <= 0) return 0;
  const raw = Math.round(offsetX / width);
  return Math.min(Math.max(raw, 0), total - 1);
}

const DOT_SIZE = 6;
const DOT_GAP = 6;
const OVERLAY_BACKGROUND = 'rgba(0, 0, 0, 0.55)';
const INACTIVE_DOT = 'rgba(255, 255, 255, 0.45)';
const UNAVAILABLE_BACKGROUND = '#1F1F1F';
const UNAVAILABLE_ICON = '#9CA3AF';
const UNAVAILABLE_TEXT = '#D1D5DB';
/** Manual-pause overlay: solid disc, no gradient. */
const PAUSE_ICON_SIZE = 64;
const PAUSE_DISC_SIZE = 112;
const PAUSE_DISC_BACKGROUND = 'rgba(0, 0, 0, 0.35)';
const PAUSE_ICON_COLOR = 'rgba(255, 255, 255, 0.85)';

/**
 * Horizontal pager over every media of a publication.
 *
 * <p>A publication with several media used to render only `media[0]`. This
 * component renders all of them, and deliberately falls back to a plain single
 * render when there is exactly one, so that the overwhelming majority of
 * publications look and behave exactly as before: no list, no indicators, no
 * extra scroll view competing with the vertical Feed.</p>
 */
function MediaCarouselComponent({
  items,
  width,
  height,
  contentFit = 'cover',
  counterTopInset = COUNTER_INSET,
  accessibilityLabel,
  isActive,
  onIndexChange,
  children,
  indicatorBottomInset = 12,
  playbackRate = 1,
  muted = false,
  paused = false,
  progressBarBottomInset,
  progressBarSideInset,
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
      const next = carouselPageFromOffset(event.nativeEvent.contentOffset.x, width, items.length);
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
          contentFit={contentFit}
          isCurrentPage={isActive}
          shouldPlay={isActive && !paused}
          playbackRate={playbackRate}
          muted={muted}
          progressBarBottomInset={progressBarBottomInset}
          progressBarSideInset={progressBarSideInset}
        />
        {children}
      </View>
    );
  }

  return (
    <View style={{ width, height }} testID={testID} accessibilityLabel={accessibilityLabel}>
      <FlatList
        ref={listRef}
        data={items}
        keyExtractor={(item) => item.id}
        renderItem={({ item, index: pageIndex }) => (
          <CarouselPage
            item={item}
            width={width}
            height={height}
            contentFit={contentFit}
            isCurrentPage={isActive && pageIndex === index}
            shouldPlay={isActive && pageIndex === index && !paused}
            playbackRate={playbackRate}
            muted={muted}
            progressBarBottomInset={progressBarBottomInset}
            progressBarSideInset={progressBarSideInset}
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

      {/*
        3b.1 h (decision D5). La pastille « 2/5 » est posee SUR le media, dans son
        coin haut droit, a 12 points des bords -- et JAMAIS dans la barre d'etat.

        Ce qui n'allait pas : elle etait deja positionnee par rapport au cadre du
        media (`absolute right-3 top-3` dans la vue racine du carrousel), et c'est
        correct pour le detail d'une publication ou d'une offre, dont le cadre
        commence sous un en-tete. Mais dans le FIL, le cadre EST l'ecran entier :
        ses 12 points du haut tombent donc dans la zone de la barre d'etat, a cote
        de l'heure et du reseau. D'ou la capture de Daryl.

        `counterTopInset` laisse l'appelant ajouter ce qu'il faut : le fil y met
        la marge de securite du haut, les ecrans a en-tete n'y touchent pas. La
        pastille reste mesuree sur le CADRE, jamais sur l'ecran -- c'est ce que le
        harnais verifie.
      */}
      <View
        className="absolute right-3 rounded-xl px-2 py-1"
        style={{ top: counterTopInset, backgroundColor: OVERLAY_BACKGROUND }}
        pointerEvents="none"
      >
        <Text className="text-xs font-semibold text-white">{carouselCounterLabel(index, items.length)}</Text>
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

/**
 * Shallow comparison on purpose. The Feed card keeps `items` memoized on
 * `post.media` and passes a stable `onIndexChange`, so liking or saving a post
 * no longer re-renders its carousel — which is what used to tear down and
 * recreate the video player of the active card.
 */
export const MediaCarousel = memo(MediaCarouselComponent);
MediaCarousel.displayName = 'MediaCarousel';

type CarouselPageProps = {
  item: CarouselMediaItem;
  width: number;
  height: number;
  /** Voir {@link MediaCarouselProps.contentFit}. */
  contentFit: 'cover' | 'contain';
  /**
   * This page is the one on screen of an active post. It owns the video source
   * and the progress bar, whether or not playback is currently running.
   */
  isCurrentPage: boolean;
  /** `isCurrentPage` and not manually paused. */
  shouldPlay: boolean;
  playbackRate: number;
  muted: boolean;
  progressBarBottomInset?: number;
  progressBarSideInset?: number;
};

/** Dispatches to the image or the video renderer; hooks cannot be conditional. */
function CarouselPage({ item, width, height, contentFit, isCurrentPage, shouldPlay, playbackRate, muted, progressBarBottomInset, progressBarSideInset }: CarouselPageProps) {
  if (item.type === 'video') {
    return <CarouselVideoPage item={item} width={width} height={height} contentFit={contentFit} isCurrentPage={isCurrentPage} shouldPlay={shouldPlay} playbackRate={playbackRate} muted={muted} progressBarBottomInset={progressBarBottomInset} progressBarSideInset={progressBarSideInset} />;
  }
  return <CarouselImagePage item={item} width={width} height={height} contentFit={contentFit} />;
}

/**
 * A media whose file is gone, or whose thumbnail failed, used to render as a
 * plain black rectangle with nothing to read. Media lost before the storage
 * volume was fixed are still referenced by rows marked READY, so this is a
 * state users actually reach.
 */
function MediaUnavailable({ width, height, icon, label, thumbnailUrl, onRetry }: {
  width: number;
  height: number;
  icon: string;
  label: string;
  /** C3 M3.4. La miniature derriere le message : une image vaut mieux qu'un rectangle. */
  thumbnailUrl?: string | null;
  /** C3 M3.4. Presente, elle affiche « Reessayer ». Une erreur reseau n'est pas definitive. */
  onRetry?: () => void;
}) {
  const t = useT();
  return (
    <View style={{ width, height, backgroundColor: UNAVAILABLE_BACKGROUND }} className="items-center justify-center px-6">
      {thumbnailUrl ? (
        <Image
          source={{ uri: thumbnailUrl }}
          style={[StyleSheet.absoluteFill, { opacity: 0.4 }]}
          contentFit="cover"
          cachePolicy="memory-disk"
        />
      ) : null}
      <Icon library="feather" name={icon} size={32} color={UNAVAILABLE_ICON} />
      <Text className="mt-2 text-center text-sm" style={{ color: UNAVAILABLE_TEXT }}>{label}</Text>
      {onRetry ? (
        <TouchableOpacity
          onPress={onRetry}
          className="mt-4 items-center justify-center px-5"
          style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: UNAVAILABLE_TEXT }}
          accessibilityRole="button"
          accessibilityLabel={t('media.retryPlayback')}
        >
          <Text className="text-sm font-bold" style={{ color: '#FFFFFF' }}>{t('common.retry')}</Text>
        </TouchableOpacity>
      ) : null}
    </View>
  );
}

/**
 * Shown over the current video page while the viewer has paused it with a
 * single tap. Rendered here rather than in the card so that a mixed carousel
 * never puts a play glyph over an image page.
 */
function ManualPauseOverlay() {
  return (
    <View pointerEvents="none" style={StyleSheet.absoluteFill} className="items-center justify-center">
      <View
        style={{
          width: PAUSE_DISC_SIZE,
          height: PAUSE_DISC_SIZE,
          borderRadius: PAUSE_DISC_SIZE / 2,
          backgroundColor: PAUSE_DISC_BACKGROUND,
        }}
        className="items-center justify-center"
      >
        <Icon library="feather" name="play" size={PAUSE_ICON_SIZE} color={PAUSE_ICON_COLOR} />
      </View>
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

/**
 * C6b M3. L'echec n'est plus mémorisé ici.
 *
 * <p>`failed` etait un etat local de CETTE instance. Dans une liste recyclee,
 * l'instance survit et recoit un AUTRE media : l'echec du precedent restait
 * affiche pour le suivant, et aucune nouvelle tentative n'avait lieu. C'est la
 * cause des miniatures absentes alors que le serveur repond 302 puis 200.
 * {@link MediaImage} indexe son etat sur le media et repart de zero des qu'il
 * change ; si l'original echoue, la vignette prend le relais.</p>
 */
function CarouselImagePage({ item, width, height, contentFit }: { item: CarouselMediaItem; width: number; height: number; contentFit: 'cover' | 'contain' }) {
  const t = useT();
  return (
    <MediaImage
      mediaId={String(item.id)}
      uri={item.url}
      fallbackUri={item.thumbnailUrl ?? null}
      kind="content"
      // La vignette (~36 kio) s'affiche pendant le telechargement de l'original,
      // au lieu d'un rectangle noir.
      placeholderUri={item.thumbnailUrl ?? null}
      style={{ width, height }}
      contentFit={contentFit}
      icon="image"
      label={t('ui.imageUnavailable')}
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
function CarouselVideoPage({ item, width, height, contentFit, isCurrentPage, shouldPlay, playbackRate, muted, progressBarBottomInset, progressBarSideInset }: CarouselPageProps) {
  const t = useT();
  const [playbackFailed, setPlaybackFailed] = useState(false);
  const [posterFailed, setPosterFailed] = useState(false);
  /**
   * C3 M3.4. Vrai jusqu'a ce que le lecteur sache rendre une image.
   *
   * <p>Sans cet etat, l'intervalle entre l'attachement de la source et la
   * premiere image etait un rectangle NOIR, sans rien a lire -- et sur un reseau
   * mobile cet intervalle dure. La miniature et un indicateur le remplissent.</p>
   */
  const [loading, setLoading] = useState(true);
  // Keyed on `isCurrentPage`, not on `shouldPlay`: a manually paused video has
  // to keep its source and its last frame so the progress bar can scrub it.
  const player = useVideoPlayer(isCurrentPage ? item.url : null, (instance) => {
    instance.loop = true;
    instance.playbackRate = playbackRate;
    instance.muted = muted;
  });

  // expo-video reports a load failure through the player, not through the view:
  // a 404 on the original leaves VideoView showing nothing at all.
  useEffect(() => {
    const subscription = player.addListener('statusChange', (payload) => {
      if (payload.status === 'readyToPlay') {
        setLoading(false);
        return;
      }
      if (payload.status !== 'error') return;
      traceMediaRuntime('MEDIA_PLAYBACK_ERROR', {
        mediaId: item.id,
        message: payload.error?.message ?? 'unknown',
      });
      setLoading(false);
      setPlaybackFailed(true);
    });
    return () => subscription.remove();
  }, [item.id, player]);

  // A new page means a new source: clear the previous failure.
  useEffect(() => { setPlaybackFailed(false); setPosterFailed(false); setLoading(true); }, [item.url]);

  /**
   * C3 M3.4. Rattache la source et relance.
   *
   * <p>`replace` plutot qu'un changement d'adresse : l'adresse est la bonne, et
   * la lui redonner suffit a refaire la requete. Une adresse modifiee -- avec un
   * parametre anti-cache, par exemple -- contournerait aussi le cache de l'objet
   * deja telecharge, ce qui ferait payer le reseau deux fois.</p>
   */
  const retry = useCallback(() => {
    setPlaybackFailed(false);
    setLoading(true);
    try {
      player.replace(item.url);
      if (shouldPlay) player.play();
    } catch {
      // Un lecteur deja libere : l'etat d'erreur revient au prochain statut.
      setLoading(false);
    }
  }, [item.url, player, shouldPlay]);

  /**
   * CP 1.2. La lecture passe par le controleur, qui met en pause TOUS les autres
   * lecteurs avant de lancer celui-ci, et met celui-ci en pause au demontage.
   * Remplace un `player.play()` / `player.pause()` local qui ne savait rien des
   * lecteurs des autres ecrans.
   */
  useExclusiveVideoPlayback(`carousel:${item.id}`, player, shouldPlay);

  useEffect(() => {
    player.playbackRate = playbackRate;
  }, [playbackRate, player]);

  useEffect(() => {
    player.muted = muted;
  }, [muted, player]);

  if (!isCurrentPage) {
    // Poster while the page is off-screen or the post is not active. Without a
    // usable thumbnail, a play glyph on a dark tile says "video" rather than
    // leaving an unexplained black rectangle.
    if (!item.thumbnailUrl || posterFailed) return <VideoPoster width={width} height={height} />;
    return (
      <Image
        source={{ uri: item.thumbnailUrl }}
        recyclingKey={item.id}
        cachePolicy="memory-disk"
        style={{ width, height }}
        /*
         * H2 2.1. L'affiche suit le cadrage de la VIDEO, elle ne le choisit pas.
         *
         * Elle etait figee en `cover` : une video paysage s'affichait donc
         * agrandie et rognee tant qu'elle ne jouait pas, puis sautait a sa taille
         * reelle des le premier cadre. Deux images differentes de la meme video,
         * a un dixieme de seconde d'intervalle.
         */
        contentFit={contentFit}
        onError={() => setPosterFailed(true)}
      />
    );
  }

  if (playbackFailed) {
    return (
      <MediaUnavailable
        width={width}
        height={height}
        icon="video-off"
        label={t('media.videoUnavailable')}
        thumbnailUrl={item.thumbnailUrl}
        onRetry={retry}
      />
    );
  }

  return (
    <View style={{ width, height }}>
      <VideoView player={player} style={{ width, height }} contentFit={contentFit} nativeControls={false} />
      {/* C3 M3.4. Pendant le chargement : la miniature et un indicateur, jamais
          un rectangle noir muet. */}
      {loading ? (
        <View pointerEvents="none" style={StyleSheet.absoluteFill}>
          {item.thumbnailUrl ? (
            <Image
              source={{ uri: item.thumbnailUrl }}
              style={StyleSheet.absoluteFill}
              /* H2 2.1 : meme cadrage que la video, pour la meme raison. */
              contentFit={contentFit}
              cachePolicy="memory-disk"
            />
          ) : (
            <View style={[StyleSheet.absoluteFill, { backgroundColor: UNAVAILABLE_BACKGROUND }]} />
          )}
          <View style={StyleSheet.absoluteFill} className="items-center justify-center">
            <ActivityIndicator color="#FFFFFF" />
          </View>
        </View>
      ) : null}
      {shouldPlay ? null : <ManualPauseOverlay />}
      {progressBarBottomInset === undefined ? null : (
        <VideoProgressBar
          player={player}
          width={width}
          bottomInset={progressBarBottomInset}
          insetLeft={progressBarSideInset ?? 0}
          insetRight={progressBarSideInset ?? 0}
        />
      )}
    </View>
  );
}
