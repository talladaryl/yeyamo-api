import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Modal, Pressable, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { groupMemberActions } from '@/features/chat/group-member-actions';

/**
 * L'appui long sur un membre d'un groupe (C6c G2).
 *
 * <p>Deux jeux d'options, décidés par le serveur et seulement reflétés ici : le
 * créateur et les administrateurs peuvent retirer ou bloquer, les autres ne
 * voient que « Voir le profil ». Le créateur n'est jamais retirable ni
 * blocable, et personne ne s'applique ces actions à soi-même — pour partir,
 * « Quitter le groupe » existe, et il transfère la propriété au passage.</p>
 *
 * <p>Même feuille plate que les autres menus du produit : rayon 12, aucun
 * dégradé, rouge #EF4444 pour les deux actions destructrices.</p>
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

export interface GroupMemberActionsSheetProps {
  visible: boolean;
  /** Le nom affiché du membre, pour le titre de la feuille. */
  memberName: string;
  /** Vrai quand le porteur administre le groupe (créateur ou administrateur). */
  canAdminister: boolean;
  /** Vrai quand ce membre est le créateur : intouchable. */
  isOwner: boolean;
  /** Vrai quand c'est le porteur lui-même. */
  isSelf: boolean;
  /** Faux quand le profil n'est pas joignable : compte supprimé, profil non résolu. */
  canOpenProfile: boolean;
  busy?: boolean;
  onClose: () => void;
  onOpenProfile: () => void;
  onRemove: () => void;
  onBlock: () => void;
}

export function GroupMemberActionsSheet({
  visible, memberName, canAdminister, isOwner, isSelf, canOpenProfile, busy = false,
  onClose, onOpenProfile, onRemove, onBlock,
}: GroupMemberActionsSheetProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  // Les options et leur ordre viennent d'un seul endroit, partagé avec les tests.
  const actions = groupMemberActions({ canAdminister, isOwner, isSelf, canOpenProfile });
  const press: Record<string, () => void> = { profile: onOpenProfile, remove: onRemove, block: onBlock };

  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={onClose}>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0 bg-black/45" onPress={onClose} accessibilityLabel={translate('chat.closeMenu')} />
        <SafeAreaView edges={['bottom']} className="overflow-hidden rounded-t-3xl" style={{ backgroundColor: colors.surfaceElevated }}>
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full" style={{ backgroundColor: colors.textMuted }} />
          </View>

          <View className="px-4 pb-4">
            <Text className="mb-1 px-1 text-sm font-bold" numberOfLines={1} style={{ color: colors.text }}>{memberName}</Text>

            {canOpenProfile ? null : (
              <View className="mt-2 min-h-12 flex-row items-center gap-3 rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
                <Feather name="user-x" size={18} color={colors.textMuted} />
                <Text className="flex-1 text-sm font-semibold" style={{ color: colors.textMuted }}>{translate('profile.profileUnavailable')}</Text>
              </View>
            )}

            {actions.map((action) => (
              <Row
                key={action.key}
                icon={action.icon}
                label={action.label}
                color={action.tone === 'destructive' ? colors.danger : colors.text}
                background={colors.elevated}
                busy={action.tone === 'destructive' ? busy : false}
                onPress={press[action.key]}
              />
            ))}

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

function Row({ icon, label, color, background, busy = false, onPress }: {
  icon: string; label: string; color: string; background: string; busy?: boolean; onPress: () => void;
}) {
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={busy}
      activeOpacity={0.75}
      className="mt-2 min-h-12 flex-row items-center gap-3 rounded-xl px-4 py-3"
      style={{ backgroundColor: background, opacity: busy ? 0.5 : 1 }}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ busy }}
    >
      {busy ? <ActivityIndicator color={color} /> : <Feather name={icon as never} size={18} color={color} />}
      <Text className="flex-1 text-sm font-semibold" style={{ color }}>{label}</Text>
    </TouchableOpacity>
  );
}
