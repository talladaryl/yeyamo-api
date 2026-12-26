import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Avatar } from '@/components/ui/Avatar';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { PartnerRoleTag } from '@/components/ui/PartnerRoleTag';
import { useProfileSettings } from '@/features/settings/useSettings';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useUnreadCount } from '@/features/notifications/useNotifications';
import { useThemeStore } from '@/features/theme/theme.store';
import { traceProfileRuntime } from '@/features/social/social.runtime-trace';
import { useV1Features, type V1Features } from '@/config/features';
import { usePartnerIdentityGate } from '@/features/partner-dashboard/usePartnerIdentityGate';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import { useMyStaffEvents } from '@/features/partner-events/useEventStaff';

const explorerSections = [
  ['Accès rapide', [['images-outline', 'Mes publications', '/(profile)/publications'], ['archive-outline', 'Archives', '/(profile)/archives'], ['heart-outline', 'Mes favoris', '/(profile)/favorites'], ['calendar-outline', 'Mes sorties', '/(profile)/events'], ['star-outline', 'Mes avis', '/(profile)/reviews'], ['notifications-outline', 'Notifications', '/(profile)/notifications'], ['settings-outline', 'Paramètres', '/(profile)/settings']]],
  ['Réseau social', [['search-outline', 'Rechercher des utilisateurs', '/(profile)/search'], ['people-outline', 'Suggestions à suivre', '/(profile)/suggestions'], ['person-add-outline', 'Trouver des amis', '/(profile)/find-friends'], ['pulse-outline', 'Activité du réseau', '/(profile)/activity'], ['options-outline', 'Paramètres du réseau social', '/(profile)/social-settings'], ['airplane-outline', 'Passeport Yeyamo', '/(social-graph)/passport']]],
  ['Mes activités', [['ticket-outline', 'Mes billets', '/(profile)/tickets'], ['calendar-number-outline', 'Mes réservations', '/(profile)/reservations'], ['location-outline', 'Mes suggestions de lieux', '/(profile)/place-suggestions'], ['albums-outline', 'Mes collections', '/(collections)']]],
  ['Culture et découvertes', [['language-outline', 'Progression linguistique', '/(profile)/language-progress'], ['leaf-outline', 'Mes contributions culturelles', '/(profile)/culture-contributions'], ['trophy-outline', 'Mes défis culturels', '/(profile)/culture-challenges'], ['color-palette-outline', 'Œuvres enregistrées', '/(profile)/saved-artworks'], ['people-circle-outline', 'Artisans suivis', '/(profile)/followed-artisans'], ['receipt-outline', 'Commandes d’œuvres', '/(profile)/artwork-orders']]],
] as const;
const explorerPlannerSection = ['Aventures', [['calendar-clear-outline', 'Gérer vos plannings', '/(profile)/plannings']]] as const;
/**
 * Une entrée de menu : icône, libellé, route.
 *
 * <p>CP 7.2. Le quatrième élément, facultatif, marque une fonction PRÉVUE mais
 * fermée en V1. C'est l'unique exception autorisée à la règle « aucune option
 * sans action implémentée » : l'entrée est montrée pour que le partenaire sache
 * ce qui vient, avec une étiquette « Bientôt », et un appui n'ouvre rien ni
 * n'appelle le réseau — il affiche « Fonctionnalité à venir ».</p>
 */
type MenuEntry = readonly [string, string, string, 'soon'?];
type MenuSection = readonly [string, readonly MenuEntry[]];

/**
 * Les sections partenaire, selon ce que la V1 ouvre.
 *
 * <p>« Réservations » et « Avis clients » mènent à des écrans qui affichent une
 * liste vide hors mode démonstration : leur entrée est retirée tant que leur
 * indicateur de `src/config/features.ts` vaut `false`.</p>
 */
