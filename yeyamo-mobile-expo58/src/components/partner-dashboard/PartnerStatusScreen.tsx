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
    return <SafeScreen><LoadingState label="Vérification de votre dossier…" /></SafeScreen>;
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
            title="Aucun dossier partenaire"
            message="Votre compte n'a pas encore de dossier professionnel. Créez-le pour ouvrir votre espace partenaire."
            primary={{ label: 'Créer mon dossier', onPress: () => router.replace('/(auth)/register-partner') }}
          />
        ) : (
          <ErrorState
            title="Impossible de lire votre dossier"
            message="Vérifiez votre connexion, puis réessayez."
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
          title="Dossier incomplet"
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? "Votre pièce d'identité n'a pas encore été acceptée. Reprenez la dernière étape pour l'envoyer."}
          primary={{ label: 'Reprendre mon dossier', onPress: () => router.replace('/partner-identity') }}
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
          title="Dossier refusé"
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? "Votre dossier n'a pas été retenu. L'assistance peut vous en dire la raison."}
          primary={{ label: 'Contacter le support', onPress: () => void Linking.openURL(`mailto:${SUPPORT_EMAIL}`) }}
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
          title="Compte partenaire suspendu"
          message={profile.data?.statusReason
            ?? profile.data?.reviewComment
            ?? 'Vos offres ne sont plus visibles. Contactez l’assistance pour rétablir votre compte.'}
          primary={{ label: 'Contacter le support', onPress: () => void Linking.openURL(`mailto:${SUPPORT_EMAIL}`) }}
        />
      </SafeScreen>
    );
  }

  // Reste : SUBMITTED, UNDER_REVIEW, DELETED, et APPROVED sans le role dans le
  // jeton -- ce dernier cas se resout par « Actualiser », qui relit et rafraichit.
  const sentOn = profile.data?.submittedAt
    ? new Date(profile.data.submittedAt).toLocaleDateString('fr-FR')
    : null;
  const inReview = IN_REVIEW.has(access.status) || access.status === 'APPROVED';
  return (
    <SafeScreen>
      <StatusCard
        icon="clock"
        title={inReview ? `Dossier en cours de validation${access.status ? ` · ${access.status}` : ''}` : 'Dossier clos'}
        /*
         * T2-A 4.1. Ce qui attend, et ce qui s'ouvrira.
         *
         * <p>Le message annonçait le délai sans dire ce que la validation
         * débloque : la personne voyait un onglet « Créer » fermé sans savoir
         * ce qu'elle y retrouverait. Le statut du dossier et sa date d'envoi
         * restent affichés juste en dessous.</p>
         */
        message={inReview
          ? `Votre compte partenaire est en attente de validation. La publication de lieux, d'événements, d'offres et d'œuvres sera disponible après vérification. Réponse sous ${REVIEW_HOURS} heures.${sentOn ? ` Dossier envoyé le ${sentOn}.` : ''}`
          : "Ce dossier partenaire n'est plus actif."}
        primary={inReview
          ? { label: 'Actualiser', onPress: () => void refresh(), isLoading: refreshing }
          : undefined}
      />
      {inReview ? (
        <Text className="px-6 pb-6 text-center text-xs leading-5" style={{ color: colors.textSecondary }}>
          En attendant, vous pouvez utiliser YeYamo comme n’importe quel explorateur.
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
            label="Revenir à YeYamo"
            variant="outline"
            onPress={() => (router.canGoBack() ? router.back() : router.replace('/(tabs)'))}
          />
        </View>
      </View>
    </ScrollView>
  );
}
