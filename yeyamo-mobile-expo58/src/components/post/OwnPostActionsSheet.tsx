import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Modal, Pressable, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { ownPostActions, type OwnPostActionKey, type OwnPostMenuState } from '@/features/post/own-post-actions';

/**
 * Le menu « ⋯ » de SA publication, sur la page de détail (C6c P1).
 *
 * <p>Les options et leur ordre viennent de `ownPostActions`, partagé avec la
 * carte du fil : les deux écrans montrent exactement le même menu. Chaque
 * option est implémentée de bout en bout — aucune n'ouvre sur du vide.</p>
 *
 * <p>Couleurs plates, rayon 12 au minimum, rouge #EF4444 pour la seule action
 * destructrice, qui reste en dernier.</p>
 */

/*
 * AP 2.7 c. Plus de rouge ecrit a la main : le jeton `colors.danger` suit le theme.
 *
 * Le defaut, trouve d'abord au menu « ... » des stories puis cherche partout : le
 * rouge de marque (`colors.primary`) pose sur `colors.elevated` ne donne que
 * 4,0:1 en theme sombre, sous les 4,5:1 de `accessibility.ts:14`. Le jeton
 * `colors.danger` existe pour ca -- 5,5:1 en clair, 5,3:1 en sombre sur la meme
 * surface -- et une constante de module ne peut pas changer avec le theme.
 */

export interface OwnPostActionsSheetProps {
  visible: boolean;
  state: OwnPostMenuState;
  busy?: boolean;
  onClose: () => void;
  onAction: (key: OwnPostActionKey) => void;
}

export function OwnPostActionsSheet({ visible, state, busy = false, onClose, onAction }: OwnPostActionsSheetProps) {
  const translate = useTypedT();
  const colors = useThemeStore((theme) => theme.colors);
  const actions = ownPostActions(state);

  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0 bg-black/45" onPress={onClose} accessibilityLabel={translate('chat.closeMenu')} />
        <SafeAreaView edges={['bottom']} className="overflow-hidden rounded-t-3xl" style={{ backgroundColor: colors.surfaceElevated }}>
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full" style={{ backgroundColor: colors.textMuted }} />
          </View>

          <View className="px-4 pb-4">
            {actions.map((action) => {
              const color = action.tone === 'destructive' ? colors.danger : colors.text;
              const inactive = action.disabled === true || busy;
              return (
                <TouchableOpacity
                  key={action.key}
                  onPress={() => onAction(action.key)}
                  disabled={inactive}
                  activeOpacity={0.75}
                  className="mt-2 min-h-12 flex-row items-center gap-3 rounded-xl px-4 py-3"
                  style={{ backgroundColor: colors.elevated, opacity: inactive ? 0.5 : 1 }}
                  accessibilityRole="button"
                  accessibilityLabel={action.label}
                  accessibilityState={{ disabled: inactive }}
                >
                  {busy
                    ? <ActivityIndicator color={color} />
                    : <Feather name={action.icon as never} size={18} color={inactive ? colors.textMuted : color} />}
                  <Text className="flex-1 text-sm font-semibold" style={{ color: inactive ? colors.textMuted : color }}>
                    {action.label}
                  </Text>
                </TouchableOpacity>
              );
            })}

            <TouchableOpacity
              onPress={onClose}
              disabled={busy}
              activeOpacity={0.75}
              className="mt-2 min-h-12 items-center justify-center rounded-xl px-4 py-3"
              style={{ backgroundColor: colors.elevated }}
              accessibilityRole="button"
              accessibilityLabel={translate('common.cancel')}
            >
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('common.cancel')}</Text>
            </TouchableOpacity>
          </View>
        </SafeAreaView>
      </View>
    </Modal>
  );
}
