import { useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { SocialButton } from '@/components/auth/SocialButton';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { AuthScreenLayout } from '@/components/auth/AuthScreenLayout';
import { useAuth } from '@/features/auth/useAuth';
import { useAuthStore } from '@/features/auth/auth.store';
import { useGoogleIdToken } from '@/features/auth/useGoogleIdToken';
import { useAppleIdToken } from '@/features/auth/useAppleIdToken';
import { partnerApi, type PartnerBusinessType } from '@/features/partner/partner.api';
import { savePartnerRegistrationDraft } from '@/features/partner/partner-registration-draft';
import { BUSINESS_TYPES } from '@/features/partner-dashboard/business-types';
import { DISPLAY_NAME_MAX_LENGTH, isValidDisplayName } from '@/utils/validation';
import { useCountryCallingCode, useCountryName } from '@/features/country/country.hooks';
import { toE164 } from '@/features/auth/phone';
import { DEFAULT_COUNTRY_CODE, OPEN_COUNTRY_CODES } from '@/features/country/open-countries';

const TOTAL_STEPS = 4;
/**
 * Le parcours complet compte cinq etapes (C2 F1) : les quatre de ce formulaire,
 * puis la piece d'identite sur `partner-identity`. L'indicateur annonce les cinq
 * des le depart, pour que « Creer le dossier » ne passe pas pour la fin.
 */
const PARCOURS_STEPS = 5;
const PASSWORD_MIN_LENGTH = 12;
/** Forme texte@domaine.extension ; aucun domaine n'est refuse. */
const EMAIL_FORMAT = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export default function RegisterPartnerScreen() {
  const router = useRouter();
  const params = useLocalSearchParams<{ social?: string }>();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const authUser = useAuthStore((state) => state.user);
  const { register, socialLogin, isLoading, error } = useAuth();
  const { googleRequest, requestGoogleIdToken, googleError } = useGoogleIdToken();
  const { requestAppleIdToken, appleError } = useAppleIdToken();
  const socialAuthenticated = params.social === '1' && Boolean(authUser);
  const [step, setStep] = useState(socialAuthenticated ? 2 : 1);
  const [submitting, setSubmitting] = useState(false);
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState(authUser?.email ?? '');
  const [password, setPassword] = useState('');
  const [passwordConfirmation, setPasswordConfirmation] = useState('');
  const [legalName, setLegalName] = useState('');
  const [tradeName, setTradeName] = useState('');
  const [businessType, setBusinessType] = useState<PartnerBusinessType | null>(null);
  const [phone, setPhone] = useState('');
  const [countryCode, setCountryCode] = useState(DEFAULT_COUNTRY_CODE);
  const countryName = useCountryName(countryCode);
  const callingCode = useCountryCallingCode(countryCode);
  const [description, setDescription] = useState('');

  const displayNameValid = isValidDisplayName(displayName);
  const emailValid = EMAIL_FORMAT.test(email.trim());
  const passwordValid = password.length >= PASSWORD_MIN_LENGTH;
  const stepValid = step === 1
    ? displayNameValid && emailValid && passwordValid
    : step === 2
      ? Boolean(legalName.trim() && (socialAuthenticated || passwordConfirmation === password))
      : step === 3
        ? Boolean(businessType && /^[A-Za-z]{2}$/.test(countryCode.trim()))
        : true;
  const canSubmit = Boolean(legalName.trim() && email.trim() && businessType
    && /^[A-Za-z]{2}$/.test(countryCode.trim())
    && (socialAuthenticated || (displayNameValid && emailValid && passwordValid && password === passwordConfirmation)));

  const submit = async () => {
    if (!canSubmit || submitting || !businessType) return;
    setSubmitting(true);
    try {
      if (!socialAuthenticated) {
        await register({
          accountType: 'PARTNER', display_name: displayName.trim(),
          email: email.trim(), password, password_confirmation: passwordConfirmation,
          /*
           * G0.5. Le numero part au format E.164, comme le serveur l'exige
           * (`\+[1-9]\d{1,14}`). Il partait brut : un numero local, ou meme
           * international mais espace, revenait en 400 `PHONE_INVALID` en sept
           * millisecondes, sans raison journalisee. C'est R02.
           */
          countryCode: countryCode.trim().toUpperCase(),
          phone: toE164(phone, callingCode),
        });
      }
      const partnerInput = {
        legalName: legalName.trim(), tradeName: tradeName.trim() || undefined, businessType,
        // Le dossier partenaire porte le MEME numero, mis en forme de la meme
        // facon : deux formats pour un seul numero serait une incoherence visible.
        contactEmail: email.trim(), contactPhone: toE164(phone, callingCode),
        description: description.trim() || undefined,
        primaryCountryCode: countryCode.trim().toUpperCase(),
        operatingCountries: [countryCode.trim().toUpperCase()],
      };
      if (socialAuthenticated) await partnerApi.create(partnerInput);
      else await savePartnerRegistrationDraft(partnerInput);
      // C2 F1. Les deux chemins mènent à l'étape 5, la pièce d'identité. Le dossier
      // doit exister avant : `POST /partners/me/documents` rend 404
      // PARTNER_NOT_FOUND sans profil. Avec un compte social, il vient d'être créé ;
      // par e-mail, il l'est après l'OTP, et `verify-code.tsx` enchaîne alors.
      if (socialAuthenticated) router.replace('/partner-identity');
      else router.replace({ pathname: '/(auth)/verify-code', params: { email: email.trim() } });
    } catch (requestError) {
      const code = typeof requestError === 'object' && requestError !== null && 'code' in requestError
        ? String((requestError as { code?: unknown }).code) : '';
      if (code === 'PARTNER_ALREADY_EXISTS') router.replace('/(tabs)');
    } finally {
      setSubmitting(false);
    }
  };

  const authenticate = async (provider: 'google' | 'apple') => {
    const token = provider === 'google' ? await requestGoogleIdToken()
      : await requestAppleIdToken();
    if (!token) return;
    try {
      await socialLogin({ provider, token, accountType: 'PARTNER' });
      const current = useAuthStore.getState().user;
      setEmail(current?.email ?? email);
      router.replace({ pathname: '/(auth)/register-partner', params: { social: '1' } });
    } catch {
      // Normalized provider/backend error is exposed by useAuth.
    }
  };

  return <AuthScreenLayout
    testID="register-partner"
    leading={
      <View className="flex-row items-center">
        <TouchableOpacity
          onPress={() => step > 1 ? setStep(step - 1) : router.back()}
          className="h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
          accessibilityRole="button"
          accessibilityLabel={t('common.back')}
          hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        {/* `shrink` et `numberOfLines` : « Create a partner account » est plus
          * long que le titre français, et doit rétrécir plutôt que pousser le
          * sélecteur hors de l'écran. */}
        <Text
          className="ml-3 shrink text-xl font-extrabold"
          numberOfLines={1}
          style={{ color: colors.text }}
        >
          {t('auth.partnerScreen.title')}
        </Text>
      </View>
    }
  >
    <View className="pb-2"><YeyamoFormProgress currentStep={step} totalSteps={PARCOURS_STEPS} label={t('auth.partnerScreen.progressLabel')} description={t('auth.registerScreen.stepsRemaining', { count: PARCOURS_STEPS - step })} /></View>
        {step === 1 ? <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{t('auth.partnerScreen.identitySection')}</Text>
          <Input label={t('auth.partnerScreen.managerName')} value={displayName} onChangeText={setDisplayName} placeholder={t('auth.partnerScreen.displayName')} maxLength={DISPLAY_NAME_MAX_LENGTH} helperText={t('auth.validation.displayName')} error={displayName && !displayNameValid ? t('auth.validation.displayName') : undefined} />
          <Input label={t('auth.partnerScreen.businessEmail')} value={email} onChangeText={setEmail} keyboardType="email-address" autoCapitalize="none" placeholder={t('auth.partnerScreen.businessEmailPlaceholder')} error={email.trim() && !emailValid ? t('auth.partnerScreen.emailInvalid') : undefined} />
          <Input label={t('auth.partnerScreen.password')} value={password} onChangeText={setPassword} secureTextEntry placeholder={t('auth.partnerScreen.passwordHint', { count: PASSWORD_MIN_LENGTH })} helperText={t('auth.partnerScreen.passwordHint', { count: PASSWORD_MIN_LENGTH })} error={password && !passwordValid ? t('auth.partnerScreen.passwordTooShort', { count: PASSWORD_MIN_LENGTH, typed: password.length }) : undefined} />
          <Text className="my-1 text-center text-sm" style={{ color: colors.textSecondary }}>{t('auth.loginScreen.orContinueWith')}</Text>
          <SocialButton provider="google" onPress={() => void authenticate('google')} disabled={isLoading || !googleRequest} />
          <SocialButton provider="apple" onPress={() => void authenticate('apple')} disabled={isLoading} />
        </View> : null}

        {step === 2 ? <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{t('auth.partnerScreen.structure')}</Text>
          {socialAuthenticated ? <Text className="font-semibold" style={{ color: colors.text }}>{t('auth.partnerScreen.connectedWith', { email: authUser?.email ?? '' })}</Text> : <Input label={t('auth.partnerScreen.confirmPassword')} value={passwordConfirmation} onChangeText={setPasswordConfirmation} secureTextEntry placeholder={t('auth.partnerScreen.confirmPasswordHint')} error={passwordConfirmation && passwordConfirmation !== password ? t('auth.partnerScreen.passwordMismatch') : undefined} />}
          <Input label={t('auth.partnerScreen.legalNameLabel')} value={legalName} onChangeText={setLegalName} placeholder={t('auth.partnerScreen.legalName')} />
          <Input label={t('auth.partnerScreen.tradeName')} value={tradeName} onChangeText={setTradeName} placeholder={t('auth.partnerScreen.publicName')} />
        </View> : null}

        {step === 3 ? <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{t('auth.partnerScreen.mainActivity')}</Text>
          <Text className="text-sm" style={{ color: colors.textSecondary }}>{t('auth.partnerScreen.oneActivityOnly')}</Text>
          <View className="flex-row flex-wrap gap-2">{BUSINESS_TYPES.map((type) => {
            const selected = businessType === type.value;
            return <TouchableOpacity key={type.value} onPress={() => setBusinessType(type.value)} accessibilityRole="radio" accessibilityState={{ selected }} className="flex-row items-center rounded-full border px-3 py-2" style={{ borderColor: selected ? colors.primary : colors.border, backgroundColor: selected ? colors.accentSoft : colors.card }}>
              <View className="mr-2 h-4 w-4 items-center justify-center rounded-full border" style={{ borderColor: selected ? colors.primary : colors.textMuted }}>{selected ? <View className="h-2 w-2 rounded-full" style={{ backgroundColor: colors.primary }} /> : null}</View>
              <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>{t(`auth.businessTypes.${type.value}`)}</Text>
            </TouchableOpacity>;
          })}</View>
          <Input label={t('auth.partnerScreen.businessPhone')} value={phone} onChangeText={setPhone} keyboardType="phone-pad" placeholder="+237…" />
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
            ? <Input label={t('auth.partnerScreen.countryCode')} value={countryCode} onChangeText={(value) => setCountryCode(value.toUpperCase().slice(0, 2))} autoCapitalize="characters" maxLength={2} placeholder={DEFAULT_COUNTRY_CODE} />
            : <Input label={t('auth.partnerScreen.country')} value={countryName ?? ''} editable={false} placeholder={t('auth.partnerScreen.loadingShort')} helperText={t('auth.partnerScreen.onlyCountryOpen')} />}
        </View> : null}

        {step === 4 ? <View className="gap-4">
          <Text className="text-lg font-bold" style={{ color: colors.text }}>{t('auth.partnerScreen.finalStep')}</Text>
          <Input label={t('auth.partnerScreen.descriptionLabel')} value={description} onChangeText={setDescription} multiline placeholder={t('auth.partnerScreen.describeActivity')} />
          <View className="rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <Summary label={t('auth.partnerScreen.manager')} value={socialAuthenticated ? authUser?.email ?? email : displayName} />
            <Summary label={t('auth.partnerScreen.structure')} value={tradeName || legalName} />
            <Summary label={t('auth.partnerScreen.activity')} value={businessType ? t(`auth.businessTypes.${businessType}`) : '—'} />
            <Summary label={t('auth.partnerScreen.country')} value={countryCode.toUpperCase()} />
          </View>
        </View> : null}

        {error || googleError || appleError ? <Text className="mt-4 text-sm" style={{ color: colors.primary }}>{error ?? googleError ?? appleError}</Text> : null}
        <View className="mt-7 flex-row gap-3">
          {step > (socialAuthenticated ? 2 : 1) ? <View className="flex-1"><Button label={t('auth.partnerScreen.previous')} variant="secondary" onPress={() => setStep(step - 1)} disabled={isLoading || submitting} /></View> : null}
          <View className="flex-1"><Button label={step === TOTAL_STEPS ? t('auth.partnerScreen.submit') : t('auth.partnerScreen.continueLabel')} onPress={() => step === TOTAL_STEPS ? void submit() : setStep(step + 1)} disabled={(step === TOTAL_STEPS ? !canSubmit : !stepValid) || isLoading || submitting} isLoading={step === TOTAL_STEPS && (isLoading || submitting)} /></View>
        </View>
  </AuthScreenLayout>;
}

function Summary({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-3 last:mb-0"><Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text><Text className="mt-1 font-semibold" style={{ color: colors.text }}>{value}</Text></View>;
}
