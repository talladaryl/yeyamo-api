import { useTypedT } from '@/features/language/useT';
import { forwardRef, useCallback, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import {
  BottomSheetBackdrop,
  BottomSheetModal,
  BottomSheetView,
  type BottomSheetBackdropProps,
} from '@gorhom/bottom-sheet';
import * as Clipboard from 'expo-clipboard';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { FeedPost } from '@/features/feed/types';

const SHEET_RADIUS = 16;
const PLAYBACK_RATES = [0.5, 1, 1.5, 2] as const;
const COPIED_MESSAGE_MS = 2000;
/** Rouge des actions destructrices, commun au produit. */
/*
 * AP 2.7 c. Plus de rouge ecrit a la main : le jeton `colors.danger` suit le theme.
 *
 * Le defaut, trouve d'abord au menu « ... » des stories puis cherche partout : le
 * rouge de marque (`colors.primary`) pose sur `colors.elevated` ne donne que
 * 4,0:1 en theme sombre, sous les 4,5:1 de `accessibility.ts:14`. Le jeton
 * `colors.danger` existe pour ca -- 5,5:1 en clair, 5,3:1 en sombre sur la meme
 * surface -- et une constante de module ne peut pas changer avec le theme.
 */

/**
 * Une action supplémentaire du menu, rendue entre « Copier le lien » et
 * « Signaler ».
 *
 * <p>Les actions sont demandées par publication ({@code extraActionsFor}), et
 * non fournies une fois pour toutes : celles de l'auteur — « Modifier la
 * légende », « Supprimer » — n'ont de sens que sur ses propres publications,
 * et « Intéressé » change de libellé selon l'avis déjà donné.</p>
 */
export interface PostAction {
  key: string;
  label: string;
  /** Feather icon name. */
  icon: string;
  tone?: 'default' | 'destructive';
  /**
   * Ligne visible mais inactive (C6c P1).
   *
   * <p>Sert aux deux options dont l'état n'est pas encore lu : « Épingler » et
   * « Désactiver les commentaires ». La ligne garde sa place pour que le menu ne
   * saute pas, et l'appui ne fait rien tant que l'état est inconnu.</p>
   */
  disabled?: boolean;
  onPress: (postId: string) => void;
}

export interface PostActionsSheetHandle {
  present: (post: FeedPost) => void;
  dismiss: () => void;
}

export interface PostActionsSheetProps {
  /** Share URL of the post, built by the caller from the Feed's own helper. */
  shareUrlFor: (post: FeedPost) => string;
  isSavedFor: (post: FeedPost) => boolean;
  isOwnPostFor: (post: FeedPost) => boolean;
  playbackRateFor: (post: FeedPost) => number;
  onChangePlaybackRate: (postId: string, rate: number) => void;
  onToggleSave: (postId: string) => void;
  onReport: (postId: string) => void;
  extraActionsFor?: (post: FeedPost) => PostAction[];
}

/**
 * Long-press menu of a publication.
 *
 * <p>A single instance lives in `VerticalFeedList` and is driven through a ref,
 * so opening it never remounts anything in the list.</p>
 */
export const PostActionsSheet = forwardRef<PostActionsSheetHandle, PostActionsSheetProps>(
  function PostActionsSheet({
    shareUrlFor,
    isSavedFor,
    isOwnPostFor,
    playbackRateFor,
    onChangePlaybackRate,
    onToggleSave,
    onReport,
    extraActionsFor,
  }, ref) {
  const translate = useTypedT();
    const colors = useThemeStore((state) => state.colors);
    const sheetRef = useRef<BottomSheetModal>(null);
    const [post, setPost] = useState<FeedPost | null>(null);
    const [copied, setCopied] = useState(false);
    const copiedTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

    useImperativeHandle(ref, () => ({
      present: (nextPost: FeedPost) => {
        setPost(nextPost);
        setCopied(false);
        sheetRef.current?.present();
      },
      dismiss: () => sheetRef.current?.dismiss(),
    }), []);

    useEffect(() => () => {
      if (copiedTimer.current) clearTimeout(copiedTimer.current);
    }, []);

    const renderBackdrop = useCallback((props: BottomSheetBackdropProps) => (
      <BottomSheetBackdrop {...props} appearsOnIndex={0} disappearsOnIndex={-1} pressBehavior="close" opacity={0.4} />
    ), []);

    const copyLink = useCallback(async (target: FeedPost) => {
      await Clipboard.setStringAsync(shareUrlFor(target));
      setCopied(true);
      if (copiedTimer.current) clearTimeout(copiedTimer.current);
      // No shared ephemeral-message mechanism exists in the app (no toast, no
      // snackbar), so the confirmation is a solid banner inside the menu.
      copiedTimer.current = setTimeout(() => {
        setCopied(false);
        sheetRef.current?.dismiss();
      }, COPIED_MESSAGE_MS);
    }, [shareUrlFor]);

    const hasVideo = post ? post.media.some((media) => media.type === 'video') : false;
    const postId = post ? String(post.id) : '';

    return (
      <BottomSheetModal
        ref={sheetRef}
        enableDynamicSizing
        enablePanDownToClose
        onDismiss={() => setPost(null)}
        backdropComponent={renderBackdrop}
        handleIndicatorStyle={{ backgroundColor: colors.textMuted }}
        backgroundStyle={{ backgroundColor: colors.surfaceElevated, borderTopLeftRadius: SHEET_RADIUS, borderTopRightRadius: SHEET_RADIUS }}
      >
        <BottomSheetView>
          {post ? (
            <View className="px-4 pb-8 pt-1">
              {hasVideo ? (
                <View className="mb-2">
                  <Text className="mb-2 text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('feed.speed')}</Text>
                  <View className="flex-row gap-2">
                    {PLAYBACK_RATES.map((rate) => {
                      const selected = playbackRateFor(post) === rate;
                      return (
                        <TouchableOpacity
                          key={rate}
                          // The menu deliberately stays open so another speed
                          // can be tried straight away.
                          onPress={() => onChangePlaybackRate(postId, rate)}
                          className="flex-1 items-center rounded-xl py-3"
                          style={{ backgroundColor: selected ? colors.primary : colors.elevated }}
                          accessibilityRole="button"
                          accessibilityState={{ selected }}
                          accessibilityLabel={translate('feed.speedV0X', { v0: String(String(rate).replace('.', ',')) })}
                        >
                          <Text className="text-sm font-extrabold" style={{ color: selected ? '#FFFFFF' : colors.text }}>
                            {`${String(rate).replace('.', ',')}×`}
                          </Text>
                        </TouchableOpacity>
                      );
                    })}
                  </View>
                </View>
              ) : null}

              <ActionRow
                icon={isSavedFor(post) ? 'bookmark' : 'bookmark'}
                label={isSavedFor(post) ? translate('feed.removeFromSaved') : translate('common.save')}
                onPress={() => {
                  onToggleSave(postId);
                  sheetRef.current?.dismiss();
                }}
              />

              <ActionRow
                icon="link"
                label={translate('feed.copyLink')}
                onPress={() => void copyLink(post)}
              />

              {copied ? (
                <View className="mb-2 rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
                  <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('feed.linkCopied')}</Text>
                </View>
              ) : null}

              {(extraActionsFor ? extraActionsFor(post) : []).map((action) => (
                <ActionRow
                  key={action.key}
                  icon={action.icon}
                  label={action.label}
                  tone={action.tone}
                  disabled={action.disabled}
                  onPress={() => action.onPress(postId)}
                />
              ))}

              {isOwnPostFor(post) ? null : (
                <ActionRow
                  icon="flag"
                  label={translate('places.report')}
                  tone="destructive"
                  onPress={() => {
                    sheetRef.current?.dismiss();
                    onReport(postId);
                  }}
                />
              )}
            </View>
          ) : null}
        </BottomSheetView>
      </BottomSheetModal>
    );
  },
);

function ActionRow({ icon, label, tone = 'default', disabled = false, onPress }: { icon: string; label: string; tone?: 'default' | 'destructive'; disabled?: boolean; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  const base = tone === 'destructive' ? colors.danger : colors.text;
  const foreground = disabled ? colors.textMuted : base;
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={disabled}
      className="mb-2 min-h-12 flex-row items-center rounded-xl px-4 py-3"
      style={{ backgroundColor: colors.elevated, opacity: disabled ? 0.5 : 1 }}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled }}
    >
      <Icon library="feather" name={icon} size={19} color={foreground} />
      <Text className="ml-3 flex-1 text-sm font-semibold" style={{ color: foreground }}>{label}</Text>
    </TouchableOpacity>
  );
}
