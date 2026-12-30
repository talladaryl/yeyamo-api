import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { IdentityDocumentStep } from '@/components/partner-dashboard/IdentityDocumentStep';
import { useThemeStore } from '@/features/theme/theme.store';
import { BUSINESS_TYPES, businessTypeLabel } from '@/features/partner-dashboard/business-types';
import { partnerApi, type PartnerStatus } from '@/features/partner-dashboard/partner.api';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import {
  expectedSides,
  type DocumentSide,
  type IdentityDocumentKind,
} from '@/features/partner-dashboard/partner-documents.api';
import {
  currentKind,
  documentFor,
  useKycRequirements,
  usePartnerDocuments,
  useRemoveIdentityPhoto,
  useSubmitDossier,
} from '@/features/partner-dashboard/usePartnerDossier';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import { useCountryName } from '@/features/country/country.hooks';
import { DEFAULT_COUNTRY_CODE, OPEN_COUNTRY_CODES } from '@/features/country/open-countries';

const TOTAL_STEPS = 3;
/** Délai d'examen annoncé au partenaire, et tenu côté console administrateur. */
const REVIEW_HOURS = 24;

const EDITABLE: PartnerStatus[] = ['DRAFT', 'NEEDS_INFO', 'REQUIRES_CHANGES'];

