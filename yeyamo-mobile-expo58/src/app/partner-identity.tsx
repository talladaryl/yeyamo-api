import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Platform, ScrollView, KeyboardAvoidingView, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { ErrorState } from '@/components/ui/ViewStates';
import { IdentityDocumentStep } from '@/components/partner-dashboard/IdentityDocumentStep';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import {
  currentKind,
  expectedSides,
  type DocumentSide,
  type IdentityDocumentKind,
} from '@/features/partner-dashboard/partner-documents.api';
import {
  documentFor,
  useKycRequirements,
  usePartnerDocuments,
  useRemoveIdentityPhoto,
  useSubmitDossier,
} from '@/features/partner-dashboard/usePartnerDossier';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

/** Delai d'examen annonce au partenaire, le meme que dans le dossier. */
const REVIEW_HOURS = 24;

/**
 * Etape 5 sur 5 de l'inscription partenaire : la piece d'identite.
 *
 * <p>C2 F1. `POST /api/v1/partners/me/documents` exige un profil partenaire
 * existant -- `PartnerService.addDocument` appelle `owned(owner)`, qui rend 404
 * `PARTNER_NOT_FOUND` (PartnerService.java:90 et :225). La piece ne peut donc pas
 * etre envoyee avant l'etape 4 : l'inscription cree le dossier a la fin de
 * l'etape 4, et cet ecran enchaine immediatement.</p>
 *
 * <p>Pourquoi une route RACINE et non `(auth)/...` : le garde de navigation de
 * `_layout.tsx` renvoie au fil toute route du groupe `(auth)` des que les centres
 * d'interet sont choisis. Un partenaire revenant finir sa piece serait donc
 * expulse. `partner-identity` suit le precedent de `interests` : une route racine
 * que le garde connait et laisse tranquille.</p>
 *
 * <p>`IdentityDocumentStep` est reutilise tel quel, sans copie : c'est lui qui porte
 * les regles de C1 S4 (CNI recto et verso, passeport recto, JPEG, EXIF supprime,
 * aucune trace d'image).</p>
 */
export default function PartnerIdentityScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profileQuery = usePartnerProfile();
  const profile = profileQuery.data;

  const documentsQuery = usePartnerDocuments(Boolean(profile));
  const requirementsQuery = useKycRequirements(profile?.primaryCountryCode, profile?.businessType);
  const removePhoto = useRemoveIdentityPhoto();
  const submit = useSubmitDossier();

  const [kind, setKind] = useState<IdentityDocumentKind | null>(null);
  const [missingSide, setMissingSide] = useState<DocumentSide | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [sent, setSent] = useState(false);

  const stored = documentsQuery.data;
  useEffect(() => {
    if (kind === null) setKind(currentKind(stored ?? []));
  }, [stored, kind]);

  const sides = useMemo(
    () => (kind ? expectedSides(requirementsQuery.data, kind) : []),
    [kind, requirementsQuery.data],
  );
  const complete = Boolean(kind) && sides.length > 0
    && sides.every((side) => documentFor(stored, kind!, side));

  const changeKind = async (next: IdentityDocumentKind) => {
    const obsolete = (stored ?? []).filter(
      (item) => item.type === 'OWNER_IDENTITY' && item.identityKind && item.identityKind !== next,
    );
    setKind(next);
    setMissingSide(null);
    for (const document of obsolete) {
      await removePhoto.mutateAsync(document.id).catch(() => undefined);
    }
  };

  const send = async () => {
    setSubmitError(null);
    try {
      await submit.mutateAsync();
      await profileQuery.refetch();
      setSent(true);
    } catch (error) {
      const normalized = normalizeApiError(error);
      // Le serveur nomme la face qui manque : on la met en evidence au lieu de
      // laisser le partenaire chercher laquelle reprendre.
      if (normalized.code === 'PARTNER_DOCUMENTS_MISSING') {
        const missing = normalized.missingDocuments?.find((value) => value.includes(':'));
        const side = missing?.split(':').pop();
        setMissingSide(side === 'BACK' ? 'BACK' : side === 'FRONT' ? 'FRONT' : null);
      }
      setSubmitError(getUserMessage(error));
    }
  };

  if (profileQuery.isPending) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View>
      </SafeScreen>
    );
  }

  // Le dossier n'a pas pu etre cree a l'etape 4 : on ne pretend pas que la piece
  // peut partir, puisque l'endpoint exige le profil.
  if (!profile) {
    return (
      <SafeScreen>
        <ErrorState
          title={translate('ui.partnerApplicationNotFound')}
          message={translate('ui.weCouldntRetrieveYourApplicationCheckYour')}
          retry={() => void profileQuery.refetch()}
        />
      </SafeScreen>
    );
  }

  if (sent) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center px-8">
          <View
            className="items-center justify-center"
            style={{ width: 64, height: 64, borderRadius: 18, backgroundColor: colors.accentSoft }}
          >
            <Icon library="feather" name="clock" size={28} color={colors.primary} />
          </View>
          <Text className="mt-6 text-center text-xl font-extrabold" style={{ color: colors.text }}>
            {translate('ui.applicationSubmittedAndAwaitingApproval')}
          </Text>
          <Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>
            {translate('ui.wellReviewYourApplicationWithin')} {REVIEW_HOURS} {translate('ui.hoursYouCanKeepUsingYeyamoIn')}
          </Text>
          <View className="mt-7 w-full">
            <Button label={translate('ui.continueToYeyamo')} onPress={() => router.replace('/(tabs)')} />
          </View>
        </View>
      </SafeScreen>
    );
  }

  return (
    <SafeScreen>
      <View className="px-5 pb-1 pt-2">
        <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('auth.partnerScreen.title')}</Text>
      </View>
      <View className="px-5 pt-2">
        <YeyamoFormProgress
          currentStep={5}
          totalSteps={5}
          label={translate('auth.partnerScreen.progressLabel')}
          description={translate('ui.lastStep')}
        />
      </View>
      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ paddingHorizontal: 20, paddingBottom: 40 }}>
          <IdentityDocumentStep
            documents={stored}
            requirements={requirementsQuery.data}
            selectedKind={kind}
            onSelectKind={(next) => void changeKind(next)}
            highlighted={missingSide}
          />

          {submitError ? (
            <Text className="mt-5 text-sm" style={{ color: colors.danger }}>{submitError}</Text>
          ) : null}

          <View className="mt-7">
            <Button
              label={translate('coachmarks.done')}
              onPress={() => void send()}
              disabled={!complete || submit.isPending}
              isLoading={submit.isPending}
            />
            {!complete ? (
              <Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>
                {kind
                  ? translate('ui.uploadAllRequiredSidesToFinishSigning')
                  : translate('ui.chooseAnIdTypeToFinishSigning')}
              </Text>
            ) : null}
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}