function buildPartnerSections(features: V1Features): readonly MenuSection[] {
  const management: MenuEntry[] = [
    ['business-outline', 'Mes établissements', '/(partner-dashboard)/establishments'],
    ['calendar-outline', 'Mes événements', '/(partner-dashboard)/events'],
  ];
  if (features.partnerReservations) {
    management.push(['calendar-number-outline', 'Réservations', '/(partner-dashboard)/reservations']);
  }
  if (features.partnerReviews) {
    management.push(['star-outline', 'Avis clients', '/(partner-dashboard)/reviews']);
  }
  return [
    ['Gestion partenaire', management],
    ['Créer et publier', [['add-circle-outline', 'Ajouter un établissement', '/(partner)/add-place-step1'], ['calendar-clear-outline', 'Créer un événement', '/(partner-dashboard)/events/create'], ['images-outline', 'Nouvelle publication', '/(create)/publication'], ['book-outline', 'Partager une story', '/(partner)/story']]],
    ['Compte professionnel', [['stats-chart-outline', 'Tableau de bord', '/(partner-dashboard)/statistics'], ['settings-outline', 'Paramètres partenaire', '/(partner-dashboard)/settings'], ['help-circle-outline', 'Aide et assistance', '/(profile)/support']]],
    // CP 7.2. Prévues, et dites comme telles. Le profil Docker `later` porte
    // campaign-service et ads-delivery-service : rien n'est appelable aujourd'hui.
    ['Promotion', [
      ['megaphone-outline', 'Créer une campagne', '/(partner-dashboard)/campaigns', 'soon'],
      ['pricetag-outline', 'Créer une publicité', '/(partner-dashboard)/ads', 'soon'],
    ]],
  ];
}

