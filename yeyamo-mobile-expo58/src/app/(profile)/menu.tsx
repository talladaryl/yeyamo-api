import { useTypedT } from '@/features/language/useT';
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

function getExplorerSections(translate: ReturnType<typeof useTypedT>) {
  return [
  [translate('profile.quickAccess'), [['images-outline', translate('profile.myPosts'), '/(profile)/publications'], ['archive-outline', translate('profile.archivedItems'), '/(profile)/archives'], ['heart-outline', translate('profile.myFavorites'), '/(profile)/favorites'], ['calendar-outline', translate('profile.events'), '/(profile)/events'], ['star-outline', translate('profile.reviews'), '/(profile)/reviews'], ['notifications-outline', translate('profile.notifications'), '/(profile)/notifications'], ['settings-outline', translate('profile.settings'), '/(profile)/settings']]],
  [translate('profile.socialNetwork'), [['search-outline', translate('profile.searchUsers2'), '/(profile)/search'], ['people-outline', translate('profile.suggestedAccounts'), '/(profile)/suggestions'], ['person-add-outline', translate('profile.findFriends'), '/(profile)/find-friends'], ['pulse-outline', translate('profile.networkActivity'), '/(profile)/activity'], ['options-outline', translate('profile.socialNetworkSettings'), '/(profile)/social-settings'], ['airplane-outline', translate('profile.yeyamoPassport'), '/(social-graph)/passport']]],
  [translate('profile.myActivities'), [['ticket-outline', translate('profile.myTickets'), '/(profile)/tickets'], ['calendar-number-outline', translate('partner.myBookings'), '/(profile)/reservations'], ['location-outline', translate('profile.myPlaceSuggestions'), '/(profile)/place-suggestions'], ['albums-outline', translate('collections.myCollections'), '/(collections)']]],
  [translate('profile.cultureAndDiscovery'), [['language-outline', translate('profile.languageProgress'), '/(profile)/language-progress'], ['leaf-outline', translate('profile.myCulturalContributions'), '/(profile)/culture-contributions'], ['trophy-outline', translate('profile.myCulturalChallenges'), '/(profile)/culture-challenges'], ['color-palette-outline', translate('profile.savedArtwork'), '/(profile)/saved-artworks'], ['people-circle-outline', translate('profile.artisansIFollow'), '/(profile)/followed-artisans'], ['receipt-outline', translate('partner.artworkOrders'), '/(profile)/artwork-orders']]],
] as const;
}
function getExplorerPlannerSection(translate: ReturnType<typeof useTypedT>) {
  return [translate('adventure.title'), [['calendar-clear-outline', translate('profile.manageYourPlans'), '/(profile)/plannings']]] as const;
}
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
function buildPartnerSections(translate: ReturnType<typeof useTypedT>, features: V1Features): readonly MenuSection[] {
  const management: MenuEntry[] = [
    ['business-outline', translate('partner.myVenues'), '/(partner-dashboard)/establishments'],
    ['calendar-outline', translate('partner.myEvents'), '/(partner-dashboard)/events'],
  ];
  if (features.partnerReservations) {
    management.push(['calendar-number-outline', translate('profile.reservations'), '/(partner-dashboard)/reservations']);
  }
  if (features.partnerReviews) {
    management.push(['star-outline', translate('partner.customerReviews'), '/(partner-dashboard)/reviews']);
  }
  return [
    [translate('profile.partnerManagement'), management],
    [translate('profile.createAndPublish'), [['add-circle-outline', translate('create.addAVenue'), '/(partner)/add-place-step1'], ['calendar-clear-outline', translate('partner.createAnEvent'), '/(partner-dashboard)/events/create'], ['images-outline', translate('create.newPost'), '/(create)/publication'], ['book-outline', translate('profile.shareAStory'), '/(partner)/story']]],
    [translate('partner.businessAccount'), [['stats-chart-outline', translate('partner.dashboard'), '/(partner-dashboard)/statistics'], ['settings-outline', translate('profile.partnerSettings'), '/(partner-dashboard)/settings'], ['help-circle-outline', translate('profile.helpAndSupport'), '/(profile)/support']]],
    // CP 7.2. Prévues, et dites comme telles. Le profil Docker `later` porte
    // campaign-service et ads-delivery-service : rien n'est appelable aujourd'hui.
    [translate('profile.promote'), [
      ['megaphone-outline', translate('partner.createACampaign'), '/(partner-dashboard)/campaigns', 'soon'],
      ['pricetag-outline', translate('profile.createAnAd'), '/(partner-dashboard)/ads', 'soon'],
    ]],
  ];
}

