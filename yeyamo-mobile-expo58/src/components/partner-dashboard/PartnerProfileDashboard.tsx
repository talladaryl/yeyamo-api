import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { useRouter, type Href } from 'expo-router';
import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { recentActivities } from '@/features/partner-dashboard/mockData';
import { FEATURE_FLAGS } from '@/config/featureFlags';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerDashboard, usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { PartnerIndicators } from '@/components/partner-dashboard/PartnerIndicators';
import { usePartnerRoleSync } from '@/features/auth/usePartnerRoleSync';
import type { PartnerStatus } from '@/features/partner-dashboard/partner.api';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

function getQuickActions(translate: ReturnType<typeof useTypedT>) {
  return [
  { label: translate('partner.myArtwork'), subtitle: translate('partner.manageYourCatalog'), icon: 'color-palette-outline', route: '/(partner-dashboard)/artworks' },
  { label: translate('partner.artworkOrders'), subtitle: translate('partner.trackOrders'), icon: 'receipt-outline', route: '/(partner-dashboard)/artwork-orders' },
  { label: translate('partner.venues'), subtitle: translate('partner.manageYourPlaces'), icon: 'business-outline', route: '/(partner-dashboard)/establishments' },
  { label: translate('partner.myEvents'), subtitle: translate('partner.createPublishAndTrackSales2'), icon: 'calendar-outline', route: '/(partner-dashboard)/events' },
  // Memes regles d'activation que « Mes evenements » : l'entree vit dans
  // QUICK_ACTIONS, que `locked={!canPublish}` ferme hors APPROVED.
  { label: translate('partner.myActivitiesAndTables'), subtitle: translate('partner.bookableOffersAndTimeSlots'), icon: 'calendar-number-outline', route: '/(partner-dashboard)/offers' },
] as const;
}

function getBusinessTools(translate: ReturnType<typeof useTypedT>) {
  return [
  { label: translate('partner.advertising'), subtitle: translate('partner.growYourAudience'), icon: 'megaphone-outline', route: '/(partner-dashboard)/campaigns' },
  { label: translate('partner.specialOffers'), subtitle: translate('partner.promoteYourOffers'), icon: 'pricetag-outline', route: '/(partner-dashboard)/promotions' },
  { label: translate('partner.financialOverview'), subtitle: translate('partner.trackYourRevenue'), icon: 'wallet-outline', route: '/(partner-dashboard)/finance' },
  { label: translate('social.statistics'), subtitle: translate('partner.analyzeYourResults'), icon: 'stats-chart-outline', route: '/(partner-dashboard)/statistics' },
] as const;
}

function getSecondaryActions(translate: ReturnType<typeof useTypedT>) {
  return [
  { label: translate('profile.myTickets'), subtitle: translate('partner.purchasedTickets'), icon: 'ticket-outline', route: '/(profile)/tickets' },
  { label: translate('social.yeyamoPassport'), subtitle: translate('partner.badgesAndAdventures'), icon: 'airplane-outline', route: '/(social-graph)/passport' },
  { label: translate('profile.notifications'), subtitle: translate('partner.label3NewActivities'), icon: 'notifications-outline', route: '/(partner-dashboard)/notifications' },
  { label: translate('profile.settings'), subtitle: translate('partner.businessAccount'), icon: 'settings-outline', route: '/(partner-dashboard)/settings' },
] as const;
}

type DashboardItem = {
  readonly label: string;
  readonly subtitle: string;
  readonly icon: string;
  readonly route: Href;
};

export function PartnerProfileDashboard() {
  const translate = useTypedT();
  const QUICK_ACTIONS = getQuickActions(translate);
  const BUSINESS_TOOLS = getBusinessTools(translate);
  const SECONDARY_ACTIONS = getSecondaryActions(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const insets = useSafeAreaInsets();
  const profile = usePartnerProfile();
  const dashboard = usePartnerDashboard();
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
    : translate('partner.availableAfterApplicationApproval');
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
            accessibilityLabel={translate('partner.backToProfile')}
          >
            <Icon name="arrow-back" size={22} color={colors.text} />
          </TouchableOpacity>
          <View className="flex-1">
            <Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{translate('partner.overview')}</Text>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{translate('partner.manageYourYeyamoBusiness')}</Text>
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
              <Text className="text-base font-bold" style={{ color: colors.text }}>{profile.data?.tradeName ?? profile.data?.legalName ?? translate('partner.partnerProfile')}</Text>
              {profile.data?.status === 'APPROVED' ? <Icon name="checkmark-circle" size={16} color="#16A34A" /> : null}
            </View>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{translate('partner.hotelResortVerifiedPartner')}</Text>
          </View>
          <Icon name="chevron-forward" size={20} color={colors.textMuted} />
        </View>

        <SuspensionBanner status={profile.data?.status} reason={profile.data?.statusReason ?? null} />
        <DossierCard status={profile.data?.status} submittedAt={profile.data?.submittedAt ?? null} />

        {/*
          * G4 R76. Les indicateurs viennent d'une seule lecture bornee a la
          * periode, et le partenaire est lu dans le jeton. L'ancien bloc
          * additionnait les vues de TOUTE la serie en l'appelant « Aujourd'hui »,
          * affichait « Publications » qui valait toujours nul, et nommait
          * « Vues » un compteur qui ne comptait que les publications.
          */}
        <PartnerIndicators summary={dashboard.data} isLoading={dashboard.isLoading} />

        <DashboardSection title={translate('partner.shortcuts')} items={QUICK_ACTIONS} locked={!canPublish} lockedMessage={lockedMessage} />
        <DashboardSection title={translate('partner.businessTools')} items={businessTools} locked={!canPublish} lockedMessage={lockedMessage} />
        <DashboardSection title={translate('partner.moreTools')} items={SECONDARY_ACTIONS} />

        <SectionTitle title={translate('partner.recentActivity')} />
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
          )) : <View className="p-5"><Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('partner.yourRecentPartnerActivityWillAppearHere')}</Text></View>}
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

