import { useTypedT } from '@/features/language/useT';
import { forwardRef, useCallback, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { ActivityIndicator, Keyboard, Text, TextInput, TouchableOpacity, View } from 'react-native';
import {
  BottomSheetBackdrop,
  BottomSheetModal,
  BottomSheetView,
  type BottomSheetBackdropProps,
} from '@gorhom/bottom-sheet';
import Animated, { useAnimatedStyle } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { FeedPost } from '@/features/feed/types';
import { useAndroidKeyboardHeight } from '@/hooks/useAndroidKeyboardHeight';
import { getUserMessage } from '@/services/api/errors';
import { SheetTextInput, sheetKeyboardProps, useSheetKeyboardHeight } from './sheetKeyboard';

/** `Post.apply` / `editCaption` in content-service: 5000 characters. */
export const CAPTION_LIMIT = 5000;
/** The counter appears from 80 % of the server limit. */
const COUNTER_THRESHOLD = Math.round(CAPTION_LIMIT * 0.8);
const SNAP_POINTS = ['60%'];
const SHEET_RADIUS = 16;

export interface CaptionEditSheetHandle {
  present: (post: FeedPost) => void;
  dismiss: () => void;
}

export interface CaptionEditSheetProps {
  /** Resolves once the server has accepted the new caption. */
  onSave: (postId: string, caption: string) => Promise<void>;
}

/**
 * Correction de légende, à 60 % de l'écran.
 *
 * <p>Android : la librairie déplace la feuille, voir {@code sheetKeyboard.ts}.
 * La suite décrit iOS, où le bord haut reste immobile.</p>
 *
 * <p>Même mécanique de clavier que {@code CommentsSheet} : le champ est un
 * {@code TextInput} de {@code react-native}, jamais un
 * {@code BottomSheetTextInput}. C'est ce qui empêche {@code @gorhom/bottom-sheet}
 * de repositionner la feuille à l'ouverture du clavier — les trois branches qui
 * le feraient sont conditionnées à {@code KEYBOARD_STATUS.SHOWN}, que seul
 * {@code BottomSheetTextInput.handleOnFocus} produit. Le champ est donc relevé
 * par ce composant lui-même, depuis la hauteur de clavier que Reanimated
 * rapporte.</p>
 */
export const CaptionEditSheet = forwardRef<CaptionEditSheetHandle, CaptionEditSheetProps>(
  function CaptionEditSheet({ onSave }, ref) {
  const translate = useTypedT();
    const colors = useThemeStore((state) => state.colors);
    const insets = useSafeAreaInsets();
    const keyboardHeight = useSheetKeyboardHeight();
    const androidKeyboardOpen = useAndroidKeyboardHeight() > 0;
    const sheetRef = useRef<BottomSheetModal>(null);
    const keyboardVisibleRef = useRef(false);
    // `React.ComponentRef`, et non `TextInput` : sous React Native 0.88 le
    // type d'instance du champ (`_TextInputInstance`) n'est pas le type du
    // composant, et c'est lui que la ref recoit.
    const inputRef = useRef<React.ComponentRef<typeof TextInput> | null>(null);
    const [postId, setPostId] = useState<string | null>(null);
    // Une publication sans media ne peut pas avoir une legende vide : c'est la
    // meme regle que `publish()` dans content-service, qui refuserait l'appel
    // avec INVALID_POST_OPERATION. L'ecran le dit avant l'aller-retour.
    const [carriesMedia, setCarriesMedia] = useState(true);
    const [text, setText] = useState('');
    const [isSaving, setIsSaving] = useState(false);
    const [error, setError] = useState<string | null>(null);

    useImperativeHandle(ref, () => ({
      present: (post: FeedPost) => {
        setPostId(String(post.id));
        setText(post.caption ?? '');
        setCarriesMedia((post.media?.length ?? 0) > 0);
        setError(null);
        sheetRef.current?.present();
      },
      dismiss: () => sheetRef.current?.dismiss(),
    }), []);

    // Le champ prend le focus une fois la feuille en place, pas pendant son
    // animation d'ouverture : sinon le clavier et la feuille montent ensemble
    // et la première image saute.
    useEffect(() => {
      if (!postId) return;
      const timer = setTimeout(() => inputRef.current?.focus(), 250);
      return () => clearTimeout(timer);
    }, [postId]);

    const renderBackdrop = useCallback((props: BottomSheetBackdropProps) => (
      <BottomSheetBackdrop {...props} appearsOnIndex={0} disappearsOnIndex={-1} pressBehavior="close" opacity={0.4} />
    ), []);

    /**
     * Fermeture en deux temps, comme pour les commentaires : le premier geste
     * vers le bas ferme le clavier et remet la feuille à son cran, le second la
     * ferme. `enableBlurKeyboardOnGesture` ne peut pas le faire ici, il est
     * conditionné à un état de clavier qu'un `TextInput` simple ne produit pas.
     */
    const handleAnimate = useCallback((_from: number, to: number) => {
      if (to === -1 && keyboardVisibleRef.current) {
        Keyboard.dismiss();
        keyboardVisibleRef.current = false;
        sheetRef.current?.snapToIndex(0);
      }
    }, []);

    const lift = useAnimatedStyle(() => ({
      paddingBottom: androidKeyboardOpen
        ? 12
        : Math.max(insets.bottom, 12) + Math.max(0, keyboardHeight.get() - insets.bottom),
    }));

    const save = async () => {
      if (!postId || isSaving) return;
      if (!text.trim() && !carriesMedia) {
        // Refuse ici plutot que de laisser le serveur repondre 400 : le texte
        // tape reste a l'ecran, et la personne lit pourquoi tout de suite.
        setError(translate('feed.thisPostNeedsACaptionBecauseIt'));
        return;
      }
      setIsSaving(true);
      setError(null);
      try {
        await onSave(postId, text.trim());
        Keyboard.dismiss();
        keyboardVisibleRef.current = false;
        sheetRef.current?.dismiss();
      } catch (requestError) {
        // Le texte est conservé : rien de ce qui a été tapé n'est perdu.
        setError(getUserMessage(requestError));
      } finally {
        setIsSaving(false);
      }
    };

    const remaining = CAPTION_LIMIT - text.length;

    return (
      <BottomSheetModal
        ref={sheetRef}
        snapPoints={SNAP_POINTS}
        enableDynamicSizing={false}
        enablePanDownToClose
        {...sheetKeyboardProps(insets.top)}
        onAnimate={handleAnimate}
        onDismiss={() => {
          setPostId(null);
          setText('');
          setCarriesMedia(true);
          setError(null);
          keyboardVisibleRef.current = false;
        }}
        backdropComponent={renderBackdrop}
        handleIndicatorStyle={{ backgroundColor: colors.textMuted }}
        backgroundStyle={{ backgroundColor: colors.surfaceElevated, borderTopLeftRadius: SHEET_RADIUS, borderTopRightRadius: SHEET_RADIUS }}
      >
        <BottomSheetView style={{ flex: 1 }}>
          <Animated.View style={[{ flex: 1 }, lift]}>
            <View className="flex-row items-center border-b px-3 py-2" style={{ borderColor: colors.border }}>
              <TouchableOpacity
                onPress={() => sheetRef.current?.dismiss()}
                className="h-11 w-11 items-center justify-center"
                accessibilityRole="button"
                accessibilityLabel={translate('common.close')}
              >
                <Icon library="feather" name="x" size={22} color={colors.text} />
              </TouchableOpacity>
              <Text className="flex-1 text-center text-[16px] font-extrabold" style={{ color: colors.text }}>
                {translate('feed.editCaption')}
              </Text>
              <TouchableOpacity
                onPress={() => void save()}
                disabled={isSaving}
                className="h-11 min-w-11 items-center justify-center rounded-xl px-3"
                style={{ backgroundColor: isSaving ? colors.elevated : colors.primary }}
                accessibilityRole="button"
                accessibilityLabel={translate('feed.saveCaption')}
              >
                {isSaving
                  ? <ActivityIndicator size="small" color={colors.textMuted} />
                  : <Text className="text-sm font-extrabold text-white">{translate('common.save')}</Text>}
              </TouchableOpacity>
            </View>

            {error ? (
              <InlineErrorBanner
                message={error}
                onDismiss={() => setError(null)}
                // La feuille garde son cran et la frappe en cours : fermer le
                // clavier ici ferait redescendre le champ sous les yeux.
                dismissKeyboardOnShow={false}
              />
            ) : null}

            <SheetTextInput
              ref={inputRef}
              value={text}
              onChangeText={(value) => setText(value.slice(0, CAPTION_LIMIT))}
              onFocus={() => { keyboardVisibleRef.current = true; }}
              onBlur={() => { keyboardVisibleRef.current = false; }}
              placeholder={translate('feed.writeYourCaption')}
              placeholderTextColor={colors.textMuted}
              multiline
              scrollEnabled
              textAlignVertical="top"
              className="mx-3 mt-3 flex-1 rounded-xl border px-3 py-3 text-[15px]"
              style={{ backgroundColor: colors.surface, borderColor: colors.border, color: colors.text }}
            />

            <View className="flex-row items-center justify-between px-4 pt-2">
              <Text className="text-xs" style={{ color: colors.textSecondary }}>
                {carriesMedia
                  ? translate('feed.leaveTheCaptionBlankToRemoveThe')
                  : translate('feed.aCaptionIsRequiredWithoutAPhoto')}
              </Text>
              {text.length >= COUNTER_THRESHOLD ? (
                <Text
                  className="text-xs font-semibold"
                  style={{ color: remaining <= 0 ? colors.primary : colors.textSecondary }}
                >
                  {`${text.length} / ${CAPTION_LIMIT}`}
                </Text>
              ) : null}
            </View>
          </Animated.View>
        </BottomSheetView>
      </BottomSheetModal>
    );
  },
);
