import { useTypedT } from '@/features/language/useT';
import { Alert, Modal, Pressable, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useState } from 'react';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { profileHref } from '@/utils/profile-route';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { ConversationAvatar } from '@/components/chat/ConversationAvatar';
import { Avatar } from '@/components/ui/Avatar';
import {
  useBlockedGroupMembers,
  useConversations,
  useClearConversation,
  useGroupMemberActions,
  useLeaveConversation,
  useSetSendPolicy,
} from '@/features/chat/useChat';
import { FeedReportSheet } from '@/components/feed/FeedReportSheet';
import { useSocialSafetyActions } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';
import { useChatStore } from '@/features/chat/chat.store';
import { GroupMemberActionsSheet } from '@/components/chat/GroupMemberActionsSheet';
import { useAuthStore } from '@/features/auth/auth.store';
import { getUserMessage } from '@/services/api/errors';
import type { UserSummary } from '@/types/api.types';

type ActionButtonProps = {
  icon: string;
  label: string;
  onPress: () => void;
};

function ActionButton({ icon, label, onPress }: ActionButtonProps) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity onPress={onPress} className="flex-1 items-center" activeOpacity={0.75}>
      <View className="h-14 w-14 items-center justify-center rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
        <Icon name={icon} size={22} color={colors.text} />
      </View>
      <Text className="mt-2 text-[11px] font-medium" style={{ color: colors.text }}>{label}</Text>
    </TouchableOpacity>
  );
}

type SettingRowProps = {
  icon: string;
  iconColor: string;
  title: string;
  subtitle?: string;
  destructive?: boolean;
  onPress?: () => void;
};

function SettingRow({ icon, iconColor, title, subtitle, destructive, onPress }: SettingRowProps) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity onPress={onPress} activeOpacity={0.75} className="min-h-14 flex-row items-center px-4 py-3">
      <View className="h-9 w-9 items-center justify-center rounded-xl" style={{ backgroundColor: `${iconColor}1A` }}>
        <Icon name={icon} size={19} color={iconColor} />
      </View>
      <View className="ml-3 flex-1">
        <Text className="text-sm font-medium" style={{ color: destructive ? colors.primary : colors.text }}>{title}</Text>
        {subtitle ? <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{subtitle}</Text> : null}
      </View>
      {!destructive ? <Icon name="chevron-forward" size={18} color={colors.textMuted} /> : null}
    </TouchableOpacity>
  );
}

