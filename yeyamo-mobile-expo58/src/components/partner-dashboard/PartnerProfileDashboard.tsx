import { useRouter, type Href } from 'expo-router';
import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { recentActivities } from '@/features/partner-dashboard/mockData';
import { FEATURE_FLAGS } from '@/config/featureFlags';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerProfile, usePartnerStatistics } from '@/features/partner-dashboard/usePartnerDashboard';
import { usePartnerRoleSync } from '@/features/auth/usePartnerRoleSync';
import type { PartnerStatus } from '@/features/partner-dashboard/partner.api';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

const QUICK_ACTIONS = [
  { label: 'Mes œuvres', subtitle: 'Gérez votre catalogue', icon: 'color-palette-outline', route: '/(partner-dashboard)/artworks' },
  { label: 'Commandes d’œuvres', subtitle: 'Suivez les commandes', icon: 'receipt-outline', route: '/(partner-dashboard)/artwork-orders' },
  { label: 'Établissements', subtitle: 'Gérez vos lieux', icon: 'business-outline', route: '/(partner-dashboard)/establishments' },
  { label: 'Mes événements', subtitle: 'Créez, publiez, suivez les ventes', icon: 'calendar-outline', route: '/(partner-dashboard)/events' },
  // Memes regles d'activation que « Mes evenements » : l'entree vit dans
  // QUICK_ACTIONS, que `locked={!canPublish}` ferme hors APPROVED.
  { label: 'Mes activités et tables', subtitle: 'Offres réservables et créneaux', icon: 'calendar-number-outline', route: '/(partner-dashboard)/offers' },
] as const;

const BUSINESS_TOOLS = [
  { label: 'Publicité', subtitle: 'Développez votre audience', icon: 'megaphone-outline', route: '/(partner-dashboard)/campaigns' },
  { label: 'Promotions', subtitle: 'Animez vos offres', icon: 'pricetag-outline', route: '/(partner-dashboard)/promotions' },
  { label: 'Finances', subtitle: 'Suivez vos revenus', icon: 'wallet-outline', route: '/(partner-dashboard)/finance' },
  { label: 'Statistiques', subtitle: 'Analysez vos résultats', icon: 'stats-chart-outline', route: '/(partner-dashboard)/statistics' },
] as const;

const SECONDARY_ACTIONS = [
  { label: 'Mes billets', subtitle: 'Billets achetés', icon: 'ticket-outline', route: '/(profile)/tickets' },
  { label: 'Passeport YeYamo', subtitle: 'Badges et aventures', icon: 'airplane-outline', route: '/(social-graph)/passport' },
  { label: 'Notifications', subtitle: '3 nouvelles activités', icon: 'notifications-outline', route: '/(partner-dashboard)/notifications' },
  { label: 'Paramètres', subtitle: 'Compte professionnel', icon: 'settings-outline', route: '/(partner-dashboard)/settings' },
] as const;

type DashboardItem = {
  readonly label: string;
  readonly subtitle: string;
  readonly icon: string;
  readonly route: Href;
};

