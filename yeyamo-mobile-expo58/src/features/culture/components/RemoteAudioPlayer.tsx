import { useMemo, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { useVideoPlayer } from 'expo-video';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePausableMediaPlayback } from '@/features/media/usePlaybackGate';
import { videoPlayback } from '@/features/media/playback';
import { useT, useAppLanguage } from '@/features/language/useT';
import { formatDecimal } from '@/features/language/format';

/** Accessible audio control. Audio is never preloaded until the user presses play. */
export function RemoteAudioPlayer({ source, transcript, label }: { source?: string | null; transcript?: string | null; label?: string }) {
  const t = useT();
  const language = useAppLanguage();
  /* Meme raison que CatalogListScreen : le repli est resolu dans le corps. */
  const resolvedLabel = label ?? t('explore.lessons.listenPronunciation');
  const colors = useThemeStore((state) => state.colors);
  const player = useVideoPlayer(source ?? null, (instance) => { instance.audioMixingMode = 'auto'; });
  const [isPlaying, setIsPlaying] = useState(false);
  const [speed, setSpeed] = useState(1);
  /**
   * CP 1.2. L'audio entre dans le meme controleur que les videos : lancer une
   * video l'arrete, et il s'arrete aussi en quittant l'ecran ou en passant en
   * arriere-plan. Le double porte `setIsPlaying` pour que l'icone reste juste
   * meme quand c'est le controleur, et non l'utilisateur, qui met en pause.
   */
  const playbackKey = `culture-audio:${source ?? ''}`;
  const target = useMemo(() => ({
    play: () => { player.play(); setIsPlaying(true); },
    pause: () => { player.pause(); setIsPlaying(false); },
  }), [player]);
  usePausableMediaPlayback(playbackKey, target);
  if (!source) return transcript ? <Text className="text-sm" style={{ color: colors.textSecondary }}>{transcript}</Text> : null;
  const toggle = () => { if (isPlaying) videoPlayback.release(playbackKey); else videoPlayback.claim(playbackKey); };
  const cycleSpeed = () => { const next = speed === 0.75 ? 1 : speed === 1 ? 1.25 : 0.75; player.playbackRate = next; setSpeed(next); };
  return <View className="rounded-xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.elevated }}><View className="flex-row items-center"><TouchableOpacity accessibilityRole="button" accessibilityLabel={isPlaying ? t('explore.catalog.pauseAudio') : t('explore.catalog.playAudio')} onPress={toggle} className="h-10 w-10 items-center justify-center rounded-full bg-[#EF4444]"><Icon name={isPlaying ? 'pause' : 'play'} size={19} color="#FFFFFF" /></TouchableOpacity><View className="ml-3 flex-1"><Text className="text-sm font-semibold" style={{ color: colors.text }}>{resolvedLabel}</Text>{transcript ? <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }} numberOfLines={2}>{transcript}</Text> : null}</View><TouchableOpacity accessibilityRole="button" accessibilityLabel={t('explore.catalog.changeSpeed')} onPress={cycleSpeed} className="rounded-lg px-2 py-1"><Text className="text-xs font-bold" style={{ color: colors.primary }}>{formatDecimal(speed, language)}×</Text></TouchableOpacity></View></View>;
}
