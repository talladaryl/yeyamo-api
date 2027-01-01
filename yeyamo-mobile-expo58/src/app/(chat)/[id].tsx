import { useTypedT } from '@/features/language/useT';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Alert,
  FlatList,
  KeyboardAvoidingView,
  Platform,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatDayHeader, isSameLocalDay } from '@/utils/datetime';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { ConversationAvatar } from '@/components/chat/ConversationAvatar';
import { MessageBubble } from '@/components/chat/MessageBubble';
import {
  useChatMessages,
  useConversations,
  useMarkConversationRead,
  useMessageActions,
  usePinnedMessages,
  useSendMessage,
} from '@/features/chat/useChat';
import * as Haptics from 'expo-haptics';
import * as Clipboard from 'expo-clipboard';
import { MessageActionsSheet } from '@/components/chat/MessageActionsSheet';
import { ForwardTargetsSheet } from '@/components/chat/ForwardTargetsSheet';
import {
  estimateServerClockOffsetMs,
  messageActionWindow,
  type MessageActionKey,
} from '@/features/chat/message-actions';
import { getUserMessage } from '@/services/api/errors';
import { useAuthStore } from '@/features/auth/auth.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useChatStore, type ChatWallpaper } from '@/features/chat/chat.store';
import type { ChatMessage } from '@/features/chat/types';
import { traceMessageRuntime } from '@/features/social/social.runtime-trace';

/**
 * T2-A 2.2. Le texte affiché à la place de la saisie quand un blocage s'applique.
 *
 * <p>Volontairement NEUTRE et identique dans les deux sens : il ne dit jamais
 * lequel des deux comptes a bloqué l'autre.</p>
 */

function messageSendError(translate: ReturnType<typeof useTypedT>, error: unknown): string {
  const apiError = error as { status?: number; code?: string } | null;
  if (apiError?.code === 'MESSAGING_BLOCKED') return translate('chat.exchangeBlocked');
  if (apiError?.status === 401) return translate('chat.yourSessionExpiredSignInAndTry');
  if (apiError?.status === 403) return translate('chat.youNoLongerHaveAccessToThis');
  if (apiError?.status === 404 || apiError?.code === 'CONVERSATION_NOT_FOUND') return translate('chat.thisConversationNoLongerExists');
  if (apiError?.status === 422 || apiError?.status === 400) return translate('chat.thisMessageCantBeSentInIts');
  if (!apiError?.status) return translate('notifications.retry');
  return translate('chat.theServerRejectedYourMessageTryAgain');
}