export default function ChatInfoScreen() {
  const translate = useTypedT();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const conversationId = id;
  const { data: conversations = [], isLoading } = useConversations();
  const [isMoreOpen, setMoreOpen] = useState(false);
  const preferences = useChatStore((state) => state.preferences[conversationId]);
  const conversation = conversations.find((item) => String(item.id) === conversationId);
  /*
   * C6c G1 et G2. « Quitter le groupe » ouvrait une confirmation générique dont
   * l'action était `undefined` : confirmer ne faisait RIEN. L'endpoint
   * `POST /messaging/conversations/{id}/leave` existait pourtant depuis le
   * début, et la passerelle le routait. Les actions sur un membre, elles,
   * n'existaient nulle part côté mobile.
   */
  const viewerAuthUserId = useAuthStore((state) => state.user?.id ?? null);
  const { mutate: leaveConversation, isPending: leaving } = useLeaveConversation();
  const { remove, block, unblock } = useGroupMemberActions(conversationId);
  const { mutate: setSendPolicy, isPending: savingPolicy } = useSetSendPolicy(conversationId);
  /*
   * C6 0.1. « Signaler le groupe » et « Supprimer la conversation » ouvraient une
   * confirmation dont le gestionnaire n'était pas passé : confirmer ne faisait
   * rien. Les deux sont maintenant branchées de bout en bout — le signalement
   * sur la feuille existante et `POST /moderation/reports`, la suppression sur
   * un retrait POUR SOI que le serveur applique au seul demandeur.
   */
  const { mutate: clearConversation, isPending: clearing } = useClearConversation();
  const [reportOpen, setReportOpen] = useState(false);
  // C6 0.1. Le blocage d'un contact existe déjà côté social-service : cette
  // option ouvrait pourtant une confirmation sans effet.
  const { block: blockAccount } = useSocialSafetyActions();
  const [memberUnderAction, setMemberUnderAction] = useState<UserSummary | null>(null);
  /*
   * Le rôle du porteur, tel que le serveur le donne. L'interface ne fait que le
   * refléter : chaque action est de toute façon revérifiée côté serveur, qui
   * répond 403 à une action non autorisée.
   *
   * <p>Calculé AVANT le retour anticipé « Conversation introuvable » :
   * `useBlockedGroupMembers` est un hook, et un hook ne se saute pas.</p>
   */
  const viewerRole = viewerAuthUserId == null
    ? 'MEMBER'
    : conversation?.member_roles?.[String(viewerAuthUserId)]
      ?? (String(viewerAuthUserId) === String(conversation?.owner_id) ? 'OWNER' : 'MEMBER');
  const canAdminister = conversation?.type === 'group' && (viewerRole === 'OWNER' || viewerRole === 'ADMIN');
  const blockedMembers = useBlockedGroupMembers(conversationId, canAdminister);

  const goBack = () => {
    if (router.canGoBack()) router.back();
    else router.replace(`/(chat)/${conversationId}`);
  };

  if (!conversation) {
    return (
      <SafeScreen style={{ backgroundColor: colors.background }}>
        <View className="flex-1 items-center justify-center">
          <Text style={{ color: colors.textSecondary }}>{isLoading ? 'Chargement...' : translate('chat.conversationNotFound')}</Text>
        </View>
      </SafeScreen>
    );
  }

  const isGroup = conversation.type === 'group';
  // Compte supprime ou identite non resolue : pas de profil a ouvrir.
  const profileParticipant = !isGroup && (conversation.participant?.account_state ?? 'ACTIVE') === 'ACTIVE'
    ? conversation.participant
    : null;
  const isPartner = conversation.type === 'partner';
  // Counted server-side; participants excludes the viewer and is one short.
  const memberTotal = conversation.member_count
    ?? (conversation.members?.length ?? conversation.participants.length + (conversation.type === 'group' ? 1 : 0));
  const displayName = isGroup ? conversation.group_name : conversation.participant?.display_name;
  const subtitle = isGroup
    ? translate('chat.groupV0V1', { v0: String(memberTotal), v1: String(memberTotal > 1 ? 'membres' : 'membre') })
    : isPartner
      ? translate('chat.partnerOnline')
      : translate('chat.online');

  const openTool = (section: string) => router.push({ pathname: '/(chat)/tools/[section]', params: { section, id: String(conversationId) } });

  return (
    <SafeScreen style={{ backgroundColor: colors.background }}>
      <View className="h-16 flex-row items-center border-b px-3" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={goBack} className="h-11 w-11 items-center justify-center" accessibilityLabel={translate('common.back')}>
          <Icon name="chevron-back" size={26} color={colors.text} />
        </TouchableOpacity>
        <Text className="flex-1 text-center text-base font-bold" style={{ color: colors.text }}>{translate('chat.conversationDetails')}</Text>
        <View className="w-11" />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: 32 }}>
        <View className="items-center px-4 pb-6 pt-7">
          <ConversationAvatar conversation={conversation} size={88} />
          <Text className="mt-4 text-xl font-extrabold" style={{ color: colors.text }}>{displayName}</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{subtitle}</Text>
        </View>

        <View className="mb-6 flex-row px-3">
          <ActionButton icon="call-outline" label={translate('chat.voiceCall')} onPress={() => openTool('audio')} />
          <ActionButton icon="videocam-outline" label={translate('media.video')} onPress={() => openTool('video')} />
          <ActionButton icon="search-outline" label={translate('common.search')} onPress={() => openTool('search')} />
          <ActionButton icon="ellipsis-horizontal" label={translate('chat.more')} onPress={() => setMoreOpen(true)} />
        </View>

        <View className="mx-4 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          <SettingRow icon="images-outline" iconColor="#38BDF8" title={translate('chat.mediaLinksAndDocuments')} subtitle={translate('chat.photosVideosAndFiles')} onPress={() => openTool('media')} />
          <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} />
          <SettingRow icon="pin-outline" iconColor="#F59E0B" title={translate('chat.pinnedMessages')} subtitle={translate('chat.findImportantMessages')} onPress={() => openTool('pinned')} />
          <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} />
          <SettingRow icon="notifications-outline" iconColor="#F59E0B" title={translate('profile.notifications')} subtitle={(preferences?.notificationsEnabled ?? true) ? translate('chat.enabled') : translate('chat.muted')} onPress={() => openTool('notifications')} />
          <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} />
          <SettingRow icon="color-palette-outline" iconColor="#A78BFA" title={translate('chat.wallpaper')} subtitle={translate('chat.yeyamoWallpapers')} onPress={() => openTool('wallpaper')} />
        </View>

        {/* C6c G3. Qui peut écrire : modifiable par le créateur et les
            administrateurs, appliqué par le serveur (403 SEND_RESTRICTED), et
            marqué par un message système dans la conversation. */}
        {canAdminister ? (
          <View className="mx-4 mt-5 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <SettingRow
              icon="chatbubble-ellipses-outline"
              iconColor="#38BDF8"
              title={translate('chat.whoCanSendMessages')}
              subtitle={savingPolicy
                ? 'Enregistrement…'
                : conversation.send_policy === 'ADMINS_ONLY' ? translate('chat.adminsOnly') : translate('chat.allMembers')}
              onPress={() => Alert.alert(translate('chat.whoCanSendMessages'), undefined, [
                { text: translate('chat.allMembers'), onPress: () => setSendPolicy('ALL_MEMBERS', {
                  onError: (error: unknown) => Alert.alert(translate('chat.couldntUpdate'), getUserMessage(error)),
                }) },
                { text: translate('chat.adminsOnly'), onPress: () => setSendPolicy('ADMINS_ONLY', {
                  onError: (error: unknown) => Alert.alert(translate('chat.couldntUpdate'), getUserMessage(error)),
                }) },
                { text: translate('common.cancel'), style: 'cancel' },
              ])}
            />
          </View>
        ) : null}

        {isGroup ? (
          <View className="mx-4 mt-5 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <View className="flex-row items-center justify-between px-4 py-4">
              <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('chat.members')}</Text>
              <Text className="text-xs" style={{ color: colors.textSecondary }}>{memberTotal}</Text>
            </View>
            {/* members, not participants: participants excludes the viewer, so
                the organizer looking at their own group never saw themselves —
                nor the Administrateur badge. The order is the server's:
                OWNER first, then by arrival. */}
            {(conversation.members?.length ? conversation.members : conversation.participants).map((participant, index) => {
              const role = conversation.member_roles?.[String(participant.id)]
                ?? (String(participant.id) === String(conversation.owner_id) ? 'OWNER' : 'MEMBER');
              // C6c G2. Toucher une personne ouvre son profil ; un appui long
              // ouvre les actions. Un compte supprimé ou sans profil résolu n'est
              // pas cliquable, plutôt que de mener à « profil introuvable ».
              const reachable = (participant.account_state ?? 'ACTIVE') === 'ACTIVE'
                && Boolean(participant.profile_id);
              const openProfile = () => {
                if (!reachable) return;
                router.push(profileHref({ id: participant.profile_id, username: participant.username }));
              };
              return (
                <View key={participant.id}>
                  {index ? <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} /> : null}
                  <TouchableOpacity
                    onPress={openProfile}
                    onLongPress={() => setMemberUnderAction(participant)}
                    delayLongPress={300}
                    activeOpacity={reachable ? 0.7 : 1}
                    className="min-h-14 flex-row items-center px-4 py-3"
                    accessibilityRole="button"
                    accessibilityLabel={reachable
                      ? translate('posts.openV0SProfile', { v0: String(participant.display_name) })
                      : translate('chat.v0ProfileUnavailable', { v0: String(participant.display_name) })}
                    accessibilityHint={translate('chat.longPressForMemberActions')}
                  >
                    <Avatar uri={participant.avatar_url} displayName={participant.display_name} size={38} />
                    <View className="ml-3 flex-1">
                      <Text className="text-sm font-semibold" style={{ color: colors.text }}>{participant.display_name}</Text>
                    </View>
                    {role === 'OWNER' ? (
                      <View className="rounded-xl px-2 py-1" style={{ backgroundColor: '#E0E7FF' }}>
                        <Text className="text-xs font-bold" style={{ color: '#3730A3' }}>{translate('chat.admin')}</Text>
                      </View>
                    ) : null}
                  </TouchableOpacity>
                </View>
              );
            })}
          </View>
        ) : null}

        {/* C6c G2. Les comptes bloqués DANS ce groupe, et rien d'autre : ce
            blocage est indépendant de celui entre comptes de user-service. La
            section n'apparaît que pour l'administration du groupe, et seulement
            s'il y a quelqu'un à débloquer. */}
        {canAdminister && blockedMembers.data?.length ? (
          <View className="mx-4 mt-5 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <View className="flex-row items-center justify-between px-4 py-4">
              <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('chat.blockedMembers')}</Text>
              <Text className="text-xs" style={{ color: colors.textSecondary }}>{blockedMembers.data.length}</Text>
            </View>
            {blockedMembers.data.map((blocked, index) => (
              <View key={blocked.auth_user_id}>
                {index ? <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} /> : null}
                <View className="min-h-14 flex-row items-center px-4 py-3">
                  <Avatar uri={blocked.user.avatar_url} displayName={blocked.user.display_name} size={38} />
                  <View className="ml-3 flex-1">
                    <Text className="text-sm font-semibold" style={{ color: colors.text }}>{blocked.user.display_name}</Text>
                    <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{translate('chat.cantRejoinThisGroup')}</Text>
                  </View>
                  <TouchableOpacity
                    onPress={() => unblock.mutate(blocked.auth_user_id, {
                      onError: (error: unknown) => Alert.alert(translate('chat.couldntUnblock'), getUserMessage(error)),
                    })}
                    disabled={unblock.isPending}
                    className="min-h-12 justify-center rounded-xl px-3 py-2"
                    style={{ backgroundColor: colors.elevated, opacity: unblock.isPending ? 0.5 : 1 }}
                    accessibilityRole="button"
                    accessibilityLabel={translate('chat.unblockV0', { v0: String(blocked.user.display_name) })}
                  >
                    <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('profile.unblock')}</Text>
                  </TouchableOpacity>
                </View>
              </View>
            ))}
          </View>
        ) : null}

        {isPartner ? (
          <View className="mx-4 mt-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <Text className="mb-4 text-sm font-bold" style={{ color: colors.text }}>{translate('chat.partnerDetails')}</Text>
            <View className="flex-row justify-between gap-4">
              <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('explore.filterSheet.category')}</Text>
              <Text className="flex-1 text-right text-xs font-medium" style={{ color: colors.text }}>{translate('chat.hotelResort')}</Text>
            </View>
            <View className="my-3 h-px" style={{ backgroundColor: colors.border }} />
            <View className="flex-row justify-between gap-4">
              <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('create.address2')}</Text>
              <Text className="flex-1 text-right text-xs font-medium" style={{ color: colors.text }}>Bonapriso, Douala</Text>
            </View>
          </View>
        ) : null}

        <View className="mx-4 mt-5 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          {/* C6c G1. La confirmation nommait l'action « Confirmer » et son
              gestionnaire était `undefined` : confirmer ne faisait rien. Elle
              demande maintenant « Quitter le groupe ? », l'action est « Quitter »
              en rouge, et elle appelle vraiment le serveur. */}
          <SettingRow
            icon={isGroup ? 'exit-outline' : 'ban-outline'}
            iconColor={colors.primary}
            title={isGroup ? translate('chat.leaveGroup') : isPartner ? translate('chat.blockPartner') : translate('chat.blockContact')}
            subtitle={isGroup && leaving ? translate('chat.leaving') : undefined}
            destructive
            onPress={() => {
              if (!isGroup) {
                // Un compte sans profil résolu n'est pas blocable : social-service
                // travaille sur l'identifiant de PROFIL, pas sur celui de connexion.
                const target = conversation.participant?.profile_id;
                if (!target) {
                  Alert.alert(translate('chat.couldntBlock'), translate('chat.thisAccountIsNoLongerAvailable'));
                  return;
                }
                Alert.alert(
                  isPartner ? translate('chat.blockThisPartner') : translate('chat.blockThisContact'),
                  translate('chat.youllStopReceivingTheirMessagesAndPosts'),
                  [
                    { text: translate('common.cancel'), style: 'cancel' },
                    {
                      text: translate('chat.block'),
                      style: 'destructive',
                      onPress: () => blockAccount.mutate(target, {
                        onSuccess: () => router.replace('/(tabs)/chats'),
                        onError: (error: unknown) => Alert.alert(translate('chat.couldntBlock'), getUserMessage(error)),
                      }),
                    },
                  ],
                );
                return;
              }
              Alert.alert(translate('chat.leaveGroup2'), translate('chat.youllStopReceivingGroupMessagesAMember'), [
                { text: translate('common.cancel'), style: 'cancel' },
                {
                  text: translate('create.leave'),
                  style: 'destructive',
                  onPress: () => leaveConversation(conversationId, {
                    // La conversation est retirée de la liste par la mutation :
                    // le serveur ne la sert plus, l'appartenance n'étant plus active.
                    onSuccess: () => router.replace('/(tabs)/chats'),
                    onError: (error: unknown) => Alert.alert(translate('chat.couldntLeave'), getUserMessage(error)),
                  }),
                },
              ]);
            }}
          />
          <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} />
          {/* C6 0.1. La feuille de signalement du produit, avec les mêmes motifs,
              sur la cible CONVERSATION. Un contact se signale par son profil :
              l'option ne s'affiche donc que pour un groupe. */}
          {isGroup ? (
            <SettingRow
              icon="flag-outline"
              iconColor={colors.primary}
              title={translate('chat.reportGroup')}
              destructive
              onPress={() => setReportOpen(true)}
            />
          ) : null}
          <View className="ml-16 h-px" style={{ backgroundColor: colors.border }} />
          {/* C6 0.1. Suppression POUR SOI : la conversation quitte cette liste et
              revient si un message arrive. Les autres membres ne voient rien.
              Pour un groupe dont on est encore membre, « Quitter et supprimer »
              enchaîne le départ de C6c puis ce retrait. */}
          <SettingRow
            icon="trash-outline"
            iconColor={colors.primary}
            title={isGroup ? translate('chat.leaveAndDelete') : translate('chat.deleteConversation')}
            subtitle={clearing || leaving ? translate('chat.deleting') : undefined}
            destructive
            onPress={() => Alert.alert(
              isGroup ? translate('chat.leaveAndDelete2') : translate('chat.deleteConversation2'),
              isGroup
                ? translate('chat.youllLeaveTheGroupAndItWill')
                : translate('chat.itWillDisappearFromYourListUntil'),
              [
                { text: translate('common.cancel'), style: 'cancel' },
                {
                  text: translate('common.delete'),
                  style: 'destructive',
                  onPress: () => {
                    const clearThenLeaveList = () => clearConversation(conversationId, {
                      onSuccess: () => router.replace('/(tabs)/chats'),
                      onError: (error: unknown) => Alert.alert(translate('chat.couldntDelete'), getUserMessage(error)),
                    });
                    if (!isGroup) { clearThenLeaveList(); return; }
                    leaveConversation(conversationId, {
                      // Le retrait de la liste suit le départ : les deux sont
                      // distincts côté serveur, et c'est voulu.
                      onSuccess: clearThenLeaveList,
                      onError: (error: unknown) => Alert.alert(translate('chat.couldntLeave'), getUserMessage(error)),
                    });
                  },
                },
              ],
            )}
          />
        </View>

        <FeedReportSheet
          visible={reportOpen}
          post={null}
          target={{ type: 'CONVERSATION', id: conversationId, heading: translate('chat.reportThisGroup') }}
          onClose={() => setReportOpen(false)}
        />

        <GroupMemberActionsSheet
          visible={Boolean(memberUnderAction)}
          memberName={memberUnderAction?.display_name ?? ''}
          canAdminister={canAdminister}
          isOwner={String(memberUnderAction?.id ?? '') === String(conversation.owner_id ?? '')}
          isSelf={String(memberUnderAction?.id ?? '') === String(viewerAuthUserId ?? '')}
          canOpenProfile={Boolean(memberUnderAction?.profile_id)
            && (memberUnderAction?.account_state ?? 'ACTIVE') === 'ACTIVE'}
          busy={remove.isPending || block.isPending}
          onClose={() => setMemberUnderAction(null)}
          onOpenProfile={() => {
            const target = memberUnderAction;
            setMemberUnderAction(null);
            if (target?.profile_id) router.push(profileHref({ id: target.profile_id, username: target.username }));
          }}
          onRemove={() => {
            const target = memberUnderAction;
            if (!target) return;
            setMemberUnderAction(null);
            Alert.alert(translate('chat.removeFromGroup'), translate('chat.v0WillStopReceivingMessagesYouCan', { v0: String(target.display_name) }), [
              { text: translate('common.cancel'), style: 'cancel' },
              {
                text: translate('places.remove'),
                style: 'destructive',
                onPress: () => remove.mutate(String(target.id), {
                  onError: (error: unknown) => Alert.alert(translate('chat.couldntRemoveMember'), getUserMessage(error)),
                }),
              },
            ]);
          }}
          onBlock={() => {
            const target = memberUnderAction;
            if (!target) return;
            setMemberUnderAction(null);
            Alert.alert(translate('chat.blockInThisGroup'), translate('chat.v0WillLeaveAndCannotRejoinEven', { v0: String(target.display_name) }), [
              { text: translate('common.cancel'), style: 'cancel' },
              {
                text: translate('chat.block'),
                style: 'destructive',
                onPress: () => block.mutate(String(target.id), {
                  onError: (error: unknown) => Alert.alert(translate('chat.couldntBlock'), getUserMessage(error)),
                }),
              },
            ]);
          }}
        />

        <Modal visible={isMoreOpen} transparent animationType="fade" onRequestClose={() => setMoreOpen(false)}>
          <Pressable className="flex-1 justify-end bg-black/45" onPress={() => setMoreOpen(false)}>
            <Pressable className="rounded-t-[28px] px-4 pb-8 pt-3" style={{ backgroundColor: colors.card }} onPress={(event) => event.stopPropagation()}>
              <View className="mb-4 h-1 w-10 self-center rounded-full" style={{ backgroundColor: colors.border }} />
              <Text className="mb-4 text-lg font-extrabold" style={{ color: colors.text }}>{translate('chat.moreActions')}</Text>
              {profileParticipant ? <SettingRow icon="person-outline" iconColor="#38BDF8" title={translate('navigation.viewProfile')} onPress={() => { setMoreOpen(false); router.push(profileHref({ id: profileParticipant.profile_id, username: profileParticipant.username })); }} /> : null}
              <SettingRow icon="search-outline" iconColor="#A78BFA" title={translate('chat.searchConversation')} onPress={() => { setMoreOpen(false); openTool('search'); }} />
              <SettingRow icon="notifications-off-outline" iconColor="#F59E0B" title={translate('chat.manageNotifications')} onPress={() => { setMoreOpen(false); openTool('notifications'); }} />
              <SettingRow icon="share-outline" iconColor="#10B981" title={translate('chat.exportConversation')} onPress={() => Alert.alert(translate('chat.conversationExport'), translate('chat.weveStartedPreparingYourConversationExport'))} />
            </Pressable>
          </Pressable>
        </Modal>
      </ScrollView>
    </SafeScreen>
  );
}
