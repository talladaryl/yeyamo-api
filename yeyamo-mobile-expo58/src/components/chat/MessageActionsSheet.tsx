import { useTypedT } from '@/features/language/useT';
import { useEffect, useState } from 'react';
import { Modal, Pressable, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  messageActionWindow,
  messageActions,
  WINDOW_EXPIRED_MESSAGE,
  type MessageActionKey,
} from '@/features/chat/message-actions';

/**
 * L'appui long sur un message (C6c G4).
 *
 * <p>Les options et leur ordre viennent de `features/chat/message-actions.ts`,
 * partagé avec les tests. « Modifier » et « Supprimer pour tous » restent
 * visibles au-delà de soixante secondes et deviennent GRISÉES : les masquer
 * ferait croire qu'elles n'ont jamais existé.</p>
 *
 * <p>La feuille se réévalue chaque seconde tant qu'elle est ouverte : si elle
 * reste affichée pendant que le délai s'écoule, l'option se grise sous les yeux
 * plutôt que de mener à un refus.</p>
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

export interface MessageActionsSheetProps {
  visible: boolean;
  /** `sentAt` du serveur : c'est lui qui donne le délai. */
  sentAt?: string | null;
  /** Décalage estimé entre l'horloge du téléphone et celle du serveur. */
  clockOffsetMs: number;
  isOwn: boolean;
  hasText: boolean;
  isDeleted: boolean;
  canPin: boolean;
  isPinned: boolean;
  /** Message du serveur à afficher, après un refus. */
  notice?: string | null;
  onClose: () => void;
  onAction: (key: MessageActionKey) => void;
}

export function MessageActionsSheet({
  visible, sentAt, clockOffsetMs, isOwn, hasText, isDeleted, canPin, isPinned, notice,
  onClose, onAction,
}: MessageActionsSheetProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const [tick, setTick] = useState(0);

  // Une seconde de battement, uniquement pendant que la feuille est ouverte.
  useEffect(() => {
    if (!visible) return;
    const timer = setInterval(() => setTick((value) => value + 1), 1000);
    return () => clearInterval(timer);
  }, [visible]);

  const window = messageActionWindow({ sentAt, offsetMs: clockOffsetMs });
  const actions = messageActions({ isOwn, hasText, isDeleted, canPin, isPinned, expired: window.expired });
  const seconds = Math.ceil(window.remainingMs / 1000);

  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0 bg-black/45" onPress={onClose} accessibilityLabel={translate('chat.closeMenu')} />
        <SafeAreaView edges={['bottom']} className="overflow-hidden rounded-t-3xl" style={{ backgroundColor: colors.surfaceElevated }}>
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full" style={{ backgroundColor: colors.textMuted }} />
          </View>

          <View className="px-4 pb-4" key={tick}>
            {notice ? (
              <View className="mb-1 rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
                <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>{notice}</Text>
              </View>
            ) : null}

            {actions.map((action) => {
              const color = action.tone === 'destructive' ? colors.danger : colors.text;
              const inactive = action.disabled === true;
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
                  <Feather name={action.icon as never} size={18} color={inactive ? colors.textMuted : color} />
                  <Text className="flex-1 text-sm font-semibold" style={{ color: inactive ? colors.textMuted : color }}>
                    {action.label}
                  </Text>
                  {/* Le temps qu'il reste, sur les deux options qui en dépendent. */}
                  {!inactive && isOwn && (action.key === 'edit' || action.key === 'delete-for-all') ? (
                    <Text className="text-xs" style={{ color: colors.textSecondary }}>{seconds} s</Text>
                  ) : null}
                </TouchableOpacity>
              );
            })}

            {window.expired && isOwn && !isDeleted ? (
              <Text className="mt-2 px-1 text-xs" style={{ color: colors.textSecondary }}>{WINDOW_EXPIRED_MESSAGE}</Text>
            ) : null}

            <TouchableOpacity
              onPress={onClose}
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
