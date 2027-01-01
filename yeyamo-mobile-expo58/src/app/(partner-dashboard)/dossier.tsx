import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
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
  const translate = useTypedT();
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
      <DossierShell title={translate('partner.partnerArea2')} onBack={() => router.back()}>
        <Text className="text-sm" style={{ color: colors.textSecondary }}>
          {translate('partner.noPartnerApplicationIsLinkedToThis')}
        </Text>
        <Button label={translate('partner.startApplication')} className="mt-6" onPress={() => router.replace('/(auth)/register-partner')} />
      </DossierShell>
    );
  }

  if (!editable) {
    return <DossierStatus status={status} submittedAt={profile.submittedAt} reviewComment={profile.reviewComment} onBack={() => router.back()} />;
  }

  return (
    <DossierShell title={translate('partner.myPartnerApplication')} onBack={() => router.back()}>
      <View className="pb-2">
        <YeyamoFormProgress
          currentStep={step}
          totalSteps={TOTAL_STEPS}
          label={translate('partner.stepV0OfV1', { v0: String(step), v1: String(TOTAL_STEPS) })}
          description={step === 1 ? translate('support.information') : step === 2 ? translate('partner.idDocument') : translate('partner.reviewAndSubmit')}
        />
      </View>

      {profile.reviewComment ? (
        <View className="mb-5 p-4" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
          <Text className="text-xs font-bold" style={{ color: colors.danger }}>{translate('partner.reviewFeedback')}</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.text }}>{profile.reviewComment}</Text>
        </View>
      ) : null}

      {step === 1 ? (
        <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{translate('support.information')}</Text>
          <Input label={translate('auth.partnerScreen.legalNameLabel')} value={legalName} onChangeText={setLegalName} placeholder={translate('auth.partnerScreen.legalName')} />
          <Input label={translate('auth.partnerScreen.tradeName')} value={tradeName} onChangeText={setTradeName} placeholder={translate('auth.partnerScreen.publicName')} />
          <View>
            <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>{translate('auth.partnerScreen.mainActivity')}</Text>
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
          <Input label={translate('auth.partnerScreen.businessPhone')} value={contactPhone} onChangeText={setContactPhone} keyboardType="phone-pad" placeholder="+237…" />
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
            ? <Input label={translate('auth.partnerScreen.countryCode')} value={countryCode} onChangeText={(value) => setCountryCode(value.toUpperCase().slice(0, 2))} autoCapitalize="characters" maxLength={2} placeholder={DEFAULT_COUNTRY_CODE} />
            : <Input label={translate('adventure.country')} value={countryName ?? ''} editable={false} placeholder={translate('auth.partnerScreen.loadingShort')} helperText={translate('auth.partnerScreen.onlyCountryOpen')} />}
          <Input label={translate('auth.partnerScreen.descriptionLabel')} value={description} onChangeText={setDescription} multiline placeholder={translate('auth.partnerScreen.describeActivity')} />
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
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{translate('partner.reviewAndSubmit')}</Text>
          <View className="p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
            <Review label={translate('auth.partnerScreen.legalNameLabel')} value={legalName} />
            <Review label={translate('partner.tradingName')} value={tradeName || '—'} />
            <Review label={translate('auth.partnerScreen.activity')} value={businessTypeLabel(businessType)} />
            <Review label={translate('adventure.country')} value={countryCode.toUpperCase()} />
            <Review label={translate('partner.idDocument')} value={kind === 'PASSPORT' ? translate('partner.passport') : kind === 'NATIONAL_ID_CARD' ? translate('partner.nationalIdCard') : '—'} />
            <View className="mt-2 flex-row gap-3">
              {sides.map((side) => (
                <View key={side} className="items-center">
                  <View className="h-14 w-20 items-center justify-center" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
                    <Icon library="feather" name={documentFor(stored, kind!, side) ? 'check' : 'alert-circle'} size={18} color={documentFor(stored, kind!, side) ? colors.primary : colors.danger} />
                  </View>
                  <Text className="mt-1 text-[11px]" style={{ color: colors.textSecondary }}>
                    {side === 'FRONT' ? (kind === 'PASSPORT' ? translate('partner.identityPage') : translate('partner.frontOfId')) : translate('partner.backOfId')}
                  </Text>
                </View>
              ))}
            </View>
          </View>
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            {translate('partner.wellReviewYourApplicationWithin')} {REVIEW_HOURS} {translate('partner.hoursWellNotifyYouOfTheDecision')}
          </Text>
          {submitError ? <Text className="text-sm" style={{ color: colors.danger }}>{submitError}</Text> : null}
        </View>
      ) : null}

      <View className="mt-7 flex-row gap-3">
        {step > 1 ? <View className="flex-1"><Button label={translate('common.previous')} variant="secondary" onPress={() => setStep(step - 1)} /></View> : null}
        <View className="flex-1">
          {step === TOTAL_STEPS ? (
            <Button label={translate('partner.submitMyApplication')} onPress={() => void send()} disabled={!complete || submit.isPending} isLoading={submit.isPending} />
          ) : (
            <Button
              label={translate('common.continue')}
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
          <Text className="text-xs font-semibold" style={{ color: colors.primary }}>{translate('partner.resumeWhereILeftOff')}</Text>
        </TouchableOpacity>
      ) : null}
    </DossierShell>
  );
}

function DossierStatus({ status, submittedAt, reviewComment, onBack }: {
  status: PartnerStatus | undefined; submittedAt: string | null; reviewComment: string | null; onBack: () => void;
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const sentOn = submittedAt ? localized.formatDateTime(new Date(submittedAt)) : null;
  const headline = status === 'APPROVED' ? translate('partner.applicationApproved')
    : status === 'REJECTED' ? translate('partner.applicationRejected')
      : status === 'SUSPENDED' ? translate('partner.accountSuspended')
        : translate('partner.applicationUnderReview');
  return (
    <DossierShell title={translate('partner.myPartnerApplication')} onBack={onBack}>
      <View className="p-5" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
        <Text className="text-lg font-bold" style={{ color: colors.text }}>{headline}</Text>
        {sentOn ? <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>{translate('partner.submittedOn')} {sentOn}</Text> : null}
        {status === 'SUBMITTED' || status === 'UNDER_REVIEW' ? (
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{translate('partner.responseWithin')} {REVIEW_HOURS} {translate('partner.hours')}</Text>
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
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <SafeScreen>
      <View className="flex-row items-center px-5 pb-3 pt-2">
        <TouchableOpacity onPress={onBack} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} accessibilityLabel={translate('common.back')}>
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
