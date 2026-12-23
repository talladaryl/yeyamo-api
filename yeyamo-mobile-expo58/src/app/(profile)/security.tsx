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
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const user = useAuthStore((state) => state.user);

  return <SafeScreen><Header onBack={() => router.back()} /><ScrollView contentContainerStyle={{ paddingBottom: 32 }}>
    <Section title="Identité de connexion"><Card><Identity icon="mail-outline" label="E-mail" value={user?.email || 'Non renseigné'} status={user?.email_verified ? 'Adresse vérifiée' : 'Adresse non vérifiée'} /><Identity icon="call-outline" label="Téléphone" value={user?.phone || 'Non renseigné'} status={user?.phone ? 'État de vérification indisponible' : 'Aucun téléphone associé'} /></Card></Section>
    <Section title="Mot de passe"><Card><TouchableOpacity onPress={() => router.push('/(profile)/change-password')} className="flex-row items-center p-4" accessibilityRole="button"><Ionicons name="key-outline" size={21} color={colors.primary} /><View className="ml-3 flex-1"><Text className="font-semibold" style={{ color: colors.text }}>Modifier le mot de passe</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>Une confirmation du mot de passe actuel est requise.</Text></View><Ionicons name="chevron-forward" size={20} color={colors.textMuted} /></TouchableOpacity></Card></Section>
    <Section title="Authentification à deux facteurs"><Card><View className="p-4"><Text className="font-semibold" style={{ color: colors.text }}>Indisponible pour le moment</Text><Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>Le backend ne fournit pas encore de configuration 2FA. Aucun réglage local n’est simulé.</Text></View></Card></Section>
    <Section title="Sessions"><Card><SessionList /></Card></Section>
    <Section title="Compte"><Card><TouchableOpacity onPress={() => router.push('/(profile)/delete-account')} className="flex-row items-center p-4" accessibilityRole="button" accessibilityHint="Ouvre la suppression de compte, en trois etapes."><Ionicons name="trash-outline" size={21} color={colors.danger} /><View className="ml-3 flex-1"><Text className="font-semibold" style={{ color: colors.danger }}>Supprimer le compte</Text><Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>Votre compte est desactive immediatement, puis efface apres trente jours. Une reconnexion annule la suppression pendant ce delai.</Text></View><Ionicons name="chevron-forward" size={20} color={colors.textMuted} /></TouchableOpacity></Card></Section>
  </ScrollView></SafeScreen>;
}



function Header({ onBack }: { onBack: () => void }) { const colors = useThemeStore((state) => state.colors); return <View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={onBack} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel="Retour"><Ionicons name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="ml-2 text-xl font-bold" style={{ color: colors.text }}>Sécurité</Text></View>; }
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
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const sessions = useAuthSessions();
  const revoke = useRevokeAuthSession();

  const confirmRevoke = (id: AuthSession['id']) => Alert.alert(
    'Déconnecter cette session',
    'Cette session sera révoquée sur le serveur.',
    [
      { text: 'Annuler', style: 'cancel' },
      { text: 'Déconnecter', style: 'destructive', onPress: () => revoke.mutate(id) },
    ],
  );

  if (isDemo) {
    return <View className="p-4"><Text style={{ color: colors.textSecondary }}>Les sessions serveur ne sont pas disponibles en mode démo.</Text></View>;
  }
  if (sessions.isLoading) {
    return <View className="p-5"><LoadingState label="Chargement des sessions…" /></View>;
  }
  if (sessions.isError) {
    return (
      <View className="p-4">
        <Text style={{ color: colors.textSecondary }}>Impossible de charger les sessions.</Text>
        <Button label="Réessayer" variant="outline" size="sm" className="mt-3" onPress={() => void sessions.refetch()} />
      </View>
    );
  }
  // Une donnée inattendue devient un état vide, jamais un plantage.
  const rows = Array.isArray(sessions.data) ? sessions.data : [];
  if (rows.length === 0) {
    return <View className="p-4"><Text style={{ color: colors.textSecondary }}>Aucune session active retournée par le serveur.</Text></View>;
  }
  return rows.map((session) => (
    <View key={String(session.id)} className="border-t p-4" style={{ borderColor: colors.border }}>
      <View className="flex-row items-center">
        <Ionicons name="desktop-outline" size={20} color={colors.primary} />
        <View className="ml-3 flex-1">
          <Text className="font-semibold" style={{ color: colors.text }}>Session {sessionLabel(session.id)}</Text>
          <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
            {session.active ? 'Active' : 'Inactive'}
            {session.expiresAt ? ` · Expire le ${formatDate(session.expiresAt)}` : ''}
          </Text>
        </View>
        {session.active ? (
          <TouchableOpacity disabled={revoke.isPending} onPress={() => confirmRevoke(session.id)} accessibilityRole="button" accessibilityLabel="Déconnecter cette session">
            <Text style={{ color: colors.primary }}>Déconnecter</Text>
          </TouchableOpacity>
        ) : null}
      </View>
    </View>
  ));
}