export function PartnerProfileDashboard() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const insets = useSafeAreaInsets();
  const profile = usePartnerProfile();
  const statistics = usePartnerStatistics();
  // R2-022 : le role PARTNER n'entre dans le jeton qu'au rafraichissement. Ce hook
  // le declenche a l'ouverture de cet ecran et a chaque retour au premier plan,
  // pour qu'un partenaire approuve pendant qu'il utilisait l'application n'attende
  // pas l'expiration de son jeton -- trente minutes.
  usePartnerRoleSync(profile.data?.status);
  // Hors APPROVED, le partenaire ne peut rien creer ni modifier : les entrees sont inertes.
  const canPublish = profile.data?.status === 'APPROVED';
  // Un dossier non valide ferme les entrees de creation. La suspension les ferme
  // aussi, mais le bandeau en dit deja la raison : inutile de la repeter ici.
  const lockedMessage = canPublish || profile.data?.status === 'SUSPENDED'
    ? undefined
    : 'Disponible après la validation de votre dossier.';
  const businessTools = BUSINESS_TOOLS.filter((item) =>
    (item.route !== '/(partner-dashboard)/campaigns' || FEATURE_FLAGS.campaigns_enabled)
    && (item.route !== '/(partner-dashboard)/promotions' || FEATURE_FLAGS.promotions_enabled)
    && (item.route !== '/(partner-dashboard)/finance' || FEATURE_FLAGS.partner_finance_enabled));

  return (
    <SafeScreen>
      <ScrollView contentContainerStyle={{ paddingBottom: insets.bottom + 30 }} showsVerticalScrollIndicator={false}>
        <View className="flex-row items-center px-4 pb-4 pt-3">
          <TouchableOpacity
            onPress={() => router.canGoBack() ? router.back() : router.replace('/(tabs)/profile')}
            className="mr-3 h-11 w-11 items-center justify-center rounded-full"
            style={{ backgroundColor: colors.elevated }}
            accessibilityRole="button"
            accessibilityLabel="Retour au profil"
          >
            <Icon name="arrow-back" size={22} color={colors.text} />
          </TouchableOpacity>
          <View className="flex-1">
            <Text className="text-2xl font-extrabold" style={{ color: colors.text }}>Dashboard</Text>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>Pilotez votre activité YeYamo</Text>
          </View>
          <TouchableOpacity onPress={() => router.push('/(partner-dashboard)/notifications')} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}>
            <Icon name="notifications-outline" size={23} color={colors.text} />
            <View className="absolute right-2 top-2 h-2.5 w-2.5 rounded-full border-2 border-white bg-[#EF4444]" />
          </TouchableOpacity>
        </View>

        <View className="mx-5 flex-row items-center rounded-2xl border p-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          <View className="h-16 w-16 items-center justify-center rounded-2xl bg-[#FEE2E2]"><Icon name="business-outline" size={27} color={colors.primary} /></View>
          <View className="ml-3 flex-1">
            <View className="flex-row items-center gap-1">
              <Text className="text-base font-bold" style={{ color: colors.text }}>{profile.data?.tradeName ?? profile.data?.legalName ?? 'Profil partenaire'}</Text>
              {profile.data?.status === 'APPROVED' ? <Icon name="checkmark-circle" size={16} color="#16A34A" /> : null}
            </View>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>Hôtel & Resort • Partenaire vérifié</Text>
          </View>
          <Icon name="chevron-forward" size={20} color={colors.textMuted} />
        </View>

        <SuspensionBanner status={profile.data?.status} reason={profile.data?.statusReason ?? null} />
        <DossierCard status={profile.data?.status} submittedAt={profile.data?.submittedAt ?? null} />

        <View className="mx-5 mt-4 rounded-2xl bg-[#EF4444] p-4">
          <View className="mb-4 flex-row items-center justify-between">
            <Text className="font-bold text-white">Aperçu aujourd’hui</Text>
            <Text className="text-xs text-white/80">Aujourd’hui⌄</Text>
          </View>
          <View className="flex-row">
            <Metric label="Vues" value={statistics.data?.metrics.views.toLocaleString('fr-FR') ?? '—'} change="" />
            <Metric label="Établissements" value={statistics.data?.metrics.establishments?.toLocaleString('fr-FR') ?? '—'} change="" divided />
            <Metric label="Publications" value={statistics.data?.metrics.publications?.toLocaleString('fr-FR') ?? '—'} change="" divided />
          </View>
        </View>

        <DashboardSection title="Accès rapides" items={QUICK_ACTIONS} locked={!canPublish} lockedMessage={lockedMessage} />
        <DashboardSection title="Outils business" items={businessTools} locked={!canPublish} lockedMessage={lockedMessage} />
        <DashboardSection title="Plus d’outils" items={SECONDARY_ACTIONS} />

        <SectionTitle title="Activité récente" />
        <View className="mx-5 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          {isDemo ? recentActivities.map((activity, index) => (
            <View key={activity.id} className="flex-row items-center p-3.5" style={{ borderBottomWidth: index === recentActivities.length - 1 ? 0 : 1, borderColor: colors.border }}>
              <View className="h-10 w-10 items-center justify-center rounded-full bg-[#FEE2E2]">
                <Icon name={activity.icon} size={19} color={colors.primary} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-sm font-semibold" style={{ color: colors.text }}>{activity.title}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{activity.subtitle}</Text>
              </View>
              <Icon name="chevron-forward" size={18} color={colors.textMuted} />
            </View>
          )) : <View className="p-5"><Text className="text-sm" style={{ color: colors.textSecondary }}>Les activités récentes seront affichées par le service partenaire.</Text></View>}
        </View>
      </ScrollView>
    </SafeScreen>
  );
}

/**
 * `locked` rend les entrees inertes : hors APPROVED, le partenaire ne peut rien
 * creer ni modifier. Les ecrans de consultation restent accessibles.
 */
function DashboardSection({ title, items, locked = false, lockedMessage }: { title: string; items: readonly DashboardItem[]; locked?: boolean; lockedMessage?: string }) {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);

  return (
    <>
      <SectionTitle title={title} />
      <View className="mx-5 flex-row flex-wrap justify-between">
        {items.map((item) => (
          <TouchableOpacity
            key={item.label}
            onPress={() => router.push(item.route)}
            disabled={locked}
            accessibilityState={{ disabled: locked }}
            className="mb-3 w-[48.5%] rounded-2xl border p-3.5"
            style={{ backgroundColor: colors.card, borderColor: colors.border, opacity: locked ? 0.5 : 1 }}
          >
            <View className="mb-3 h-10 w-10 items-center justify-center rounded-xl bg-[#FEE2E2]">
              <Icon name={item.icon} size={21} color={colors.primary} />
            </View>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{item.label}</Text>
            <Text className="mt-1 text-[11px]" style={{ color: colors.textSecondary }}>
              {locked && lockedMessage ? lockedMessage : item.subtitle}
            </Text>
          </TouchableOpacity>
        ))}
      </View>
    </>
  );
}