export default function ChatScreen() {
  const translate = useTypedT();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const currentUser = useAuthStore((state) => state.user);
  const insets = useSafeAreaInsets();
  const conversationId = id;
  const [draft, setDraft] = useState('');
  /**
   * T2-A 2.2. Vrai dès que le serveur a refusé un envoi pour cause de blocage.
   *
   * <p>La conversation reste lisible — rien n'est masqué — et seule la saisie
   * est remplacée par la raison. L'état vient du serveur, jamais d'une
   * supposition locale : c'est lui qui détient la règle.</p>
   */
  const [blockedExchange, setBlockedExchange] = useState(false);
  const [replyTo, setReplyTo] = useState<ChatMessage | null>(null);
  const listRef = useRef<FlatList<ChatMessage>>(null);
  const initialScrollDone = useRef(false);
  const lastMarkedRead = useRef<string | null>(null);
  const wallpaper = useChatStore((state) => state.preferences[conversationId]?.wallpaper ?? 'default');
  const wallpaperColors: Record<ChatWallpaper, string> = {
    default: colors.background,
    sand: '#FFF4DD',
    ocean: '#DDF3FA',
    forest: '#E3F1E5',
    rose: '#FCE7EC',
    midnight: '#161C2B',
  };

  const { data: conversations = [], isLoading: isConversationLoading } = useConversations();
  const conversation = conversations.find((item) => String(item.id) === conversationId);
  const { query, realtimeMessages } = useChatMessages(conversationId);
  const { mutateAsync: sendMessage, isPending: isSending } = useSendMessage();
  const { mutate: markRead } = useMarkConversationRead();
  /*
   * C6c G3 et G4. Les actions sur un message, le bandeau des épinglés, et la
   * restriction d'envoi. Toutes les règles sont au serveur : l'interface grise,
   * masque ou affiche, mais ne décide rien.
   */
  const { pin, hide, edit: editMessage, deleteForEveryone, forward } = useMessageActions(conversationId);
  const pinned = usePinnedMessages(conversationId);
  const [actionMessage, setActionMessage] = useState<ChatMessage | null>(null);
  const [actionNotice, setActionNotice] = useState<string | null>(null);
  const [forwardMessage, setForwardMessage] = useState<ChatMessage | null>(null);
  const [editing, setEditing] = useState<ChatMessage | null>(null);
  const [pinnedCursor, setPinnedCursor] = useState(0);

  const messages = useMemo<ChatMessage[]>(() => {
    const pagedMessages = query.data?.pages.flatMap((page) => page.data) ?? [];
    const knownIds = new Set(pagedMessages.map((message) => message.id));
    const freshMessages = realtimeMessages.filter((message) => !knownIds.has(message.id));
    return [...pagedMessages, ...freshMessages].sort(
      (left, right) => new Date(left.created_at).getTime() - new Date(right.created_at).getTime(),
    );
  }, [query.data, realtimeMessages]);

  useEffect(() => {
    const latestIncoming = [...messages].reverse().find(
      (message) => String(message.sender.id) !== String(currentUser?.id),
    );
    if (!latestIncoming || lastMarkedRead.current === String(latestIncoming.id)) return;
    lastMarkedRead.current = String(latestIncoming.id);
    markRead({ conversationId, messageId: latestIncoming.id });
  }, [conversationId, currentUser?.id, markRead, messages]);

  useEffect(() => {
    if (!messages.length || initialScrollDone.current) return;
    initialScrollDone.current = true;
    requestAnimationFrame(() => listRef.current?.scrollToEnd({ animated: false }));
  }, [messages.length]);

  useEffect(() => {
    if (!conversation) return;
    traceMessageRuntime('MESSAGE_CONVERSATION_OPEN', {
      conversationId: String(conversation.id),
      viewerAuthUserId: currentUser?.id ?? null,
      peerAuthUserId: conversation.participant?.id ?? null,
    });
  }, [conversation, currentUser?.id]);

  const isGroup = conversation?.type === 'group';
  /*
   * C6c G4. Le décalage entre l'horloge du téléphone et celle du serveur, estimé
   * à partir de la date du dernier message reçu. Sans lui, un téléphone en
   * avance grise « Modifier » dès l'envoi et un téléphone en retard laisse
   * tenter un geste déjà refusé.
   */
  const clockOffsetMs = useMemo(() => {
    const newest = messages[messages.length - 1];
    return newest ? estimateServerClockOffsetMs(newest.created_at) : 0;
  }, [messages]);
  const viewerRole = currentUser?.id == null
    ? 'MEMBER'
    : conversation?.member_roles?.[String(currentUser.id)]
      ?? (String(currentUser.id) === String(conversation?.owner_id) ? 'OWNER' : 'MEMBER');
  const administers = viewerRole === 'OWNER' || viewerRole === 'ADMIN';
  // Groupe : le créateur et les administrateurs épinglent. Conversation directe :
  // les deux personnes, parce qu'elle leur appartient autant l'une qu'à l'autre.
  const canPin = isGroup ? administers : true;
  // C6c G3. La saisie est remplacée quand seuls les administrateurs écrivent.
  const sendRestricted = isGroup && conversation?.send_policy === 'ADMINS_ONLY' && !administers;
  const pinnedMessages = pinned.data ?? [];
  const pinnedHighlight = pinnedMessages.length
    ? pinnedMessages[pinnedCursor % pinnedMessages.length]
    : null;

  /** Fait défiler la liste jusqu'à un message, s'il est déjà chargé. */
  const scrollToMessage = useCallback((messageId: string) => {
    const index = messages.findIndex((message) => String(message.id) === String(messageId));
    if (index >= 0) listRef.current?.scrollToIndex({ index, animated: true, viewPosition: 0.5 });
  }, [messages]);

  /** L'appui long sur un message : vibration légère, puis la feuille. */
  const openMessageActions = useCallback((message: ChatMessage) => {
    void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light);
    setActionNotice(null);
    setActionMessage(message);
  }, []);

  /**
   * Chaque action, branchée de bout en bout (C6c G4).
   *
   * <p>Un refus du serveur n'est pas masqué : la phrase du délai s'affiche dans
   * la feuille, et l'option se grise avec le prochain calcul.</p>
   */
  const handleMessageAction = useCallback((key: MessageActionKey) => {
    const target = actionMessage;
    if (!target) return;
    const messageId = String(target.id);
    const refused = (error: unknown) => {
      const message = getUserMessage(error);
      setActionNotice(message || translate('chat.expiredWindow'));
      setActionMessage(target);
    };
    switch (key) {
      case 'copy':
        void Clipboard.setStringAsync(target.body ?? '');
        setActionMessage(null);
        return;
      case 'forward':
        setActionMessage(null);
        setForwardMessage(target);
        return;
      case 'pin':
        setActionMessage(null);
        pin.mutate({ messageId, pinned: !target.pinned_at }, {
          onError: (error: unknown) => {
            // Trois épingles déjà posées : le serveur refuse, et c'est la
            // personne qui décide de remplacer la plus ancienne.
            const message = getUserMessage(error);
            if (!message.toLowerCase().includes('3 messages')) {
              Alert.alert(translate('chat.couldntPin'), message);
              return;
            }
            Alert.alert(translate('chat.replaceTheOldestOne'), translate('chat.threeMessagesAreAlreadyPinnedTheOldest'), [
              { text: translate('common.cancel'), style: 'cancel' },
              {
                text: translate('chat.replace'),
                onPress: () => pin.mutate({ messageId, pinned: true, replaceOldest: true }, {
                  onError: (retryError: unknown) => Alert.alert(translate('chat.couldntPin'), getUserMessage(retryError)),
                }),
              },
            ]);
          },
        });
        return;
      case 'edit':
        setActionMessage(null);
        setEditing(target);
        setDraft(target.body ?? '');
        return;
      case 'delete-for-me':
        setActionMessage(null);
        hide.mutate(messageId, {
          onError: (error: unknown) => Alert.alert(translate('chat.couldntDelete'), getUserMessage(error)),
        });
        return;
      case 'delete-for-all':
        setActionMessage(null);
        Alert.alert(translate('chat.deleteForEveryone'), translate('chat.everyoneWillSeeThisMessageWasDeleted'), [
          { text: translate('common.cancel'), style: 'cancel' },
          {
            text: translate('common.delete'),
            style: 'destructive',
            onPress: () => deleteForEveryone.mutate(messageId, { onError: refused }),
          },
        ]);
    }
  }, [translate, actionMessage, deleteForEveryone, hide, pin]);
  const displayName = isGroup
    ? conversation?.group_name ?? translate('experiences.group')
    : conversation?.participant?.display_name ?? translate('chat.accountUnavailable');
  // participants excludes the viewer, so its length is one short for a group.
  // member_count is the server-side COUNT of active members.
  const memberTotal = conversation?.member_count ?? ((conversation?.participants.length ?? 0) + (isGroup ? 1 : 0));
  const subtitle = isGroup
    ? translate('chat.v0V1Active', { v0: String(memberTotal), v1: String(memberTotal > 1 ? 'membres' : 'membre') })
    : conversation?.type === 'partner'
      ? translate('chat.partnerOnline')
      : translate('chat.online');

  const goBack = () => {
    if (router.canGoBack()) router.back();
    else router.replace('/(tabs)/chats');
  };

  const handleSend = useCallback(async () => {
    const body = draft.trim();
    if (!body || isSending) return;
    /*
     * C6c G4. Le même champ sert à corriger un message : la correction n'est pas
     * un second envoi. Le serveur refuse au-delà de soixante secondes, et son
     * refus est montré tel quel.
     */
    if (editing) {
      const target = editing;
      setEditing(null);
      setDraft('');
      editMessage.mutate({ messageId: String(target.id), body }, {
        onError: (error: unknown) => {
          setEditing(target);
          setDraft(body);
          Alert.alert(translate('chat.couldntUpdate'), getUserMessage(error));
        },
      });
      return;
    }
    traceMessageRuntime('MESSAGE_COMPOSER_SUBMIT', {
      conversationId: String(conversationId),
      messageLength: body.length,
      hasReply: Boolean(replyTo),
    });
    if (replyTo) {
      traceMessageRuntime('MESSAGE_REPLY_REQUEST', {
        conversationId: String(conversationId),
        replyToMessageId: String(replyTo.id),
      });
    }
    try {
      await sendMessage({
        conversation_id: conversationId,
        body,
        reply_to_message_id: replyTo?.id ?? null,
      });
      setDraft('');
      setReplyTo(null);
      if (replyTo) {
        traceMessageRuntime('MESSAGE_REPLY_RESPONSE', {
          conversationId: String(conversationId),
          replyToMessageId: String(replyTo.id),
        });
      }
      requestAnimationFrame(() => listRef.current?.scrollToEnd({ animated: true }));
    } catch (error) {
      traceMessageRuntime('MESSAGE_COMPOSER_ERROR', { conversationId: String(conversationId) });
      /*
       * T2-A 2.2. Un blocage n'est pas une panne : la conversation reste
       * lisible, et c'est la SAISIE qui est remplacée par la raison. Une alerte
       * inviterait à réessayer un envoi qui ne passera jamais.
       */
      if ((error as { code?: string } | null)?.code === 'MESSAGING_BLOCKED') {
        setBlockedExchange(true);
        setDraft('');
        setReplyTo(null);
        return;
      }
      Alert.alert(translate('comments.sendErrorTitle'), messageSendError(translate, error));
    }
  }, [translate, conversationId, draft, editMessage, editing, isSending, replyTo, sendMessage]);

  if (isConversationLoading || !conversation) {
    return (
      <SafeScreen style={{ backgroundColor: colors.background }}>
        <View className="flex-1 items-center justify-center">
          {isConversationLoading ? (
            <ActivityIndicator color={colors.primary} />
          ) : (
            <>
              <Text className="font-semibold" style={{ color: colors.text }}>{translate('chat.conversationNotFound')}</Text>
              <TouchableOpacity onPress={goBack} className="mt-4 rounded-full px-5 py-2" style={{ backgroundColor: colors.primary }}>
                <Text className="font-semibold text-white">{translate('chat.backToMessages')}</Text>
              </TouchableOpacity>
            </>
          )}
        </View>
      </SafeScreen>
    );
  }

  return (
    <SafeScreen style={{ backgroundColor: colors.background }}>
      <View className="h-16 flex-row items-center border-b px-3" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={goBack} className="h-11 w-10 items-center justify-center" accessibilityLabel={translate('common.back')}>
          <Icon name="chevron-back" size={26} color={colors.text} />
        </TouchableOpacity>
        <TouchableOpacity
          onPress={() => router.push(`/(chat)/info/${conversationId}`)}
          className="ml-1 flex-1 flex-row items-center"
          activeOpacity={0.75}
        >
          <ConversationAvatar conversation={conversation} size={42} />
          <View className="ml-3 flex-1">
            <Text className="text-sm font-bold" style={{ color: colors.text }} numberOfLines={1}>{displayName}</Text>
            <Text className="mt-0.5 text-[11px]" style={{ color: colors.textSecondary }} numberOfLines={1}>{subtitle}</Text>
          </View>
        </TouchableOpacity>
        <TouchableOpacity onPress={() => router.push({ pathname: '/(chat)/tools/[section]', params: { section: 'audio', id: String(conversationId) } })} className="h-10 w-10 items-center justify-center" accessibilityLabel={translate('places.call')}>
          <Icon name="call-outline" size={21} color={colors.text} />
        </TouchableOpacity>
        <TouchableOpacity onPress={() => router.push({ pathname: '/(chat)/tools/[section]', params: { section: 'video', id: String(conversationId) } })} className="h-10 w-10 items-center justify-center" accessibilityLabel={translate('chat.videoCall')}>
          <Icon name="videocam-outline" size={22} color={colors.text} />
        </TouchableOpacity>
        <TouchableOpacity
          onPress={() => router.push(`/(chat)/info/${conversationId}`)}
          className="h-10 w-9 items-center justify-center"
          accessibilityLabel={translate('chat.conversationInfo')}
        >
          <Icon name="ellipsis-vertical" size={21} color={colors.text} />
        </TouchableOpacity>
      </View>

      {/* C6c G4. Le dernier message épinglé, en bandeau plat. Un appui fait
          défiler jusqu'à lui ; s'il y en a plusieurs, l'appui suivant passe au
          suivant. */}
      {pinnedHighlight ? (
        <TouchableOpacity
          onPress={() => {
            scrollToMessage(String(pinnedHighlight.id));
            if (pinnedMessages.length > 1) setPinnedCursor((value) => value + 1);
          }}
          activeOpacity={0.8}
          className="min-h-12 flex-row items-center gap-3 border-b px-4 py-2"
          style={{ backgroundColor: colors.elevated, borderColor: colors.border }}
          accessibilityRole="button"
          accessibilityLabel={translate('chat.pinnedMessageV0', { v0: String(pinnedHighlight.body || translate('chat.attachment')) })}
        >
          <Icon library="feather" name="paperclip" size={16} color={colors.textSecondary} />
          <View className="flex-1">
            <Text className="text-[11px] font-bold" style={{ color: colors.textSecondary }}>
              {pinnedMessages.length > 1
                ? translate('chat.pinnedMessageV0V1', { v0: String((pinnedCursor % pinnedMessages.length) + 1), v1: String(pinnedMessages.length) })
                : translate('chat.pinnedMessage')}
            </Text>
            <Text className="text-xs" numberOfLines={1} style={{ color: colors.text }}>
              {pinnedHighlight.body || translate('chat.attachment2')}
            </Text>
          </View>
        </TouchableOpacity>
      ) : null}

      <KeyboardAvoidingView
        className="flex-1"
        style={{ backgroundColor: wallpaperColors[wallpaper] }}
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
        keyboardVerticalOffset={0}
      >
        {query.isLoading ? (
          <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View>
        ) : (
          <FlatList
            ref={listRef}
            data={messages}
            keyExtractor={(item) => String(item.id)}
            renderItem={({ item, index }) => (
              <>
                {/* C4 T5.2. Un separateur AVANT chaque message qui ouvre un
                    nouveau jour LOCAL. Avant, un unique « Aujourd'hui » coiffait
                    la liste entiere : les messages de la veille s'y trouvaient
                    donc rangés sous « Aujourd'hui ». */}
                {index === 0 || !isSameLocalDay(messages[index - 1]?.created_at, item.created_at) ? (
                  <View className="mb-3 mt-1 items-center">
                    <View className="rounded-full px-4 py-1.5" style={{ backgroundColor: colors.elevated }}>
                      <Text className="text-[10px] font-medium" style={{ color: colors.textSecondary }}>
                        {formatDayHeader(item.created_at)}
                      </Text>
                    </View>
                  </View>
                ) : null}
              <MessageBubble
                message={item}
                isOwnMessage={String(item.sender.id) === String(currentUser?.id)}
                showSender={isGroup}
                onReply={(message) => {
                  setReplyTo(message);
                  traceMessageRuntime('MESSAGE_REPLY_MODE', {
                    conversationId: String(conversationId),
                    replyToMessageId: String(message.id),
                  });
                }}
                onLongPress={openMessageActions}
              />
              </>
            )}
            contentContainerStyle={{ flexGrow: 1, paddingHorizontal: 16, paddingVertical: 12 }}
            keyboardShouldPersistTaps="handled"
            ListEmptyComponent={(
              <View className="flex-1 items-center justify-center px-8">
                <Icon name="chatbubbles-outline" size={42} color={colors.textMuted} />
                <Text className="mt-3 text-center font-semibold" style={{ color: colors.text }}>{translate('chat.startTheConversation')}</Text>
              </View>
            )}
            onEndReached={() => {
              if (query.hasNextPage && !query.isFetchingNextPage) query.fetchNextPage();
            }}
            onEndReachedThreshold={0.1}
          />
        )}

        <View
          className="border-t px-3 pt-2"
          style={{
            backgroundColor: colors.background,
            borderColor: colors.border,
            paddingBottom: Math.max(insets.bottom, 12),
          }}
        >
          {editing ? (
            <View className="mb-2 flex-row items-center rounded-xl px-3 py-2" style={{ backgroundColor: colors.elevated }}>
              <View className="flex-1 border-l-2 pl-2" style={{ borderColor: colors.primary }}>
                <Text className="text-xs font-bold" style={{ color: colors.text }}>{translate('chat.editMessage')}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>
                  {messageActionWindow({ sentAt: editing.created_at, offsetMs: clockOffsetMs }).expired
                    ? translate('chat.expiredWindow')
                    : translate('chat.youHave60SecondsAfterSending')}
                </Text>
              </View>
              <TouchableOpacity onPress={() => { setEditing(null); setDraft(''); }} className="ml-2 h-8 w-8 items-center justify-center" accessibilityLabel={translate('chat.cancelEdit')}>
                <Icon name="close" size={20} color={colors.textSecondary} />
              </TouchableOpacity>
            </View>
          ) : null}
          {replyTo ? (
            <View className="mb-2 flex-row items-center rounded-xl px-3 py-2" style={{ backgroundColor: colors.elevated }}>
              <View className="flex-1 border-l-2 pl-2" style={{ borderColor: colors.primary }}>
                <Text className="text-xs font-bold" style={{ color: colors.text }}>{translate('chat.replyingTo')} {replyTo.sender.display_name}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{replyTo.body || translate('chat.attachment2')}</Text>
              </View>
              <TouchableOpacity onPress={() => setReplyTo(null)} className="ml-2 h-8 w-8 items-center justify-center" accessibilityLabel={translate('chat.cancelReply')}>
                <Icon name="close" size={20} color={colors.textSecondary} />
              </TouchableOpacity>
            </View>
          ) : null}
          {/* C6c G3. Seuls les administrateurs écrivent : la saisie est remplacée
              par la raison. Le refus réel vient du serveur (403 SEND_RESTRICTED) ;
              ceci ne fait que le refléter, pour ne pas faire écrire en vain. */}
          {sendRestricted || blockedExchange ? (
            <View className="min-h-12 items-center justify-center rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
              <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>
                {blockedExchange ? translate('chat.exchangeBlocked') : translate('chat.onlyAdminsCanSendMessages')}
              </Text>
            </View>
          ) : (
          <View className="flex-row items-end gap-1.5">
            <View className="min-h-11 flex-1 flex-row items-end rounded-2xl border px-3" style={{ backgroundColor: colors.elevated, borderColor: colors.border }}>
              <TextInput
                value={draft}
                onChangeText={setDraft}
                className="max-h-28 flex-1 py-3 text-sm"
                style={{ color: colors.text }}
                placeholder={translate('chat.writeAMessage')}
                placeholderTextColor={colors.textMuted}
                multiline
                scrollEnabled
                textAlignVertical="center"
                maxLength={1000}
              />
            </View>
            <TouchableOpacity
              onPress={handleSend}
              disabled={!draft.trim() || isSending}
              activeOpacity={0.8}
              className="h-11 w-11 items-center justify-center rounded-full"
              style={{ backgroundColor: draft.trim() ? colors.primary : colors.elevated }}
            >
              <Icon name="send" size={18} color={draft.trim() ? '#FFFFFF' : colors.textMuted} />
            </TouchableOpacity>
          </View>
          )}
        </View>
      </KeyboardAvoidingView>

      <MessageActionsSheet
        visible={Boolean(actionMessage)}
        sentAt={actionMessage?.created_at}
        clockOffsetMs={clockOffsetMs}
        isOwn={String(actionMessage?.sender.id ?? '') === String(currentUser?.id ?? '')}
        hasText={Boolean(actionMessage?.body)}
        isDeleted={Boolean(actionMessage?.deleted)}
        canPin={canPin}
        isPinned={Boolean(actionMessage?.pinned_at)}
        notice={actionNotice}
        onClose={() => { setActionMessage(null); setActionNotice(null); }}
        onAction={handleMessageAction}
      />

      <ForwardTargetsSheet
        visible={Boolean(forwardMessage)}
        conversations={conversations}
        excludeConversationId={conversationId}
        // Une conversation où cette personne ne peut pas écrire n'est pas
        // proposée : le serveur refuserait tout le transfert.
        canSendIn={(candidate) => candidate.send_policy !== 'ADMINS_ONLY'
          || candidate.type !== 'group'
          || (currentUser?.id != null
            && ['OWNER', 'ADMIN'].includes(candidate.member_roles?.[String(currentUser.id)] ?? 'MEMBER'))}
        busy={forward.isPending}
        onClose={() => setForwardMessage(null)}
        onConfirm={(targets) => {
          const target = forwardMessage;
          setForwardMessage(null);
          if (!target || !targets.length) return;
          forward.mutate({ messageId: String(target.id), targets }, {
            onError: (error: unknown) => Alert.alert(translate('chat.couldntForward'), getUserMessage(error)),
          });
        }}
      />
    </SafeScreen>
  );
}
