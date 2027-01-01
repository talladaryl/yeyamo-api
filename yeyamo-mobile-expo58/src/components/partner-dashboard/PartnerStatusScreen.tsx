import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { useCallback, useState } from 'react';
import { Linking, ScrollView, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { useThemeStore } from '@/features/theme/theme.store';
import { syncPartnerRole } from '@/features/auth/partner-role.sync';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import type { PartnerStatus } from '@/features/partner-dashboard/partner.api';

/** L'adresse de l'assistance, pour un dossier refuse. */
const SUPPORT_EMAIL = 'support@yeyamo.com';
/** Le delai d'examen annonce, le meme que partout ailleurs dans le parcours. */
const REVIEW_HOURS = 24;

/** Les statuts qui attendent quelque chose du partenaire. */
const INCOMPLETE = new Set<PartnerStatus>(['DRAFT', 'NEEDS_INFO', 'REQUIRES_CHANGES']);
/** Les statuts ou le dossier est entre les mains de l'equipe de verification. */
const IN_REVIEW = new Set<PartnerStatus>(['SUBMITTED', 'UNDER_REVIEW']);

/**
 * Le seul ecran que voit un partenaire non approuve (C3 M1.3).
 *
 * <p>Il remplace les ecrans enfants de `(partner-dashboard)` : c'est le layout du
 * groupe qui le rend, de sorte qu'aucune route directe ne contourne le garde. Il
 * n'offre aucune action reservee aux partenaires et ne declenche aucune requete
 * qui exige le role `PARTNER` -- la cause des sept `GET /places/me` en 403 que
 * Daryl a mesures.</p>
 */
export function PartnerStatusScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const access = usePartnerAccess();
  const profile = usePartnerProfile();
  const [refreshing, setRefreshing] = useState(false);

  /**
   * « Actualiser » relit le statut, et force un rafraichissement du jeton quand le
   * statut est devenu `APPROVED` : c'est la seule facon d'obtenir le role `PARTNER`
   * sans attendre l'expiration du jeton, qui dure trente minutes.
   */
  const refresh = useCallback(async () => {
    setRefreshing(true);
    try {
      const next = await profile.refetch();
      await syncPartnerRole(next.data?.status ?? access.status);
      // Le statut relu peut avoir change le role : une seconde lecture donne a
      // `usePartnerAccess` le jeton a jour sans que la personne touche a rien.
      await profile.refetch();
    } finally {
      setRefreshing(false);
    }
  }, [access.status, profile]);

  if (access.isLoading) {
    return <SafeScreen><LoadingState label={translate('partner.checkingYourApplication')} /></SafeScreen>;
  }

  // Aucun statut et une erreur : on ne conclut rien. Ni porte ouverte, ni ecran
  // vide -- l'erreur est dite, avec « Reessayer ». C'est la regle de C1 S2.
  if (!access.status) {
    const notFound = (profile.error as { status?: number } | null)?.status === 404;
    return (
      <SafeScreen>
        {notFound ? (
          <StatusCard
            icon="briefcase"
            title={translate('partner.noPartnerApplication')}
            message={translate('partner.createABusinessApplicationToAccessYour')}
            primary={{ label: translate('partner.createMyApplication'), onPress: () => router.replace('/(auth)/register-partner') }}
          />
        ) : (
          <ErrorState
            title={translate('partner.couldntLoadYourApplication')}
            message={translate('partner.checkYourConnectionAndTryAgain')}
            retry={() => void profile.refetch()}
          />
        )}
      </SafeScreen>
    );
  }

  if (INCOMPLETE.has(access.status)) {
    return (
      <SafeScreen>
        <StatusCard
          icon="alert-circle"
          title={translate('profile.incompleteApplication')}
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? translate('partner.yourIdHasntBeenAcceptedYetReturn')}
          primary={{ label: translate('partner.resumeApplication'), onPress: () => router.replace('/partner-identity') }}
        />
      </SafeScreen>
    );
  }

  if (access.status === 'REJECTED') {
    return (
      <SafeScreen>
        <StatusCard
          icon="x-circle"
          tone="danger"
          title={translate('partner.applicationRejected')}
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? translate('partner.yourApplicationWasntAcceptedContactSupportFor')}
          primary={{ label: translate('support.contact'), onPress: () => void Linking.openURL(`mailto:${SUPPORT_EMAIL}`) }}
        />
      </SafeScreen>
    );
  }

  if (access.status === 'SUSPENDED') {
    return (
      <SafeScreen>
        <StatusCard
          icon="alert-triangle"
          tone="danger"
          title={translate('partner.partnerAccountSuspended')}
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? translate('partner.yourOffersAreHiddenContactSupportTo')}
          primary={{ label: translate('support.contact'), onPress: () => void Linking.openURL(`mailto:${SUPPORT_EMAIL}`) }}
        />
      </SafeScreen>
    );
  }

  // Reste : SUBMITTED, UNDER_REVIEW, DELETED, et APPROVED sans le role dans le
  // jeton -- ce dernier cas se resout par « Actualiser », qui relit et rafraichit.
  const sentOn = profile.data?.submittedAt
    ? localized.formatDate(new Date(profile.data.submittedAt))
    : null;
  const inReview = IN_REVIEW.has(access.status) || access.status === 'APPROVED';
  return (
    <SafeScreen>
      <StatusCard
        icon="clock"
        title={inReview ? translate('partner.applicationUnderReviewV0', { v0: String(access.status ? ` · ${access.status}` : '') }) : translate('partner.applicationClosed')}
        /*
         * T2-A 4.1. Ce qui attend, et ce qui s'ouvrira.
         *
         * <p>Le message annonçait le délai sans dire ce que la validation
         * débloque : la personne voyait un onglet « Créer » fermé sans savoir
         * ce qu'elle y retrouverait. Le statut du dossier et sa date d'envoi
         * restent affichés juste en dessous.</p>
         */
        message={inReview
          ? translate('partner.yourPartnerAccountIsPendingApprovalYou', { v0: String(REVIEW_HOURS), v1: String(sentOn ? translate('partner.sentDate', { date: sentOn }) : '') })
          : translate('partner.thisPartnerApplicationIsNoLongerActive')}
        primary={inReview
          ? { label: translate('partner.refresh'), onPress: () => void refresh(), isLoading: refreshing }
          : undefined}
      />
      {inReview ? (
        <Text className="px-6 pb-6 text-center text-xs leading-5" style={{ color: colors.textSecondary }}>
          {translate('partner.youCanStillUseYeyamoAsAn')}
        </Text>
      ) : null}
    </SafeScreen>
  );
}