function Metric({ label, value, change, divided = false }: { label: string; value: string; change: string; divided?: boolean }) {
  return (
    <View className={`flex-1 ${divided ? 'border-l border-white/25 pl-3' : ''}`}>
      <Text className="text-xs text-white/80">{label}</Text>
      <Text className="mt-1 text-xl font-extrabold text-white">{value}</Text>
      {change ? (
        <View className="mt-1 flex-row items-center">
          <Icon name="trending-up" size={10} />
          <Text className="ml-1 text-[10px] font-semibold text-white">{change}</Text>
        </View>
      ) : null}
    </View>
  );
}

function SectionTitle({ title }: { title: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <Text className="mb-3 mt-6 px-5 text-base font-extrabold" style={{ color: colors.text }}>{title}</Text>;
}

/** Délai d'examen annoncé au partenaire. */
const REVIEW_HOURS = 24;

const DOSSIER_LABELS: Record<PartnerStatus, { title: string; detail: string; action: string | null }> = {
  DRAFT: { title: 'Dossier incomplet', detail: 'Il manque des informations ou la photo de votre pièce d’identité.', action: 'Compléter mon dossier' },
  NEEDS_INFO: { title: 'Compléments demandés', detail: 'Reprenez votre dossier puis renvoyez-le.', action: 'Compléter mon dossier' },
  REQUIRES_CHANGES: { title: 'Modifications demandées', detail: 'Reprenez votre dossier puis renvoyez-le.', action: 'Compléter mon dossier' },
  SUBMITTED: { title: 'Dossier en cours d’examen', detail: `Réponse sous ${REVIEW_HOURS} heures.`, action: 'Voir mon dossier' },
  UNDER_REVIEW: { title: 'Dossier en cours d’examen', detail: `Réponse sous ${REVIEW_HOURS} heures.`, action: 'Voir mon dossier' },
  REJECTED: { title: 'Dossier refusé', detail: 'Le motif figure dans votre dossier.', action: 'Voir le motif' },
  APPROVED: { title: 'Dossier validé', detail: 'Votre espace partenaire est ouvert.', action: null },
  SUSPENDED: { title: 'Compte suspendu', detail: 'Contactez l’assistance.', action: null },
  DELETED: { title: 'Dossier clos', detail: 'Ce dossier partenaire n’est plus actif.', action: null },
};

/**
 * L'etat du dossier, avec le chemin vers la premiere etape incomplete. Sans cette
 * carte, un partenaire au dossier incomplet voyait un tableau de bord vide sans
 * savoir ce qui lui manquait.
 */
function DossierCard({ status, submittedAt }: { status: PartnerStatus | undefined; submittedAt: string | null }) {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  if (!status) return null;
  const entry = DOSSIER_LABELS[status];
  if (!entry) return null;
  const sentOn = submittedAt ? new Date(submittedAt).toLocaleDateString('fr-FR') : null;
  const pending = status === 'DRAFT' || status === 'NEEDS_INFO' || status === 'REQUIRES_CHANGES';
  return (
    <View
      className="mx-5 mt-4 p-4"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: pending ? colors.primary : colors.border }}
    >
      <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>Espace partenaire</Text>
      <Text className="mt-1 text-base font-bold" style={{ color: colors.text }}>{entry.title}</Text>
      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
        {entry.detail}{sentOn && !pending ? ` Envoyé le ${sentOn}.` : ''}
      </Text>
      {entry.action ? (
        <TouchableOpacity
          onPress={() => router.push('/(partner-dashboard)/dossier')}
          accessibilityRole="button"
          className="mt-3 flex-row items-center justify-center px-4"
          style={{ minHeight: 44, borderRadius: 12, backgroundColor: colors.primary }}
        >
          <Text className="text-sm font-bold text-white">{entry.action}</Text>
        </TouchableOpacity>
      ) : null}
    </View>
  );
}

/**
 * Un partenaire suspendu voit d'abord pourquoi. Ses offres ne sont plus visibles et
 * il ne peut plus rien publier, mais il garde la lecture de ses ventes passees.
 */
function SuspensionBanner({ status, reason }: { status: PartnerStatus | undefined; reason: string | null }) {
  const colors = useThemeStore((state) => state.colors);
  if (status !== 'SUSPENDED') return null;
  return (
    <View className="mx-5 mt-4 p-4" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft, borderWidth: 1, borderColor: colors.danger }}>
      <View className="flex-row items-center">
        <Icon library="feather" name="alert-triangle" size={18} color={colors.danger} />
        <Text className="ml-2 text-sm font-bold" style={{ color: colors.danger }}>Compte partenaire suspendu</Text>
      </View>
      <Text className="mt-2 text-xs" style={{ color: colors.text }}>
        Votre compte partenaire est suspendu. Vos offres ne sont plus visibles.{reason ? ` Motif : ${reason}.` : ''}
      </Text>
      <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
        Vos ventes et vos reservations passees restent consultables.
      </Text>
    </View>
  );
}
