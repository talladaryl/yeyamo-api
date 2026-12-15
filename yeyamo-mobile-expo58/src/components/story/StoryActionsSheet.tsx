import { ActivityIndicator, Modal, Pressable, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';

/**
 * Le menu « ⋯ » de la visionneuse de story (C6b-2 S1).
 *
 * <p>Deux jeux d'options, jamais mélangés : sa propre story se supprime, celle
 * d'un autre se met en sourdine ou se signale. Chaque option listée ici est
 * implémentée de bout en bout — aucune n'ouvre sur du vide.</p>
 *
 * <p>Fond sombre et plat, comme la feuille de signalement du fil : la
 * visionneuse est noire, une feuille claire y serait un éclair.</p>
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

const DESTRUCTIVE = '#EF4444';

export function StoryActionsSheet({
  visible, isOwnStory, authorName, busy = false, onClose, onDelete, onMute, onReport,
}: StoryActionsSheetProps) {
  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0 bg-black/45" onPress={onClose} accessibilityLabel="Fermer le menu" />
        <SafeAreaView edges={['bottom']} className="overflow-hidden rounded-t-[28px] bg-[#191919]">
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full bg-white/30" />
          </View>

          <View className="px-4 pb-4">
            {isOwnStory ? (
              <SheetAction
                icon="trash-2"
                label="Supprimer la story"
                color={DESTRUCTIVE}
                busy={busy}
                onPress={onDelete}
              />
            ) : (
              <>
                <SheetAction icon="volume-x" label={`Mettre en sourdine ${authorName}`} onPress={onMute} busy={busy} />
                <SheetAction icon="flag" label="Signaler la story" onPress={onReport} />
              </>
            )}
            <TouchableOpacity
              onPress={onClose}
              disabled={busy}
              activeOpacity={0.75}
              className="mt-2 min-h-12 items-center justify-center rounded-xl bg-white/[0.07] px-4 py-3"
              accessibilityRole="button"
              accessibilityLabel="Annuler"
            >
              <Text className="text-sm font-semibold text-white">Annuler</Text>
            </TouchableOpacity>
          </View>
        </SafeAreaView>
      </View>
    </Modal>
  );
}

function SheetAction({ icon, label, color = '#FFFFFF', busy = false, onPress }: {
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
      className="mt-2 min-h-12 flex-row items-center gap-3 rounded-xl bg-white/[0.07] px-4 py-3"
      style={{ opacity: busy ? 0.5 : 1 }}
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
