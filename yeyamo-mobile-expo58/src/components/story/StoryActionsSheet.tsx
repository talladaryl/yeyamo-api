import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Modal, Pressable, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';
import { themeColors } from '@/constants/theme';

/**
 * Le menu « ⋯ » de la visionneuse de story (C6b-2 S1).
 *
 * <p>Deux jeux d'options, jamais mélangés : sa propre story se supprime, celle
 * d'un autre se met en sourdine ou se signale. Chaque option listée ici est
 * implémentée de bout en bout — aucune n'ouvre sur du vide.</p>
 *
 * <p>Fond sombre et plat, comme la feuille de signalement du fil : la
 * visionneuse est noire, une feuille claire y serait un éclair.</p>
 *
 * <p><strong>AP 2.7 c — le contraste, et d'où viennent les couleurs.</strong>
 * Cette feuille portait six couleurs écrites à la main : un gris presque noir
 * pour le fond, {@code bg-white/[0.07]} pour les rangées, du blanc pur pour le
 * texte et le rouge de la marque pour l'action destructrice. La dernière était
 * sous le seuil : ce rouge sur la rangée réellement composée — le fond éclairci
 * de 7 % de blanc — donne <strong>3,8:1</strong>, alors que WCAG AA demande
 * 4,5:1 pour du texte courant (`accessibility.ts:14`). Le rouge vif de la marque
 * n'est tout simplement pas lisible sur un fond presque noir.</p>
 *
 * <p>Les couleurs viennent maintenant des jetons, et de la palette SOMBRE en
 * particulier : la visionneuse est noire quel que soit le thème de l'appareil,
 * donc prendre `colors` du magasin donnerait une feuille claire sur un écran noir
 * pour la moitié des gens. `themeColors.dark.danger` donne <strong>5,3:1</strong>
 * sur `themeColors.dark.elevated`, et le texte courant 13,6:1. Aucun dégradé,
 * aucun emoji, rayon 28.</p>
 */

export interface StoryActionsSheetProps {
  visible: boolean;
  isOwnStory: boolean;
  /** Le nom affiché de l'auteur, pour le libellé de la sourdine. */
  authorName: string;
  busy?: boolean;
  onClose: () => void;
  onDelete: () => void;
  onMute: () => void;
  onReport: () => void;
}

/**
 * La palette de la feuille : sombre, parce que la visionneuse l'est toujours.
 *
 * <p>Un seul endroit, pour que le contraste se vérifie d'un coup d'œil et que le
 * harnais puisse le calculer sur les mêmes valeurs que l'écran.</p>
 */
const SHEET = {
  surface: themeColors.dark.surface,
  row: themeColors.dark.elevated,
  text: themeColors.dark.text,
  muted: themeColors.dark.textMuted,
  danger: themeColors.dark.danger,
  scrim: themeColors.dark.overlay,
} as const;

export function StoryActionsSheet({
  visible, isOwnStory, authorName, busy = false, onClose, onDelete, onMute, onReport,
}: StoryActionsSheetProps) {
  const translate = useTypedT();
  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable
          className="absolute inset-0"
          style={{ backgroundColor: SHEET.scrim }}
          onPress={onClose}
          accessibilityLabel={translate('chat.closeMenu')}
        />
        <SafeAreaView
          edges={['bottom']}
          className="overflow-hidden rounded-t-[28px]"
          style={{ backgroundColor: SHEET.surface }}
        >
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full" style={{ backgroundColor: SHEET.muted }} />
          </View>

          <View className="px-4 pb-4">
            {isOwnStory ? (
              <SheetAction
                icon="trash-2"
                label={translate('stories.deleteStory')}
                color={SHEET.danger}
                busy={busy}
                onPress={onDelete}
              />
            ) : (
              <>
                <SheetAction icon="volume-x" label={translate('stories.muteV0', { v0: String(authorName) })} onPress={onMute} busy={busy} />
                <SheetAction icon="flag" label={translate('stories.reportStory')} onPress={onReport} />
              </>
            )}
            <TouchableOpacity
              onPress={onClose}
              disabled={busy}
              activeOpacity={0.75}
              className="mt-2 min-h-12 items-center justify-center rounded-xl px-4 py-3"
              style={{ backgroundColor: SHEET.row }}
              accessibilityRole="button"
              accessibilityLabel={translate('common.cancel')}
            >
              <Text className="text-sm font-semibold" style={{ color: SHEET.text }}>{translate('common.cancel')}</Text>
            </TouchableOpacity>
          </View>
        </SafeAreaView>
      </View>
    </Modal>
  );
}

function SheetAction({ icon, label, color = SHEET.text, busy = false, onPress }: {
  icon: string;
  label: string;
  color?: string;
  busy?: boolean;
  onPress: () => void;
}) {
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={busy}
      activeOpacity={0.75}
      className="mt-2 min-h-12 flex-row items-center gap-3 rounded-xl px-4 py-3"
      style={{ backgroundColor: SHEET.row, opacity: busy ? 0.5 : 1 }}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ busy }}
    >
      {busy
        ? <ActivityIndicator color={color} />
        : <Feather name={icon as never} size={18} color={color} />}
      <Text className="flex-1 text-sm font-semibold" style={{ color }}>{label}</Text>
    </TouchableOpacity>
  );
}
