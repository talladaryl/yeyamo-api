import { useTypedT } from '@/features/language/useT';
import { useMemo, useState } from 'react';
import { Modal, Pressable, ScrollView, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Feather } from '@expo/vector-icons';
import { ConversationAvatar } from '@/components/chat/ConversationAvatar';
import { useThemeStore } from '@/features/theme/theme.store';
import type { Conversation } from '@/features/chat/types';
import type { EntityId } from '@/types/api.types';

/**
 * Vers quelles conversations transférer un message (C6c G4).
 *
 * <p>Une ou plusieurs, avec recherche. Les conversations où l'envoi est
 * restreint pour cette personne ne sont pas proposées : le serveur les refuserait
 * avec `SEND_RESTRICTED`, et le transfert entier échouerait. Mieux vaut ne pas
 * les offrir que les offrir puis les refuser.</p>
 */

export interface ForwardTargetsSheetProps {
  visible: boolean;
  conversations: Conversation[];
  /** La conversation d'origine : on n'y transfère pas un message qui en vient. */
  excludeConversationId: EntityId;
  /** Vrai quand cette personne peut écrire dans cette conversation. */
  canSendIn: (conversation: Conversation) => boolean;
  busy?: boolean;
  onClose: () => void;
  onConfirm: (conversationIds: EntityId[]) => void;
}

export function ForwardTargetsSheet({
  visible, conversations, excludeConversationId, canSendIn, busy = false, onClose, onConfirm,
}: ForwardTargetsSheetProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const [search, setSearch] = useState('');
  const [selected, setSelected] = useState<string[]>([]);

  const targets = useMemo(() => {
    const needle = search.trim().toLowerCase();
    return conversations
      .filter((conversation) => String(conversation.id) !== String(excludeConversationId))
      .filter(canSendIn)
      .filter((conversation) => {
        if (!needle) return true;
        const label = conversation.type === 'group'
          ? conversation.group_name ?? ''
          : conversation.participant?.display_name ?? '';
        return label.toLowerCase().includes(needle);
      })
      .slice(0, 30);
  }, [canSendIn, conversations, excludeConversationId, search]);

  const toggle = (id: string) => setSelected((current) =>
    current.includes(id) ? current.filter((value) => value !== id) : [...current, id]);

  const close = () => { setSearch(''); setSelected([]); onClose(); };

  return (
    <Modal visible={visible} transparent animationType="slide" statusBarTranslucent onRequestClose={close}>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0 bg-black/45" onPress={close} accessibilityLabel={translate('common.close')} />
        <SafeAreaView edges={['bottom']} className="max-h-[80%] overflow-hidden rounded-t-3xl" style={{ backgroundColor: colors.surfaceElevated }}>
          <View className="items-center pb-2 pt-3">
            <View className="h-1 w-11 rounded-full" style={{ backgroundColor: colors.textMuted }} />
          </View>

          <View className="px-4 pb-2">
            <Text className="text-base font-bold" style={{ color: colors.text }}>{translate('chat.forwardTo')}</Text>
            <View className="mt-2 flex-row items-center gap-2 rounded-xl px-3 py-2" style={{ backgroundColor: colors.elevated }}>
              <Feather name="search" size={16} color={colors.textMuted} />
              <TextInput
                value={search}
                onChangeText={setSearch}
                placeholder={translate('chat.searchConversations')}
                placeholderTextColor={colors.textMuted}
                className="flex-1 text-sm"
                style={{ color: colors.text, minHeight: 36 }}
                accessibilityLabel={translate('chat.searchConversations')}
              />
            </View>
          </View>

          <ScrollView className="px-4" keyboardShouldPersistTaps="handled">
            {targets.length ? targets.map((conversation) => {
              const id = String(conversation.id);
              const label = conversation.type === 'group'
                ? conversation.group_name ?? translate('experiences.group')
                : conversation.participant?.display_name ?? translate('chat.accountUnavailable');
              const chosen = selected.includes(id);
              return (
                <TouchableOpacity
                  key={id}
                  onPress={() => toggle(id)}
                  activeOpacity={0.75}
                  className="mt-2 min-h-14 flex-row items-center gap-3 rounded-xl px-3 py-2"
                  style={{ backgroundColor: colors.elevated }}
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: chosen }}
                  accessibilityLabel={label}
                >
                  <ConversationAvatar conversation={conversation} size={38} />
                  <Text className="flex-1 text-sm font-semibold" numberOfLines={1} style={{ color: colors.text }}>{label}</Text>
                  <Feather name={chosen ? 'check-square' : 'square'} size={20} color={chosen ? colors.primary : colors.textMuted} />
                </TouchableOpacity>
              );
            }) : (
              <Text className="mt-4 text-center text-sm" style={{ color: colors.textSecondary }}>
                {translate('chat.noConversationsAvailable')}
              </Text>
            )}
            <View className="h-3" />
          </ScrollView>

          <View className="px-4 pb-4 pt-2">
            <TouchableOpacity
              onPress={() => { const chosen = [...selected]; setSearch(''); setSelected([]); onConfirm(chosen); }}
              disabled={!selected.length || busy}
              activeOpacity={0.8}
              className="min-h-12 items-center justify-center rounded-xl px-4 py-3"
              style={{ backgroundColor: selected.length && !busy ? colors.primary : colors.elevated }}
              accessibilityRole="button"
              accessibilityLabel={translate('chat.forward')}
            >
              <Text className="text-sm font-bold" style={{ color: selected.length && !busy ? '#FFFFFF' : colors.textMuted }}>
                {selected.length > 1 ? translate('chat.forwardV0', { v0: String(selected.length) }) : translate('chat.forward')}
              </Text>
            </TouchableOpacity>
          </View>
        </SafeAreaView>
      </View>
    </Modal>
  );
}