export default function ProfileMenuScreen() {
  const translate = useTypedT();
  const explorerSections = getExplorerSections(translate);
  const explorerPlannerSection = getExplorerPlannerSection(translate);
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
    ? [translate('profile.ticketChecks'), [['scan-outline', translate('profile.ticketChecks'), '/(profile)/staff-events'] as MenuEntry]]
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
    ? [...buildPartnerSections(translate, features), explorerPlannerSection, ...explorerSections]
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
    Alert.alert(translate('profile.comingSoon'), translate('profile.v0WillBeAvailableInAFuture', { v0: String(label) }));
  };

  const confirmLogout = () => Alert.alert(translate('auth.logout'), translate('profile.areYouSureYouWantToSign'), [
    { text: translate('common.cancel'), style: 'cancel' },
    { text: translate('partner.signOut'), style: 'destructive', onPress: () => void logout() },
  ]);

  return (
    <SafeAreaView className="flex-1" edges={['top']} style={{ backgroundColor: colors.background }}>
      <View className="flex-row items-center border-b px-3 py-2" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center" accessibilityLabel={translate('common.back')}><Icon name="chevron-back" size={26} color={colors.text} /></TouchableOpacity>
        <Text className="ml-1 flex-1 text-xl font-extrabold" style={{ color: colors.text }}>{translate('profile.profileMenu')}</Text>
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
                ? translate('profile.finishUploadingYourId')
                : translate('profile.checkYourPartnerApplication')}
            >
              <Icon library="feather" name={partnerIdentityRequired ? 'alert-circle' : 'clock'} size={20} color={colors.primary} />
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>
                  {partnerIdentityRequired ? translate('profile.incompleteApplication') : translate('profile.applicationPendingApproval')}
                </Text>
                <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
                  {partnerIdentityRequired
                    ? translate('profile.yourIdHasntBeenUploadedYetYoull')
                    : translate('profile.yourPartnerAreaWillOpenOnceYour')}
                </Text>
              </View>
              <Icon name="chevron-forward" size={18} color={colors.textMuted} />
            </TouchableOpacity>
          </View>
        ) : null}
        {sections.map(([title, items]) => <View key={title} className="px-4 pt-6"><Text className="mb-2 px-1 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>{title}</Text><View className="overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>{items.map(([icon, label, route, soon], index) => <MenuRow key={route} icon={icon} label={label} comingSoon={soon === 'soon'} badge={route.includes('notifications') ? unread.data : undefined} isLast={index === items.length - 1} onPress={() => (soon === 'soon' ? announceComingSoon(label) : navigate(route))} />)}</View></View>)}
        <View className="px-4 pt-6"><TouchableOpacity onPress={confirmLogout} className="flex-row items-center rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }} accessibilityLabel={translate('partner.signOut')}><Icon name="log-out-outline" size={21} color={colors.primary} /><Text className="ml-3 font-bold text-[#EF4444]">{translate('partner.signOut')}</Text></TouchableOpacity></View>
      </ScrollView>
    </SafeAreaView>
  );
}

function MenuRow({ icon, label, badge, isLast, onPress, comingSoon = false }: { icon: string; label: string; badge?: number; isLast: boolean; onPress: () => void; comingSoon?: boolean }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="flex-row items-center px-4 py-3.5" style={{ borderBottomWidth: isLast ? 0 : 1, borderColor: colors.border }} accessibilityRole="button" accessibilityLabel={comingSoon ? translate('profile.v0ComingSoon', { v0: String(label) }) : label}><View className="h-9 w-9 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}><Icon name={icon} size={19} color={comingSoon ? colors.textMuted : colors.text} /></View><Text className="ml-3 flex-1 text-sm font-semibold" style={{ color: comingSoon ? colors.textSecondary : colors.text }}>{label}</Text>{comingSoon ? <View className="mr-2 px-2 py-0.5" style={{ borderRadius: 12, backgroundColor: colors.elevated, borderWidth: 1, borderColor: colors.border }}><Text className="text-[10px] font-bold" style={{ color: colors.textSecondary }}>{translate('profile.soon')}</Text></View> : null}{badge ? <View className="mr-2 min-w-5 items-center rounded-full px-1.5 py-0.5" style={{ backgroundColor: colors.primary }}><Text className="text-[10px] font-bold text-white">{badge > 99 ? '99+' : badge}</Text></View> : null}{comingSoon ? null : <Icon name="chevron-forward" size={18} color={colors.textMuted} />}</TouchableOpacity>;
}
