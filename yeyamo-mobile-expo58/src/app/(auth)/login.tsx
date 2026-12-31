import { useState } from 'react';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { LinearGradient } from 'expo-linear-gradient';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { SocialButton } from '@/components/auth/SocialButton';
import { StaticYeyamoSplashLogo } from '@/components/onboarding/StaticYeyamoSplashLogo';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { LanguageSelector } from '@/components/language/LanguageSelector';
import { loginSchema, type LoginForm } from '@/utils/validation';
import { useInterestsStore } from '@/features/interests/interests.store';
import { TurnstileWidget } from '@/components/security/TurnstileWidget';
import { useGoogleIdToken } from '@/features/auth/useGoogleIdToken';
import { useAppleIdToken } from '@/features/auth/useAppleIdToken';
import ENV, { isDemoAllowed } from '@/config/env';
import { authService } from '@/features/auth/auth.service';
import { readPendingDeletion, type PendingDeletionDetails } from '@/features/auth/account-deletion.api';
import { getUserMessage } from '@/services/api/errors';
import { formatDate } from '@/utils/format';

export default function LoginScreen() {
  const router = useRouter();
  const { login, loginDemo, googleLogin, socialLogin, isLoading, error } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const turnstileEnabled = ENV.TURNSTILE_ENABLED;
  const [turnstileToken, setTurnstileToken] = useState<string | null>(null);
  const [turnstileVersion, setTurnstileVersion] = useState(0);
  const [turnstileMessage, setTurnstileMessage] = useState<string | null>(null);
  // Le panneau de reactivation : present uniquement quand le serveur vient de
  // repondre ACCOUNT_PENDING_DELETION, avec un jeton a usage unique.
  const [pendingDeletion, setPendingDeletion] = useState<PendingDeletionDetails | null>(null);
  const [reactivating, setReactivating] = useState(false);
  const [reactivationFailure, setReactivationFailure] = useState<string | null>(null);
  const { googleRequest, requestGoogleIdToken, googleError } = useGoogleIdToken();
  const { appleError, requestAppleIdToken } = useAppleIdToken();
  const { control, handleSubmit, formState: { errors, isValid } } = useForm<LoginForm>({
    resolver: zodResolver(loginSchema),
    mode: 'onChange',
    reValidateMode: 'onChange',
    defaultValues: { email: '', password: '' },
  });

  const signIn = async (data: LoginForm) => {
    try {
      if (turnstileEnabled && !turnstileToken) {
        setTurnstileMessage(t('auth.loginScreen.turnstileRequired'));
        return;
      }
      await login(data, turnstileToken ?? undefined);
      router.replace('/(tabs)');
    } catch (requestError: unknown) {
      const code = typeof requestError === 'object' && requestError !== null && 'code' in requestError
        ? String(requestError.code)
        : undefined;
      if (code === 'TURNSTILE_VERIFICATION_FAILED' || code === 'TURNSTILE_REQUIRED') {
        setTurnstileToken(null);
        setTurnstileVersion((value) => value + 1);
        setTurnstileMessage(t('auth.loginScreen.turnstileExpired'));
        return;
      }
      // Identifiants valides, mais compte en attente de suppression : plutot
      // qu'un message d'echec, l'ecran propose d'annuler la suppression. Le
      // jeton du corps evite de redemander le mot de passe.
      const deletion = readPendingDeletion(requestError);
      if (deletion) {
        setPendingDeletion(deletion);
        setReactivationFailure(null);
        return;
      }
      if (code === 'EMAIL_NOT_VERIFIED') {
        router.push({
          pathname: '/(auth)/verify-code',
          params: { email: data.email.trim() },
        });
      } else Alert.alert(t('auth.loginScreen.loginFailedTitle'), t('auth.loginScreen.checkInformation'));
    }
  };

  const reactivate = async () => {
    if (!pendingDeletion) return;
    setReactivating(true);
    setReactivationFailure(null);
    try {
      await authService.reactivateAccount(pendingDeletion.reactivationToken);
      setPendingDeletion(null);
      router.replace('/(tabs)');
    } catch (requestError: unknown) {
      // Jeton deja consomme ou expire : le panneau disparait, la personne
      // reessaie une connexion, ce qui en emet un nouveau.
      setPendingDeletion(null);
      setReactivationFailure(getUserMessage(requestError));
    } finally {
      setReactivating(false);
    }
  };

  const demoLogin = async () => {
    try {
      await loginDemo('user');
      router.replace('/(tabs)');
    } catch {
      // The request error is exposed by useAuth.
    }
  };

  const handleGoogleLogin = async () => {
    const idToken = await requestGoogleIdToken();
    if (idToken && await googleLogin(idToken)) router.replace('/(tabs)');
  };

  const handleAppleLogin = async () => {
    const idToken = await requestAppleIdToken();
    if (!idToken) return;
    try {
      await socialLogin({ provider: 'apple', token: idToken });
      router.replace('/(tabs)');
    } catch {
      // The backend error is exposed by useAuth.
    }
  };

  const partnerDemoLogin = async () => {
    try {
      await loginDemo('partner');
      const interests = useInterestsStore.getState();
      if (!interests.selectedInterestIds.length) {
        ['sorties', 'gastronomie', 'voyage'].forEach(interests.toggleInterest);
      }
      await useInterestsStore.getState().saveInterests();
      router.replace('/(tabs)');
    } catch {
      // The request error is exposed by useAuth.
    }
  };

  return (
    <SafeScreen>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : 'height'} className="flex-1">
        <ScrollView keyboardShouldPersistTaps="handled" showsVerticalScrollIndicator={false} contentContainerStyle={{ flexGrow: 1 }}>
          <LinearGradient colors={['#EF4444', '#DC2626', '#991B1B']} className="h-48 overflow-hidden px-6 pt-3">
            <View className="absolute -right-16 -top-20 h-56 w-56 rounded-full bg-white/10" />
            <View className="absolute -bottom-24 -left-12 h-48 w-48 rounded-full bg-white/10" />
            {/* T1 : le sélecteur de langue, présent dès l'arrivée, en haut à droite. */}
            <View className="mt-4 flex-row items-center justify-between">
              <Text className="text-sm font-semibold text-white/90">{t('auth.loginScreen.welcome')}</Text>
              <LanguageSelector testID="language-selector-login" />
            </View>
          </LinearGradient>

          <View
            className="-mt-9 flex-1 rounded-t-[34px] px-6 pb-8 pt-5"
            style={{ backgroundColor: colors.background }}
          >
            <View className="items-center">
              <StaticYeyamoSplashLogo />
              <Text className="mt-3 text-2xl font-extrabold" style={{ color: colors.text }}>{t('auth.loginScreen.welcomeBack')}</Text>
              <Text className="mt-2 text-center text-sm leading-5" style={{ color: colors.textSecondary }}>
                {t('auth.loginScreen.subtitle')}
              </Text>
            </View>

            <View className="mt-7 gap-4">
              <Controller
                control={control}
                name="email"
                render={({ field: { value, onChange, onBlur } }) => (
                  <Input
                    value={value}
                    onChangeText={onChange}
                    onBlur={onBlur}
                    placeholder={t('auth.loginScreen.identifier')}
                    keyboardType="email-address"
                    textContentType="emailAddress"
                    autoComplete="email"
                    leftIcon={<Icon name="person-outline" size={19} color={colors.textMuted} />}
                    error={errors.email?.message}
                  />
                )}
              />
              <Controller
                control={control}
                name="password"
                render={({ field: { value, onChange, onBlur } }) => (
                  <Input
                    value={value}
                    onChangeText={onChange}
                    onBlur={onBlur}
                    placeholder={t('auth.loginScreen.password')}
                    secureTextEntry
                    textContentType="password"
                    autoComplete="current-password"
                    leftIcon={<Icon name="lock-closed-outline" size={19} color={colors.textMuted} />}
                    error={errors.password?.message}
                  />
                )}
              />

              <TouchableOpacity onPress={() => router.push('/(auth)/forgot-password')} className="self-end">
                <Text className="text-sm font-semibold" style={{ color: colors.primary }}>{t('auth.loginScreen.forgotPassword')}</Text>
              </TouchableOpacity>
              {turnstileEnabled ? <>
                <TurnstileWidget
                  key={turnstileVersion}
                  action="login"
                  onVerify={(token) => { setTurnstileToken(token); setTurnstileMessage(null); }}
                  onExpire={() => { setTurnstileToken(null); setTurnstileMessage(t('auth.loginScreen.turnstileExpired')); }}
                  onError={(message) => { setTurnstileToken(null); setTurnstileMessage(message); }}
                />
                {turnstileMessage ? <Text className="text-center text-xs text-[#B45309]">{turnstileMessage}</Text> : null}
              </> : null}
              {pendingDeletion ? <View className="rounded-2xl border p-4" style={{ borderColor: colors.primary, backgroundColor: colors.surface }}>
                <View className="flex-row items-center">
                  <Icon library="feather" name="rotate-ccw" size={20} color={colors.primary} />
                  <Text className="ml-2 flex-1 font-bold" style={{ color: colors.text }}>{t('auth.loginScreen.pendingDeletionTitle')}</Text>
                </View>
                <Text className="mt-2 text-sm leading-5" style={{ color: colors.textSecondary }}>
                  {pendingDeletion.scheduledDeletionAt
                    ? t('auth.loginScreen.pendingDeletionScheduled', { date: formatDate(pendingDeletion.scheduledDeletionAt) })
                    : t('auth.loginScreen.pendingDeletionMessage')}
                </Text>
                <Button label={t('auth.loginScreen.cancelDeletion')} onPress={reactivate} isLoading={reactivating} fullWidth className="mt-4" />
                <TouchableOpacity onPress={() => setPendingDeletion(null)} className="mt-2 items-center py-2" accessibilityRole="button">
                  <Text className="text-sm" style={{ color: colors.textSecondary }}>{t('auth.loginScreen.keepDeletion')}</Text>
                </TouchableOpacity>
              </View> : null}
              {reactivationFailure ? <Text className="text-center text-sm" style={{ color: colors.primary }}>{reactivationFailure}</Text> : null}
              {error || googleError || appleError ? <Text className="text-center text-sm" style={{ color: colors.primary }}>{error ?? googleError ?? appleError}</Text> : null}
              <Button label={t('auth.loginScreen.submit')} onPress={handleSubmit(signIn)} isLoading={isLoading} disabled={!isValid || isLoading} />
              {isDemoAllowed() ? <TouchableOpacity
                onPress={demoLogin}
                disabled={isLoading}
                activeOpacity={0.8}
                className="items-center rounded-xl border py-3"
                style={{ backgroundColor: colors.elevated, borderColor: colors.border }}
              >
                <Text className="font-semibold" style={{ color: colors.text }}>{t('auth.loginScreen.demoExplorer')}</Text>
              </TouchableOpacity> : null}
              {isDemoAllowed() ? <TouchableOpacity
                onPress={partnerDemoLogin}
                disabled={isLoading}
                activeOpacity={0.8}
                className="flex-row items-center justify-center gap-2 rounded-xl border py-3"
                style={{ backgroundColor: '#7C3AED14', borderColor: '#7C3AED55' }}
              >
                <Icon name="business" size={19} color="#7C3AED" />
                <Text className="font-semibold" style={{ color: colors.text }}>
                  {t('auth.loginScreen.demoPartner')}
                </Text>
              </TouchableOpacity> : null}
            </View>

            <View className="my-6 flex-row items-center">
              <View className="h-px flex-1" style={{ backgroundColor: colors.border }} />
              <Text className="mx-4 text-xs" style={{ color: colors.textSecondary }}>{t('auth.loginScreen.orContinueWith')}</Text>
              <View className="h-px flex-1" style={{ backgroundColor: colors.border }} />
            </View>
            <View className="gap-3">
              <SocialButton provider="google" onPress={() => void handleGoogleLogin()} disabled={isLoading || !googleRequest} />
              <SocialButton provider="apple" onPress={() => void handleAppleLogin()} disabled={isLoading} />
            </View>

            <View className="mt-7 flex-row items-center justify-center">
              <Text className="text-sm" style={{ color: colors.textSecondary }}>{t('auth.loginScreen.noAccount')} </Text>
              <TouchableOpacity onPress={() => router.push('/(auth)/account-type')}>
                <Text className="text-sm font-bold" style={{ color: colors.primary }}>{t('auth.loginScreen.createAccount')}</Text>
              </TouchableOpacity>
            </View>
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}
