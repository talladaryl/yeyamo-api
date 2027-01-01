import { useTypedT } from '@/features/language/useT';
import { forwardRef, useCallback, useImperativeHandle, useRef, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import {
  BottomSheetBackdrop,
  BottomSheetModal,
  BottomSheetView,
  type BottomSheetBackdropProps,
} from '@gorhom/bottom-sheet';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';

const SHEET_RADIUS = 16;
/*
 * AP 2.7 c. Les deux rouges viennent du theme, et ils ne sont pas le meme.
 *
 * L'icone d'alerte se pose SUR la feuille : c'est `colors.danger`, le rouge
 * lisible sur une surface -- sombre en theme clair, eclairci en theme sombre. Le
 * rouge sombre ecrit en dur ne donnait que 2,3:1 sur `colors.elevated` du theme
 * sombre : un rouge sombre sur un fond sombre, invisible.
 *
 * Le bouton plein, lui, EST le rouge : son fond est `colors.danger` et son texte
 * `colors.background`, parce que du blanc sur le `danger` du theme sombre ne
 * donne que 2,8:1. Avec `colors.background` on obtient 5,9:1 en clair et 6,7:1
 * en sombre.
 */

export interface ConfirmDeleteSheetHandle {
  present: (postId: string) => void;
  dismiss: () => void;
}

export interface ConfirmDeleteSheetProps {
  onConfirm: (postId: string) => void;
}

/**
 * Confirmation de suppression, en feuille.
 *
 * <p>Une feuille et non un {@code Alert} : le Feed ouvre déjà toutes ses
 * actions en feuille, et un {@code Alert} natif est la seule surface de
 * l'application qui ne suive ni le thème sombre ni les rayons de la charte. Le
 * geste reste réversible jusqu'au dernier bouton.</p>
 */
export const ConfirmDeleteSheet = forwardRef<ConfirmDeleteSheetHandle, ConfirmDeleteSheetProps>(
  function ConfirmDeleteSheet({ onConfirm }, ref) {
  const translate = useTypedT();
    const colors = useThemeStore((state) => state.colors);
    const sheetRef = useRef<BottomSheetModal>(null);
    const [postId, setPostId] = useState<string | null>(null);

    useImperativeHandle(ref, () => ({
      present: (nextPostId: string) => {
        setPostId(nextPostId);
        sheetRef.current?.present();
      },
      dismiss: () => sheetRef.current?.dismiss(),
    }), []);

    const renderBackdrop = useCallback((props: BottomSheetBackdropProps) => (
      <BottomSheetBackdrop {...props} appearsOnIndex={0} disappearsOnIndex={-1} pressBehavior="close" opacity={0.4} />
    ), []);

    return (
      <BottomSheetModal
        ref={sheetRef}
        enableDynamicSizing
        enablePanDownToClose
        onDismiss={() => setPostId(null)}
        backdropComponent={renderBackdrop}
        handleIndicatorStyle={{ backgroundColor: colors.textMuted }}
        backgroundStyle={{ backgroundColor: colors.surfaceElevated, borderTopLeftRadius: SHEET_RADIUS, borderTopRightRadius: SHEET_RADIUS }}
      >
        <BottomSheetView>
          <View className="px-4 pb-8 pt-2">
            <View className="mb-3 flex-row items-start">
              <View className="pt-0.5">
                <Icon library="feather" name="alert-triangle" size={20} color={colors.danger} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-[16px] font-extrabold" style={{ color: colors.text }}>
                  {translate('feed.deleteThisPost')}
                </Text>
                <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>
                  {translate('feed.thisWillPermanentlyRemoveThePostFrom')}
                </Text>
              </View>
            </View>

            <TouchableOpacity
              onPress={() => {
                const target = postId;
                sheetRef.current?.dismiss();
                if (target) onConfirm(target);
              }}
              className="mb-2 min-h-12 items-center justify-center rounded-xl py-3"
              style={{ backgroundColor: colors.danger }}
              accessibilityRole="button"
              accessibilityLabel={translate('feed.deletePost')}
            >
              <Text className="text-sm font-extrabold" style={{ color: colors.background }}>{translate('common.delete')}</Text>
            </TouchableOpacity>

            <TouchableOpacity
              onPress={() => sheetRef.current?.dismiss()}
              className="min-h-12 items-center justify-center rounded-xl py-3"
              style={{ backgroundColor: colors.elevated }}
              accessibilityRole="button"
              accessibilityLabel={translate('common.cancel')}
            >
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('common.cancel')}</Text>
            </TouchableOpacity>
          </View>
        </BottomSheetView>
      </BottomSheetModal>
    );
  },
);
