import React, { useState, useEffect } from 'react';
import { View, Text, TouchableOpacity } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useForm, Controller, useWatch } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Button } from '@/components/ui/Button';
import { CodeInput } from '@/components/auth/CodeInput';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { AuthScreenLayout } from '@/components/auth/AuthScreenLayout';
import { authApi } from '@/features/auth/auth.api';
import { useAuthStore } from '@/features/auth/auth.store';
import { verifyCodeSchema, type VerifyCodeForm } from '@/utils/validation';
import { useTurnstileChallenge } from '@/features/auth/useTurnstileChallenge';
import ENV from '@/config/env';

export default function VerifyCodeScreen() {
  const router = useRouter();
  const { verifyCode, isLoading, error } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const params = useLocalSearchParams<{ email?: string }>();
  const sessionEmail = useAuthStore((state) => state.user?.email);
  const email = params.email || sessionEmail;
  const [timer, setTimer] = useState(60);
  const [canResend, setCanResend] = useState(false);
  const { requestToken, challenge } = useTurnstileChallenge();

  const {
    control,
    handleSubmit,
    setValue,
    formState: { errors },
  } = useForm<VerifyCodeForm>({
    resolver: zodResolver(verifyCodeSchema),
    defaultValues: { code: '' },
  });

  const codeValue = useWatch({ control, name: 'code' });

  useEffect(() => {
    if (timer > 0) {
      const interval = setInterval(() => {
        setTimer((prev) => prev - 1);
      }, 1000);
      return () => clearInterval(interval);
    } else {
      setCanResend(true);
    }
  }, [timer]);

  const onSubmit = async (data: VerifyCodeForm) => {
    try {
      const authenticated = await verifyCode({ code: data.code, email });
      if (!authenticated) {
        router.replace('/(auth)/login');
        return;
      }
      // Le dossier partenaire vient d'etre cree : on enchaine sur la piece d'identite,
      // sans faire ressaisir les informations deja donnees a l'inscription.
      //
      // C2 F1. La destination etait `(partner-dashboard)/dossier?step=2`, que le garde
      // de navigation de `_layout.tsx` ecrasait aussitot : un dossier dont les centres
      // d'interet ne sont pas choisis partait sur `/interests`, puis sur le fil. La
      // piece n'etait donc jamais demandee. `partner-identity` est une route racine
      // que le garde laisse passer (`_layout.tsx:455`).
      const session = useAuthStore.getState().user;
      router.replace(session?.user_type === 'partner' ? '/partner-identity' : '/(tabs)');
    } catch {
      // error displayed via useAuth state
    }
  };

  const handleResendCode = async () => {
    if (!canResend) return;
    
    try {
      /*
       * T1.1 : une GARDE, et non une erreur. Le message « Adresse email
       * absente » etait leve puis avale par le `catch` vide ci-dessous :
       * personne ne le lisait, ni l'utilisateur ni un journal. Le traduire
       * aurait ete du gaspillage, l'exempter aurait masque l'odeur. Sortir est
       * exactement ce que faisait deja le code, sans la chaine morte.
       */
      if (!email) return;
      const turnstileToken = ENV.TURNSTILE_ENABLED ? await requestToken('resend_otp') : undefined;
      await authApi.requestEmailVerification(email, turnstileToken);
      setTimer(60);
      setCanResend(false);
      setValue('code', '');
    } catch {
      // Cancellation and challenge errors leave the current screen usable.
    }
  };

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
  };

  return (
    <AuthScreenLayout
      testID="verify-code"
      leading={
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={t('common.back')}
          hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
          style={{ minHeight: 44, minWidth: 44, justifyContent: 'center' }}
        >
          <Icon name="arrow-back" size={24} color={colors.text} />
        </TouchableOpacity>
      }
    >
      {ENV.TURNSTILE_ENABLED ? challenge : null}

          {/* Icon et titre */}
          <View className="items-center mb-12">
            <View className="w-24 h-24 bg-[#EF4444]/20 rounded-full items-center justify-center mb-6">
              <View className="w-12 h-12 bg-[#EF4444] rounded-full items-center justify-center">
                <Icon name="lock-closed" size={22} color="#FFFFFF" />
              </View>
            </View>

            <Text className="mb-3 text-2xl font-bold" style={{ color: colors.text }}>
              {t('auth.verify.title')}
            </Text>
            
            <Text className="text-center text-base leading-6" style={{ color: colors.textSecondary }}>
              {t('auth.verify.sentToEmail')}
            </Text>
            
            <Text className="text-[#EF4444] text-base font-semibold mt-2 text-center">
              {email ?? t('auth.verify.emailUnavailable')}
            </Text>

            {__DEV__ && (
              <Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>
                {t('auth.verify.devHint')}
              </Text>
            )}
          </View>

          {/* Code Input */}
          <View className="items-center mb-8">
            <Controller
              control={control}
              name="code"
              render={({ field: { value, onChange } }) => (
                <CodeInput
                  value={value}
                  onChangeText={onChange}
                  error={errors.code ? t('auth.validation.code') : undefined}
                  disabled={isLoading}
                />
              )}
            />
          </View>

          {error && (
            <Text className="text-[#EF4444] text-sm text-center mb-4">
              {error}
            </Text>
          )}

          {/* Bouton de vérification */}
          <View className="mb-8">
            <Button
              label={t('auth.verify.submit')}
              onPress={handleSubmit(onSubmit)}
              isLoading={isLoading}
              disabled={codeValue.length !== 6}
            />
          </View>

          {/* Timer et renvoi */}
          <View className="items-center">
            {!canResend ? (
              <Text className="mb-4 text-base" style={{ color: colors.textSecondary }}>
                {t('auth.verify.resendIn', { time: formatTime(timer) })}
              </Text>
            ) : (
              <TouchableOpacity onPress={handleResendCode} className="mb-4">
                <Text className="text-[#EF4444] text-base font-semibold">
                  {t('auth.verify.resend')}
                </Text>
              </TouchableOpacity>
            )}

            <TouchableOpacity onPress={() => router.back()}>
              <Text className="text-sm" style={{ color: colors.textSecondary }}>
                {t('auth.verify.changeEmail')}
              </Text>
            </TouchableOpacity>
          </View>
    </AuthScreenLayout>
  );
}