/** La carte d'etat : plate, un seul rayon, une seule action. */
function StatusCard({
  icon, title, message, primary, tone = 'neutral',
}: {
  icon: string;
  title: string;
  message: string;
  primary?: { label: string; onPress: () => void; isLoading?: boolean };
  tone?: 'neutral' | 'danger';
}) {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const accent = tone === 'danger' ? colors.danger : colors.primary;
  return (
    <ScrollView contentContainerStyle={{ flexGrow: 1, justifyContent: 'center', padding: 24 }}>
      <View
        className="p-6"
        style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
      >
        <View
          className="h-14 w-14 items-center justify-center"
          style={{ borderRadius: 12, backgroundColor: colors.elevated }}
        >
          <Icon library="feather" name={icon} size={26} color={accent} />
        </View>
        <Text className="mt-4 text-xl font-extrabold" style={{ color: colors.text }}>{title}</Text>
        <Text className="mt-2 text-sm leading-6" style={{ color: colors.textSecondary }}>{message}</Text>
        {primary ? (
          <View className="mt-6">
            <Button label={primary.label} onPress={primary.onPress} isLoading={primary.isLoading ?? false} />
          </View>
        ) : null}
        <View className="mt-3">
          <Button
            label={translate('partner.returnToYeyamo')}
            variant="outline"
            onPress={() => (router.canGoBack() ? router.back() : router.replace('/(tabs)'))}
          />
        </View>
      </View>
    </ScrollView>
  );
}