export default function PartnerDossierScreen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profileQuery = usePartnerProfile();
  const profile = profileQuery.data;
  const status = profile?.status;
  const editable = status ? EDITABLE.includes(status) : false;

  const documentsQuery = usePartnerDocuments(Boolean(profile));
  const requirementsQuery = useKycRequirements(profile?.primaryCountryCode, profile?.businessType);
  const removePhoto = useRemoveIdentityPhoto();
  const submit = useSubmitDossier();

  // `step` permet a l'inscription d'enchainer directement sur la piece d'identite.
  const requested = Number(useLocalSearchParams<{ step?: string }>().step ?? '1');
  const [step, setStep] = useState(requested >= 1 && requested <= TOTAL_STEPS ? requested : 1);
  const [kind, setKind] = useState<IdentityDocumentKind | null>(null);
  const [missingSide, setMissingSide] = useState<DocumentSide | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const [legalName, setLegalName] = useState('');
  const [tradeName, setTradeName] = useState('');
  const [businessType, setBusinessType] = useState<string>('INDIVIDUAL');
  const [contactPhone, setContactPhone] = useState('');
  const [countryCode, setCountryCode] = useState(DEFAULT_COUNTRY_CODE);
  const countryName = useCountryName(countryCode);
  const [description, setDescription] = useState('');
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    if (!profile || loaded) return;
    setLegalName(profile.legalName);
    setTradeName(profile.tradeName ?? '');
    setBusinessType(profile.businessType);
    setContactPhone(profile.contactPhone ?? '');
    setCountryCode(profile.primaryCountryCode ?? DEFAULT_COUNTRY_CODE);
    setDescription(profile.description ?? '');
    setLoaded(true);
  }, [profile, loaded]);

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

  /** La première étape que le partenaire n'a pas encore finie. */
  const firstIncompleteStep = !legalName.trim() ? 1 : complete ? 3 : 2;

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

  const saveInformation = async () => {
    await partnerApi.update({
      legalName: legalName.trim(),
      tradeName: tradeName.trim() || null,
      businessType,
      contactEmail: profile!.contactEmail,
      contactPhone: contactPhone.trim() || null,
      websiteUrl: profile!.websiteUrl,
      description: description.trim() || null,
      primaryCountryCode: countryCode.trim().toUpperCase() || null,
    });
    await profileQuery.refetch();
  };

  const send = async () => {
    setSubmitError(null);
    try {
      await submit.mutateAsync();
      await profileQuery.refetch();
    } catch (error) {
      const normalized = normalizeApiError(error);
      if (normalized.code === 'PARTNER_DOCUMENTS_MISSING') {
        setMissingSide(missingSideOf(normalized.missingDocuments));
        setStep(2);
      }
      setSubmitError(getUserMessage(error));
    }
  };

  if (profileQuery.isPending) {
    return <SafeScreen><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View></SafeScreen>;
  }

  if (!profile) {
    return (
      <DossierShell title="Espace partenaire" onBack={() => router.back()}>
        <Text className="text-sm" style={{ color: colors.textSecondary }}>
          Aucun dossier partenaire n’est rattaché à ce compte.
        </Text>
        <Button label="Créer un dossier" className="mt-6" onPress={() => router.replace('/(auth)/register-partner')} />
      </DossierShell>
    );
  }

  if (!editable) {
    return <DossierStatus status={status} submittedAt={profile.submittedAt} reviewComment={profile.reviewComment} onBack={() => router.back()} />;
  }

  return (
    <DossierShell title="Mon dossier partenaire" onBack={() => router.back()}>
      <View className="pb-2">
        <YeyamoFormProgress
          currentStep={step}
          totalSteps={TOTAL_STEPS}
          label={`Étape ${step} sur ${TOTAL_STEPS}`}
          description={step === 1 ? 'Informations' : step === 2 ? 'Pièce d’identité' : 'Vérification et envoi'}
        />
      </View>

      {profile.reviewComment ? (
        <View className="mb-5 p-4" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
          <Text className="text-xs font-bold" style={{ color: colors.danger }}>Retour de la vérification</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.text }}>{profile.reviewComment}</Text>
        </View>
      ) : null}

      {step === 1 ? (
        <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>Informations</Text>
          <Input label="Raison sociale" value={legalName} onChangeText={setLegalName} placeholder="Nom légal" />
          <Input label="Nom commercial (facultatif)" value={tradeName} onChangeText={setTradeName} placeholder="Nom visible" />
          <View>
            <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>Activité principale</Text>
            <View className="flex-row flex-wrap gap-2">
              {BUSINESS_TYPES.map((type) => {
                const selected = businessType === type.value;
                return (
                  <TouchableOpacity
                    key={type.value}
                    onPress={() => setBusinessType(type.value)}
                    accessibilityRole="radio"
                    accessibilityState={{ selected }}
                    className="px-3 py-2"
                    style={{
                      borderRadius: 12,
                      borderWidth: 1,
                      borderColor: selected ? colors.primary : colors.border,
                      backgroundColor: selected ? colors.accentSoft : colors.card,
                    }}
                  >
                    <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>{type.label}</Text>
                  </TouchableOpacity>
                );
              })}
            </View>
          </View>
          <Input label="Téléphone professionnel (facultatif)" value={contactPhone} onChangeText={setContactPhone} keyboardType="phone-pad" placeholder="+237…" />
          {/*
            F4.1. Le code pays etait saisi A LA MAIN : deux lettres, n'importe
            lesquelles. C'etait le dernier endroit par ou un pays FERME pouvait
            entrer, et le serveur devait le refuser apres coup. Le champ reste,
            mais il n'est modifiable que si plus d'un pays est ouvert -- sinon il
            porte le pays ouvert et ne se saisit pas. Rouvrir un pays rend donc la
            saisie, sans toucher a cet ecran.
          */}
          {/*
            F4 a. Le CODE ne s'affiche plus : « CM » ne dit rien a qui remplit le
            formulaire. Tant qu'un seul pays est ouvert, le champ montre le NOM
            rendu par le serveur, en lecture seule ; le code, lui, reste celui qui
            part au serveur, inchange. Des qu'un deuxieme pays s'ouvre, le champ
            de saisie revient de lui-meme.
          */}
          {OPEN_COUNTRY_CODES.length > 1
            ? <Input label="Code pays" value={countryCode} onChangeText={(value) => setCountryCode(value.toUpperCase().slice(0, 2))} autoCapitalize="characters" maxLength={2} placeholder={DEFAULT_COUNTRY_CODE} />
            : <Input label="Pays" value={countryName ?? ''} editable={false} placeholder="Chargement…" helperText="Seul pays ouvert pour cette version." />}
          <Input label="Description (facultative)" value={description} onChangeText={setDescription} multiline placeholder="Présentez votre activité" />
        </View>
      ) : null}

      {step === 2 ? (
        <IdentityDocumentStep
          documents={stored}
          requirements={requirementsQuery.data}
          selectedKind={kind}
          onSelectKind={(next) => void changeKind(next)}
          highlighted={missingSide}
        />
      ) : null}

      {step === 3 ? (
        <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>Vérification et envoi</Text>
          <View className="p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
            <Review label="Raison sociale" value={legalName} />
            <Review label="Nom commercial" value={tradeName || '—'} />
            <Review label="Activité" value={businessTypeLabel(businessType)} />
            <Review label="Pays" value={countryCode.toUpperCase()} />
            <Review label="Pièce d’identité" value={kind === 'PASSPORT' ? 'Passeport' : kind === 'NATIONAL_ID_CARD' ? 'Carte nationale d’identité' : '—'} />
            <View className="mt-2 flex-row gap-3">
              {sides.map((side) => (
                <View key={side} className="items-center">
                  <View className="h-14 w-20 items-center justify-center" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
                    <Icon library="feather" name={documentFor(stored, kind!, side) ? 'check' : 'alert-circle'} size={18} color={documentFor(stored, kind!, side) ? colors.primary : colors.danger} />
                  </View>
                  <Text className="mt-1 text-[11px]" style={{ color: colors.textSecondary }}>
                    {side === 'FRONT' ? (kind === 'PASSPORT' ? 'Page d’identité' : 'Recto') : 'Verso'}
                  </Text>
                </View>
              ))}
            </View>
          </View>
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            Votre dossier sera examiné sous {REVIEW_HOURS} heures. Vous serez prévenu de la décision.
          </Text>
          {submitError ? <Text className="text-sm" style={{ color: colors.danger }}>{submitError}</Text> : null}
        </View>
      ) : null}

      <View className="mt-7 flex-row gap-3">
        {step > 1 ? <View className="flex-1"><Button label="Précédent" variant="secondary" onPress={() => setStep(step - 1)} /></View> : null}
        <View className="flex-1">
          {step === TOTAL_STEPS ? (
            <Button label="Envoyer mon dossier" onPress={() => void send()} disabled={!complete || submit.isPending} isLoading={submit.isPending} />
          ) : (
            <Button
              label="Continuer"
              disabled={step === 1 ? !legalName.trim() : !complete}
              onPress={() => {
                if (step === 1) void saveInformation();
                setStep(step + 1);
              }}
            />
          )}
        </View>
      </View>

      {step === 1 && firstIncompleteStep > 1 ? (
        <TouchableOpacity className="mt-4 items-center" onPress={() => setStep(firstIncompleteStep)}>
          <Text className="text-xs font-semibold" style={{ color: colors.primary }}>Reprendre où j’en étais</Text>
        </TouchableOpacity>
      ) : null}
    </DossierShell>
  );
}