export default function ProfileMenuScreen() {
  const router = useRouter();
  const { user, logout } = useAuth();
  const unread = useUnreadCount();
  const colors = useThemeStore((state) => state.colors);
  const features = useV1Features();
  /**
   * CP 3.1. La certification vient du PROFIL, pas de la session.
   *
   * <p>`useAuth().user` est construit a la connexion avec `is_certified: false`
   * en dur, et rien ne le met a jour : l'approbation serait donc restee
   * invisible ici. La requete est deja en cache -- l'onglet Profil l'utilise --,
   * donc elle ne coute rien de plus.</p>
   */
  const myProfile = useProfileSettings();
  // C2 F1. Tant que la piece d'identite manque, l'espace partenaire ramene a
  // l'etape 5 : toute entree « Gestion partenaire » y conduit, et une carte le dit
  // avant qu'on la touche. Le verrou ne se declenche que sur une reponse serveur
  // complete (voir `usePartnerIdentityGate`), donc jamais sur une coupure reseau.
  const isPartner = user?.user_type === 'partner';
  const identityGate = usePartnerIdentityGate(isPartner);
  const partnerIdentityRequired = isPartner && identityGate.required;
  // C3 M1.4. Les entrees restent VISIBLES -- les retirer laisserait croire que
  // l'espace partenaire n'existe pas -- mais elles menent a l'ecran d'etat tant
  // que le dossier n'est pas approuve. La redirection passe par le tableau de
  // bord : c'est le layout du groupe qui decide quoi rendre, de sorte qu'il n'y a
  // qu'un seul garde, et non un ici et un autre la-bas.
  const partnerAccess = usePartnerAccess(isPartner);
  const partnerSpaceLocked = isPartner && !partnerAccess.canUsePartnerFeatures;
  /**
   * « Controle des billets » n'apparait que pour qui en a vraiment : la liste des
   * evenements affectes decide, pas le type de compte. Un membre d'equipe est un
   * compte ordinaire, explorateur comme partenaire.
   */
  const staffEvents = useMyStaffEvents();
  const staffSection: MenuSection | null = staffEvents.data?.length
    ? ['Contrôle des billets', [['scan-outline', 'Contrôle des billets', '/(profile)/staff-events'] as MenuEntry]]
    : null;
  /*
   * H2 3.4. Un partenaire AJOUTE ses outils, il ne perd pas son compte.
   *
   * <p><strong>Le defaut.</strong> Cette ligne REMPLACAIT les sections de
   * l'explorateur par celles du partenaire. Un compte professionnel perdait donc
   * d'un coup : ses publications, ses archives, ses favoris, ses sorties, ses
   * avis, ses notifications, la recherche de comptes, les suggestions, ses
   * billets, ses reservations, ses contributions culturelles, ses plannings --
   * et surtout « Parametres », qui est la DERNIERE entree de « Acces rapide » et
   * qui ouvre a elle seule le theme, la langue, les notifications, la
   * confidentialite, la securite et l'aide. Le partenaire n'avait que
   * « Parametres partenaire », qui ne contient rien de tout cela.</p>
   *
   * <p>L'ordre est deliberé : ses outils d'abord -- c'est pour eux qu'il ouvre ce
   * menu -- puis tout ce que l'explorateur a, dans le meme ordre que lui, pour
   * qu'un partenaire et un explorateur retrouvent les memes entrees au meme
   * endroit relatif.</p>
   *
   * <p>La deconnexion, elle, n'a jamais manque : elle est rendue hors des
   * sections, en bas de l'ecran, pour les deux roles.</p>
   */
  const baseSections = user?.user_type === 'partner'
    ? [...buildPartnerSections(features), explorerPlannerSection, ...explorerSections]
    : [explorerPlannerSection, ...explorerSections];
  const sections: readonly MenuSection[] = staffSection ? [staffSection, ...baseSections] : baseSections;

  const navigate = (route: string) => {
    const destination = partnerSpaceLocked && route.startsWith('/(partner')
      ? '/(partner-dashboard)/dashboard'
      : route;
    traceProfileRuntime('PROFILE_MENU_NAVIGATION', { flow: 'profile-menu', viewerAuthUserId: user?.id ?? null, destination });
    router.push(destination as never);
  };
  /**
   * CP 7.2. Une fonction annoncée, et rien de plus.
   *
   * <p>Aucune navigation, aucun appel réseau : juste de quoi savoir que ça
   * existe et que ce n'est pas encore ouvert.</p>
   */
  const announceComingSoon = (label: string) => {
    traceProfileRuntime('PROFILE_MENU_COMING_SOON', { flow: 'profile-menu', destination: label });
    Alert.alert('Fonctionnalité à venir', `« ${label} » arrivera dans une prochaine version de YeYamo.`);
  };

  const confirmLogout = () => Alert.alert('Déconnexion', 'Voulez-vous vraiment vous déconnecter ?', [
    { text: 'Annuler', style: 'cancel' },
    { text: 'Se déconnecter', style: 'destructive', onPress: () => void logout() },
  ]);

  return (
    <SafeAreaView className="flex-1" edges={['top']} style={{ backgroundColor: colors.background }}>
      <View className="flex-row items-center border-b px-3 py-2" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center" accessibilityLabel="Retour"><Icon name="chevron-back" size={26} color={colors.text} /></TouchableOpacity>
        <Text className="ml-1 flex-1 text-xl font-extrabold" style={{ color: colors.text }}>Menu</Text>
      </View>
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: 36 }}>
        <View className="flex-row items-center px-5 pb-2 pt-5"><Avatar uri={user?.avatar_url ?? null} displayName={user?.display_name ?? 'Yeyamo'} size={48} /><View className="ml-3"><View className="flex-row items-center gap-1.5"><Text className="font-extrabold" style={{ color: colors.text }}>{user?.display_name}</Text>{/* CP 3.1. Le badge se lit du profil, pas du jeton de session : la session porte `is_certified: false` en dur. */}{myProfile.data?.certified ? <CertifiedBadge size="sm" /> : null}</View>{/* T2-D D2 : le pseudo seul ; « Partenaire » se lit en dessous. */}<Text className="text-xs" style={{ color: colors.textSecondary }}>@{user?.username}</Text>{myProfile.data?.certified ? <View className="mt-1 flex-row"><PartnerRoleTag /></View> : null}</View></View>
        {partnerSpaceLocked ? (
          <View className="px-4 pt-5">
            <TouchableOpacity
              onPress={() => router.push(partnerIdentityRequired ? '/partner-identity' : '/(partner-dashboard)/dashboard')}
              className="flex-row items-start p-4"
              style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.primary }}
              accessibilityRole="button"
              accessibilityLabel={partnerIdentityRequired
                ? "Terminer l'envoi de votre pièce d'identité"
                : 'Voir l’état de votre dossier partenaire'}
            >
              <Icon library="feather" name={partnerIdentityRequired ? 'alert-circle' : 'clock'} size={20} color={colors.primary} />
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>
                  {partnerIdentityRequired ? 'Dossier incomplet' : 'Dossier en cours de validation'}
                </Text>
                <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
                  {partnerIdentityRequired
                    ? 'Votre pièce d’identité n’a pas encore été envoyée. Votre espace partenaire s’ouvrira une fois votre dossier examiné.'
                    : 'Votre espace partenaire s’ouvrira dès que votre dossier sera approuvé. En attendant, vous pouvez utiliser YeYamo comme n’importe quel explorateur.'}
                </Text>
              </View>
              <Icon name="chevron-forward" size={18} color={colors.textMuted} />
            </TouchableOpacity>
          </View>
        ) : null}
        {sections.map(([title, items]) => <View key={title} className="px-4 pt-6"><Text className="mb-2 px-1 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>{title}</Text><View className="overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>{items.map(([icon, label, route, soon], index) => <MenuRow key={route} icon={icon} label={label} comingSoon={soon === 'soon'} badge={route.includes('notifications') ? unread.data : undefined} isLast={index === items.length - 1} onPress={() => (soon === 'soon' ? announceComingSoon(label) : navigate(route))} />)}</View></View>)}
        <View className="px-4 pt-6"><TouchableOpacity onPress={confirmLogout} className="flex-row items-center rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }} accessibilityLabel="Se déconnecter"><Icon name="log-out-outline" size={21} color={colors.primary} /><Text className="ml-3 font-bold text-[#EF4444]">Se déconnecter</Text></TouchableOpacity></View>
      </ScrollView>
    </SafeAreaView>
  );
}