function SectionTitle({ title }: { title: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <Text className="mb-3 mt-6 px-5 text-base font-extrabold" style={{ color: colors.text }}>{title}</Text>;
}

/** Délai d'examen annoncé au partenaire. */
const REVIEW_HOURS = 24;

function getDossierLabels(translate: ReturnType<typeof useTypedT>): Record<PartnerStatus, { title: string; detail: string; action: string | null }> {
  return {
  DRAFT: { title: translate('profile.incompleteApplication'), detail: translate('partner.someDetailsOrAnIdPhotoAre'), action: translate('partner.completeMyApplication') },
  NEEDS_INFO: { title: translate('partner.moreInformationRequested'), detail: translate('partner.reviewYourApplicationAndResubmitIt'), action: translate('partner.completeMyApplication') },
  REQUIRES_CHANGES: { title: translate('partner.changesRequested'), detail: translate('partner.reviewYourApplicationAndResubmitIt'), action: translate('partner.completeMyApplication') },
  SUBMITTED: { title: translate('partner.applicationUnderReview'), detail: translate('partner.reviewHours', { hours: REVIEW_HOURS }), action: translate('partner.viewMyApplication') },
  UNDER_REVIEW: { title: translate('partner.applicationUnderReview'), detail: translate('partner.reviewHours', { hours: REVIEW_HOURS }), action: translate('partner.viewMyApplication') },
  REJECTED: { title: translate('partner.applicationRejected'), detail: translate('partner.youCanFindTheReasonInYour'), action: translate('partner.viewReason') },
  APPROVED: { title: translate('partner.applicationApproved'), detail: translate('partner.yourPartnerAreaIsOpen'), action: null },
  SUSPENDED: { title: translate('partner.accountSuspended'), detail: translate('partner.contactSupport'), action: null },
  DELETED: { title: translate('partner.applicationClosed'), detail: translate('partner.thisPartnerApplicationIsNoLongerActive2'), action: null },
};
}

/**
 * L'etat du dossier, avec le chemin vers la premiere etape incomplete. Sans cette
 * carte, un partenaire au dossier incomplet voyait un tableau de bord vide sans
 * savoir ce qui lui manquait.
 */
function DossierCard({ status, submittedAt }: { status: PartnerStatus | undefined; submittedAt: string | null }) {
  const translate = useTypedT();
  const DOSSIER_LABELS = getDossierLabels(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  if (!status) return null;
  const entry = DOSSIER_LABELS[status];
  if (!entry) return null;
  const sentOn = submittedAt ? localized.formatDate(new Date(submittedAt)) : null;
  const pending = status === 'DRAFT' || status === 'NEEDS_INFO' || status === 'REQUIRES_CHANGES';
  return (
    <View
      className="mx-5 mt-4 p-4"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: pending ? colors.primary : colors.border }}
    >
      <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('partner.partnerArea2')}</Text>
      <Text className="mt-1 text-base font-bold" style={{ color: colors.text }}>{entry.title}</Text>
      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
        {entry.detail}{sentOn && !pending ? translate('partner.sentOnV0', { v0: String(sentOn) }) : ''}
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
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  if (status !== 'SUSPENDED') return null;
  return (
    <View className="mx-5 mt-4 p-4" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft, borderWidth: 1, borderColor: colors.danger }}>
      <View className="flex-row items-center">
        <Icon library="feather" name="alert-triangle" size={18} color={colors.danger} />
        <Text className="ml-2 text-sm font-bold" style={{ color: colors.danger }}>{translate('partner.partnerAccountSuspended')}</Text>
      </View>
      <Text className="mt-2 text-xs" style={{ color: colors.text }}>
        {translate('partner.yourPartnerAccountIsSuspendedYourOffers')}{reason ? translate('partner.reasonV0', { v0: String(reason) }) : ''}
      </Text>
      <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
        {translate('partner.youCanStillViewPastSalesAnd')}
      </Text>
    </View>
  );
}