function DossierStatus({ status, submittedAt, reviewComment, onBack }: {
  status: PartnerStatus | undefined; submittedAt: string | null; reviewComment: string | null; onBack: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const sentOn = submittedAt ? new Date(submittedAt).toLocaleString('fr-FR') : null;
  const headline = status === 'APPROVED' ? 'Dossier validé'
    : status === 'REJECTED' ? 'Dossier refusé'
      : status === 'SUSPENDED' ? 'Compte suspendu'
        : 'Dossier en cours d’examen';
  return (
    <DossierShell title="Mon dossier partenaire" onBack={onBack}>
      <View className="p-5" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
        <Text className="text-lg font-bold" style={{ color: colors.text }}>{headline}</Text>
        {sentOn ? <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>Envoyé le {sentOn}</Text> : null}
        {status === 'SUBMITTED' || status === 'UNDER_REVIEW' ? (
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>Réponse sous {REVIEW_HOURS} heures.</Text>
        ) : null}
        {reviewComment ? (
          <View className="mt-4 p-3" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.text }}>{reviewComment}</Text>
          </View>
        ) : null}
      </View>
    </DossierShell>
  );
}

function DossierShell({ title, onBack, children }: { title: string; onBack: () => void; children: React.ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <SafeScreen>
      <View className="flex-row items-center px-5 pb-3 pt-2">
        <TouchableOpacity onPress={onBack} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} accessibilityLabel="Retour">
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <Text className="ml-3 flex-1 text-xl font-extrabold" style={{ color: colors.text }}>{title}</Text>
      </View>
      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ paddingHorizontal: 20, paddingBottom: 40 }}>
          {children}
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}

function Review({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="mb-3">
      <Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text>
      <Text className="mt-1 font-semibold" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}

/** La face signalée par `details.missing`, pour la mettre en évidence à l'étape 2. */
function missingSideOf(missing: string[] | undefined): DocumentSide | null {
  const entry = (missing ?? []).find((item) => item.endsWith(':BACK') || item.endsWith(':FRONT'));
  if (!entry) return null;
  return entry.endsWith(':BACK') ? 'BACK' : 'FRONT';
}
