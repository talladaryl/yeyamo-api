import { useTypedT } from '@/features/language/useT';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { LoadingState } from '@/components/ui/ViewStates';
import { useAuthStore } from '@/features/auth/auth.store';
import { useAuthSessions, useRevokeAuthSession } from '@/features/auth/useSecurity';
import { sessionLabel, type AuthSession } from '@/features/auth/auth.api';
import { useThemeStore } from '@/features/theme/theme.store';
// L'ecran formatait la date a la main ; il passe par l'utilitaire commun,
// qui rend « — » sur une valeur illisible au lieu de « Invalid Date ».
import { formatDate } from '@/utils/format';

export default function SecurityScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const user = useAuthStore((state) => state.user);

  return <SafeScreen><Header onBack={() => router.back()} /><ScrollView contentContainerStyle={{ paddingBottom: 32 }}>
    <Section title={translate('profile.signInDetails')}><Card><Identity icon="mail-outline" label={translate('partner.email')} value={user?.email || translate('explore.detail.notProvided')} status={user?.email_verified ? translate('profile.verifiedAddress') : translate('profile.unverifiedAddress')} /><Identity icon="call-outline" label={translate('auth.registerScreen.phone')} value={user?.phone || translate('explore.detail.notProvided')} status={user?.phone ? translate('profile.verificationStatusUnavailable') : translate('profile.noLinkedPhoneNumber')} /></Card></Section>
    <Section title={translate('auth.password')}><Card><TouchableOpacity onPress={() => router.push('/(profile)/change-password')} className="flex-row items-center p-4" accessibilityRole="button"><Ionicons name="key-outline" size={21} color={colors.primary} /><View className="ml-3 flex-1"><Text className="font-semibold" style={{ color: colors.text }}>{translate('profile.changePassword')}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{translate('profile.confirmYourCurrentPassword')}</Text></View><Ionicons name="chevron-forward" size={20} color={colors.textMuted} /></TouchableOpacity></Card></Section>
    <Section title={translate('profile.twoFactorAuthentication')}><Card><View className="p-4"><Text className="font-semibold" style={{ color: colors.text }}>{translate('profile.currentlyUnavailable')}</Text><Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{translate('profile.twoFactorAuthenticationIsntAvailableYet')}</Text></View></Card></Section>
    <Section title={translate('profile.activeSessions')}><Card><SessionList /></Card></Section>
    <Section title={translate('support.account')}><Card><TouchableOpacity onPress={() => router.push('/(profile)/delete-account')} className="flex-row items-center p-4" accessibilityRole="button" accessibilityHint={translate('profile.opensTheThreeStepAccountDeletionProcess')}><Ionicons name="trash-outline" size={21} color={colors.danger} /><View className="ml-3 flex-1"><Text className="font-semibold" style={{ color: colors.danger }}>{translate('settings.deleteAccount')}</Text><Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>{translate('profile.yourAccountWillBeDeactivatedImmediatelyAnd')}</Text></View><Ionicons name="chevron-forward" size={20} color={colors.textMuted} /></TouchableOpacity></Card></Section>
  </ScrollView></SafeScreen>;
}



function Header({ onBack }: { onBack: () => void }) {
  const translate = useTypedT(); const colors = useThemeStore((state) => state.colors); return <View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={onBack} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Ionicons name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="ml-2 text-xl font-bold" style={{ color: colors.text }}>{translate('settings.security')}</Text></View>; }
function Section({ title, children }: { title: string; children: React.ReactNode }) { const colors = useThemeStore((state) => state.colors); return <View className="mt-6 px-4"><Text className="mb-3 text-xs font-semibold uppercase" style={{ color: colors.textSecondary }}>{title}</Text>{children}</View>; }
function Card({ children }: { children: React.ReactNode }) { const colors = useThemeStore((state) => state.colors); return <View className="overflow-hidden rounded-xl" style={{ backgroundColor: colors.surface }}>{children}</View>; }
function Identity({ icon, label, value, status }: { icon: keyof typeof Ionicons.glyphMap; label: string; value: string; status: string }) { const colors = useThemeStore((state) => state.colors); return <View className="flex-row items-center border-t p-4 first:border-t-0" style={{ borderColor: colors.border }}><Ionicons name={icon} size={20} color={colors.primary} /><View className="ml-3 flex-1"><Text className="font-semibold" style={{ color: colors.text }}>{label}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{value}</Text><Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>{status}</Text></View></View>; }

