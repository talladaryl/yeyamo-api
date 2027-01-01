import React, { useEffect, useState } from 'react';
import { Alert, Modal, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { toE164 } from '@/features/auth/phone';
import { Controller, useForm, useWatch } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { PhoneInput } from '@/components/auth/PhoneInput';
import { SocialButton } from '@/components/auth/SocialButton';
import { StaticYeyamoSplashLogo } from '@/components/onboarding/StaticYeyamoSplashLogo';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { AuthScreenLayout } from '@/components/auth/AuthScreenLayout';
import { DISPLAY_NAME_MAX_LENGTH, registerSchema, type RegisterForm } from '@/utils/validation';
import { TurnstileWidget } from '@/components/security/TurnstileWidget';
import { useGoogleIdToken } from '@/features/auth/useGoogleIdToken';
import { useAppleIdToken } from '@/features/auth/useAppleIdToken';
import ENV from '@/config/env';
import { CountryStatusPill } from '@/features/country/components/CountryStatusPill';
import { useCountries, useCountryConfiguration } from '@/features/country/country.hooks';
import { AdministrativeAreaFields, type AdministrativeAreaSelection } from '@/features/country/components/AdministrativeAreaFields';
import { preselectedCountryCode } from '@/features/country/open-countries';

const TOTAL_STEPS = 4;

export default function RegisterScreen() {
  const router = useRouter();
  const { register: registerUser, socialLogin, isLoading, error } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  // T1.1 : une feuille basse suit l'encart de la zone sure, jamais un vide fige.
  const insets = useSafeAreaInsets();
  const turnstileEnabled = ENV.TURNSTILE_ENABLED;
  const [step, setStep] = useState(1);
  const [selectedCountryCode, setSelectedCountryCode] = useState<string | null>(null);
  const [selectedCityId, setSelectedCityId] = useState<string | null>(null);
  const [countrySelectorVisible, setCountrySelectorVisible] = useState(false);
  const countries = useCountries();
  const configuration = useCountryConfiguration(selectedCountryCode);
  const [area, setArea] = useState<AdministrativeAreaSelection>({});
  const [turnstileToken, setTurnstileToken] = useState<string | null>(null);
  const [turnstileVersion, setTurnstileVersion] = useState(0);
  const [turnstileMessage, setTurnstileMessage] = useState<string | null>(null);
  const { googleRequest, requestGoogleIdToken, googleError } = useGoogleIdToken();
  const { appleError, requestAppleIdToken } = useAppleIdToken();
  const { control, handleSubmit, setValue, trigger, formState: { errors, isValid } } = useForm<RegisterForm>({
    resolver: zodResolver(registerSchema), mode: 'onChange', reValidateMode: 'onChange',
    defaultValues: { display_name: '', email: '', password: '', password_confirmation: '', city: '', phone: '', countryCode: '', cityId: undefined, preferredLanguageCode: undefined, timezone: undefined },
  });
  const phoneValue = useWatch({ control, name: 'phone' }) || '';
  const preferredLanguageCode = useWatch({ control, name: 'preferredLanguageCode' });
  const displayName = useWatch({ control, name: 'display_name' });
  const selectedCountry = (countries.data ?? []).find((country) => country.code === selectedCountryCode);
  const countryLoadingError = countries.isError && isCountryServiceUnavailable(countries.error)
    ? t('auth.registerScreen.countryUnavailable')
    : t('auth.registerScreen.countryFailed');

  /*
   * F4.1. Le Cameroun est PRESELECTIONNE des que la liste arrive.
   *
   * <p>V1 n'ouvre qu'un pays : demander de le choisir dans une liste a une seule
   * entree est un geste pour rien. La presélection ne se fait qu'a partir de ce
   * que le SERVEUR a rendu -- jamais un code invente -- et elle ne recouvre pas
   * un choix deja fait.</p>
   */
  useEffect(() => {
    if (selectedCountryCode || !countries.data?.length) return;
    const preselected = preselectedCountryCode(countries.data, selectedCountryCode);
    if (preselected) setSelectedCountryCode(preselected);
  }, [countries.data, selectedCountryCode]);

  useEffect(() => {
    if (!configuration.data) return;
    setValue('countryCode', configuration.data.code, { shouldValidate: true });
    setValue('cityId', selectedCityId ?? undefined, { shouldValidate: true });
    setValue('preferredLanguageCode', preferredLanguageCode ?? configuration.data.languages[0], { shouldValidate: true });
    setValue('timezone', configuration.data.defaultTimezone, { shouldValidate: true });
  }, [configuration.data, preferredLanguageCode, selectedCityId, setValue]);

  const selectRegistrationCountry = (countryCode: string) => {
    setSelectedCountryCode(countryCode); setSelectedCityId(null);
    setValue('countryCode', countryCode, { shouldValidate: true });
    setValue('cityId', undefined, { shouldValidate: true });
    setValue('preferredLanguageCode', undefined, { shouldValidate: true });
    setValue('timezone', undefined, { shouldValidate: true });
    setCountrySelectorVisible(false);
  };

  const selectRegistrationCity = (cityId: string) => {
    const nextCityId = selectedCityId === cityId ? null : cityId;
    setSelectedCityId(nextCityId);
    setValue('cityId', nextCityId ?? undefined, { shouldValidate: true });
  };

  const goNext = async () => {
    const valid = step === 1
      ? await trigger(['display_name', 'email'])
      : step === 2
        ? Boolean(configuration.data && await trigger(['countryCode', 'cityId', 'preferredLanguageCode', 'timezone']))
        : await trigger(['phone', 'password', 'password_confirmation']);
    if (valid) setStep((current) => Math.min(TOTAL_STEPS, current + 1));
  };

  const onSubmit = async (data: RegisterForm) => {
    if (!configuration.data || !data.countryCode || !configuration.data.features.registrationEnabled || configuration.data.status === 'DISABLED') {
      Alert.alert(t('auth.registerScreen.countryUnavailableTitle'), t('auth.registerScreen.countryClosed')); return;
    }
    try {
      /*
       * G0.5. La mise au format E.164 passe par le module partage : cet ecran la
       * faisait bien, celui du partenaire ne la faisait pas du tout, et deux
       * facons de dire la meme regle est exactement ce qui produit un ecart.
       * Au passage, les separateurs sont maintenant retires -- un numero espace
       * echouait ici aussi.
       */
      const phone = toE164(data.phone, configuration.data.callingCode);
      if (turnstileEnabled && !turnstileToken) { setTurnstileMessage(t('auth.registerScreen.turnstileRequired')); return; }
      await registerUser({ ...data, phone, accountType: 'EXPLORER' }, turnstileToken ?? undefined);
      router.replace({ pathname: '/(auth)/verify-code', params: { email: data.email.trim() } });
    } catch (requestError: unknown) {
      const code = typeof requestError === 'object' && requestError !== null && 'code' in requestError ? String(requestError.code) : undefined;
      if (code === 'TURNSTILE_VERIFICATION_FAILED' || code === 'TURNSTILE_REQUIRED') {
        setTurnstileToken(null); setTurnstileVersion((value) => value + 1); setTurnstileMessage(t('auth.loginScreen.turnstileExpired'));
      }
    }
  };

  const social = async (provider: 'google' | 'apple') => {
    const token = provider === 'google' ? await requestGoogleIdToken() : await requestAppleIdToken();
    if (!token) return;
    try { await socialLogin({ provider, token, accountType: 'EXPLORER' }); router.replace('/(tabs)'); } catch { /* exposed by useAuth */ }
  };

  return <AuthScreenLayout
    testID="register"
    overlay={renderCountrySelector()}
  >
        <YeyamoFormProgress currentStep={step} totalSteps={TOTAL_STEPS} label={t('auth.registerScreen.title')} description={t('auth.registerScreen.stepsRemaining', { count: TOTAL_STEPS - step })} />

        {step === 1 ? <View className="gap-4">
          <View className="mb-2 items-center"><StaticYeyamoSplashLogo /><Text className="mt-3 text-2xl font-extrabold" style={{ color: colors.text }}>{t('auth.registerScreen.identitySection')}</Text></View>
          <Controller control={control} name="display_name" render={({ field }) => <Input label={t('auth.registerScreen.displayName')} value={field.value} onChangeText={field.onChange} onBlur={field.onBlur} placeholder={t('auth.registerScreen.displayName')} maxLength={DISPLAY_NAME_MAX_LENGTH} error={errors.display_name ? t('auth.validation.displayName') : undefined} />} />
          <Controller control={control} name="email" render={({ field }) => <Input label={t('auth.email')} value={field.value} onChangeText={field.onChange} onBlur={field.onBlur} placeholder={t('auth.email')} keyboardType="email-address" textContentType="emailAddress" autoComplete="email" error={errors.email ? t('auth.partnerScreen.emailInvalid') : undefined} />} />
          <Text className="my-1 text-center text-sm" style={{ color: colors.textSecondary }}>{t('auth.loginScreen.orContinueWith')}</Text>
          <SocialButton provider="google" onPress={() => void social('google')} disabled={isLoading || !googleRequest} />
          <SocialButton provider="apple" onPress={() => void social('apple')} disabled={isLoading} />
        </View> : null}

        {step === 2 ? <View className="gap-4">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('auth.registerScreen.countrySection')}</Text>
          <View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.card }}>
            <Text className="text-xs" style={{ color: colors.textSecondary }}>{t('auth.registerScreen.countryHint')}</Text>
            <Text className="mb-2 mt-4 text-sm font-medium" style={{ color: colors.text }}>{t('auth.partnerScreen.country')}</Text>
            <TouchableOpacity disabled={countries.isFetching} onPress={() => countries.isError ? void countries.refetch() : setCountrySelectorVisible(true)} className="flex-row items-center justify-between rounded-xl border px-4 py-3" style={{ borderColor: colors.border, backgroundColor: colors.background, opacity: countries.isFetching ? 0.6 : 1 }}>
              <Text style={{ color: selectedCountry ? colors.text : colors.textSecondary }}>{selectedCountry ? `${selectedCountry.flag} ${selectedCountry.name}` : countries.isError ? t('auth.registerScreen.countryRetry') : t('auth.registerScreen.selectCountry')}</Text><Text style={{ color: colors.textSecondary }}>⌄</Text>
            </TouchableOpacity>
            {countries.isFetching ? <Text className="mt-3 text-sm" style={{ color: colors.textSecondary }}>{t('auth.registerScreen.countryLoading')}</Text> : null}
            {countries.isError ? <Text className="mt-3 text-sm text-[#B91C1C]">{countryLoadingError}</Text> : null}
            {configuration.isLoading ? <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>{t('auth.registerScreen.countryChecking')}</Text> : null}
            {configuration.data ? <>
              <Text className="mt-4 text-sm font-medium" style={{ color: colors.text }}>{t('auth.optionalCity')}</Text>
              {/*
                F4 b. Les villes etaient toutes posees a plat, en pastilles.
                Region, puis arrondissement, puis ville -- par le MEME composant
                que la suggestion de lieu, le profil et les filtres.
              */}
              <View className="mt-2"><AdministrativeAreaFields countryCode={selectedCountryCode} value={area} onChange={(next) => { setArea(next); if (next.cityId) selectRegistrationCity(next.cityId); }} includeLocality={false} /></View>
              <Text className="mt-4 text-sm font-medium" style={{ color: colors.text }}>{t('auth.registerScreen.preferredLanguage')}</Text>
              <View className="mt-2 flex-row flex-wrap gap-2">{configuration.data.languages.map((language) => <TouchableOpacity key={language} onPress={() => setValue('preferredLanguageCode', language, { shouldValidate: true })} className="rounded-full border px-3 py-2" style={{ borderColor: preferredLanguageCode === language ? colors.primary : colors.border }}><Text style={{ color: colors.text }}>{language}</Text></TouchableOpacity>)}</View>
            </> : null}
          </View>
        </View> : null}

        {step === 3 ? <View className="gap-4">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('auth.registerScreen.securitySection')}</Text>
          <PhoneInput label={configuration.data?.callingCode ? t('auth.registerScreen.phoneWithCode', { code: configuration.data.callingCode }) : t('auth.registerScreen.phone')} value={phoneValue} onChangeText={(text) => setValue('phone', text, { shouldDirty: true, shouldValidate: true })} countryCode={configuration.data?.callingCode ?? ''} onCountryCodeChange={() => undefined} placeholder="6XX XX XX XX" error={errors.phone ? t('auth.validation.phone') : undefined} disabled={!configuration.data} />
          <Controller control={control} name="password" render={({ field }) => <Input label={t('auth.registerScreen.password')} value={field.value} onChangeText={field.onChange} onBlur={field.onBlur} placeholder={t('auth.registerScreen.passwordHint')} secureTextEntry textContentType="newPassword" error={errors.password ? t('auth.registerScreen.passwordHint') : undefined} />} />
          <Controller control={control} name="password_confirmation" render={({ field }) => <Input label={t('auth.registerScreen.confirmPassword')} value={field.value} onChangeText={field.onChange} onBlur={field.onBlur} placeholder={t('auth.registerScreen.confirmPasswordHint')} secureTextEntry textContentType="newPassword" error={errors.password_confirmation ? t('auth.partnerScreen.passwordMismatch') : undefined} />} />
        </View> : null}

        {step === 4 ? <View className="gap-4">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('auth.registerScreen.reviewSection')}</Text>
          <View className="rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-semibold" style={{ color: colors.text }}>{displayName}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{selectedCountry ? `${selectedCountry.flag} ${selectedCountry.name}` : t('auth.registerScreen.countryMissing')}</Text></View>
          {turnstileEnabled ? <><TurnstileWidget key={turnstileVersion} action="register" onVerify={(token) => { setTurnstileToken(token); setTurnstileMessage(null); }} onExpire={() => { setTurnstileToken(null); setTurnstileMessage(t('auth.loginScreen.turnstileExpired')); }} onError={(message) => { setTurnstileToken(null); setTurnstileMessage(message); }} />{turnstileMessage ? <Text className="text-center text-xs text-[#B45309]">{turnstileMessage}</Text> : null}</> : null}
        </View> : null}

        {error || googleError || appleError ? <Text className="mt-4 text-center text-sm text-[#EF4444]">{error ?? googleError ?? appleError}</Text> : null}
        <View className="mt-7 flex-row gap-3">{step > 1 ? <View className="flex-1"><Button label={t('auth.registerScreen.previous')} variant="secondary" onPress={() => setStep((current) => current - 1)} disabled={isLoading} /></View> : null}<View className="flex-1"><Button label={step === TOTAL_STEPS ? t('auth.registerScreen.submit') : t('auth.registerScreen.continueLabel')} onPress={step === TOTAL_STEPS ? handleSubmit(onSubmit) : () => void goNext()} isLoading={step === TOTAL_STEPS && isLoading} disabled={step === TOTAL_STEPS && (!configuration.data || configuration.isLoading || !isValid || isLoading)} /></View></View>
        <View className="mb-6 mt-6 flex-row items-center justify-center gap-1"><Text className="text-sm" style={{ color: colors.textSecondary }}>{t('auth.registerScreen.haveAccount')}</Text><TouchableOpacity onPress={() => router.back()}><Text className="text-sm font-semibold text-[#EF4444]">{t('auth.registerScreen.signIn')}</Text></TouchableOpacity></View>
  </AuthScreenLayout>;

  function renderCountrySelector() {
    return <Modal visible={countrySelectorVisible} transparent animationType="slide" onRequestClose={() => setCountrySelectorVisible(false)}><View className="flex-1 justify-end bg-black/50"><View className="max-h-[78%] rounded-t-3xl px-5 pt-5" style={{ backgroundColor: colors.card, paddingBottom: insets.bottom + 24 }}><View className="mb-4 flex-row items-center justify-between"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{t('auth.registerScreen.chooseCountry')}</Text><TouchableOpacity onPress={() => setCountrySelectorVisible(false)}><Text className="font-semibold" style={{ color: colors.primary }}>{t('auth.registerScreen.close')}</Text></TouchableOpacity></View><ScrollView>{(countries.data ?? []).map((country) => { const disabled = country.status === 'DISABLED' || !country.registrationEnabled; return <TouchableOpacity key={country.code} disabled={disabled} onPress={() => selectRegistrationCountry(country.code)} className="mb-2 flex-row items-center justify-between rounded-xl border px-4 py-3" style={{ borderColor: country.code === selectedCountryCode ? colors.primary : colors.border, opacity: disabled ? 0.5 : 1 }}><Text className="flex-1 font-medium" style={{ color: colors.text }}>{country.flag} {country.name}</Text><CountryStatusPill status={country.status} /></TouchableOpacity>; })}</ScrollView></View></View></Modal>;
  }
}

function isCountryServiceUnavailable(error: unknown): boolean {
  return typeof error === 'object' && error !== null && 'code' in error && (error as { code?: unknown }).code === 'SERVICE_UNAVAILABLE';
}