function MenuRow({ icon, label, badge, isLast, onPress, comingSoon = false }: { icon: string; label: string; badge?: number; isLast: boolean; onPress: () => void; comingSoon?: boolean }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="flex-row items-center px-4 py-3.5" style={{ borderBottomWidth: isLast ? 0 : 1, borderColor: colors.border }} accessibilityRole="button" accessibilityLabel={comingSoon ? `${label} — bientôt disponible` : label}><View className="h-9 w-9 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}><Icon name={icon} size={19} color={comingSoon ? colors.textMuted : colors.text} /></View><Text className="ml-3 flex-1 text-sm font-semibold" style={{ color: comingSoon ? colors.textSecondary : colors.text }}>{label}</Text>{comingSoon ? <View className="mr-2 px-2 py-0.5" style={{ borderRadius: 12, backgroundColor: colors.elevated, borderWidth: 1, borderColor: colors.border }}><Text className="text-[10px] font-bold" style={{ color: colors.textSecondary }}>Bientôt</Text></View> : null}{badge ? <View className="mr-2 min-w-5 items-center rounded-full px-1.5 py-0.5" style={{ backgroundColor: colors.primary }}><Text className="text-[10px] font-bold text-white">{badge > 99 ? '99+' : badge}</Text></View> : null}{comingSoon ? null : <Icon name="chevron-forward" size={18} color={colors.textMuted} />}</TouchableOpacity>;
}