/**
 * La liste des sessions serveur (T2-A 5).
 *
 * <p>Extraite de l'écran parce qu'elle a son propre chargement, sa propre erreur
 * et son propre état vide — les trois tenaient sur une seule ligne de 1 200
 * caractères, ce qui est exactement ce qui a permis au défaut de passer
 * inaperçu.</p>
 *
 * <p><strong>Le plantage corrigé.</strong> `session.id.slice(0, 8)` : le serveur
 * rend un NOMBRE, `Number.prototype.slice` n'existe pas, et l'écran entier
 * tombait sur « TypeError: undefined is not a function » dès qu'une session
 * existait — c'est-à-dire toujours, avec un compte serveur. `sessionLabel` sait
 * traiter les deux formes.</p>
 *
 * <p><strong>Et une donnée inattendue ne plante plus.</strong> Si le serveur rend
 * autre chose qu'un tableau, l'écran affiche son état vide au lieu d'appeler
 * `.map` sur un objet.</p>
 */
function SessionList() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const sessions = useAuthSessions();
  const revoke = useRevokeAuthSession();

  const confirmRevoke = (id: AuthSession['id']) => Alert.alert(
    translate('profile.signOutOfThisSession'),
    translate('profile.thisSessionWillBeRevokedOnThe'),
    [
      { text: translate('common.cancel'), style: 'cancel' },
      { text: translate('profile.signOut'), style: 'destructive', onPress: () => revoke.mutate(id) },
    ],
  );

  if (isDemo) {
    return <View className="p-4"><Text style={{ color: colors.textSecondary }}>{translate('profile.serverSessionsArentAvailableInDemoMode')}</Text></View>;
  }
  if (sessions.isLoading) {
    return <View className="p-5"><LoadingState label={translate('profile.loadingSessions')} /></View>;
  }
  if (sessions.isError) {
    return (
      <View className="p-4">
        <Text style={{ color: colors.textSecondary }}>{translate('profile.couldntLoadSessions')}</Text>
        <Button label={translate('common.retry')} variant="outline" size="sm" className="mt-3" onPress={() => void sessions.refetch()} />
      </View>
    );
  }
  // Une donnée inattendue devient un état vide, jamais un plantage.
  const rows = Array.isArray(sessions.data) ? sessions.data : [];
  if (rows.length === 0) {
    return <View className="p-4"><Text style={{ color: colors.textSecondary }}>{translate('profile.noActiveSessionsFound')}</Text></View>;
  }
  return rows.map((session) => (
    <View key={String(session.id)} className="border-t p-4" style={{ borderColor: colors.border }}>
      <View className="flex-row items-center">
        <Ionicons name="desktop-outline" size={20} color={colors.primary} />
        <View className="ml-3 flex-1">
          <Text className="font-semibold" style={{ color: colors.text }}>{translate('profile.signInSession')} {sessionLabel(session.id)}</Text>
          <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
            {session.active ? translate('profile.activeNow') : translate('profile.notActive')}
            {session.expiresAt ? translate('profile.expiresOnV0', { v0: String(formatDate(session.expiresAt)) }) : ''}
          </Text>
        </View>
        {session.active ? (
          <TouchableOpacity disabled={revoke.isPending} onPress={() => confirmRevoke(session.id)} accessibilityRole="button" accessibilityLabel={translate('profile.signOutOfThisSession')}>
            <Text style={{ color: colors.primary }}>{translate('profile.signOut')}</Text>
          </TouchableOpacity>
        ) : null}
      </View>
    </View>
  ));
}
