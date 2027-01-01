import React from 'react';
import { View, Text, TouchableOpacity } from 'react-native';
import { useRouter, type Href } from 'expo-router';
import { useForm, Controller } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { AuthScreenLayout } from '@/components/auth/AuthScreenLayout';
import { forgotPasswordSchema, type ForgotPasswordForm } from '@/utils/validation';
import { useTurnstileChallenge } from '@/features/auth/useTurnstileChallenge';
import ENV from '@/config/env';

export default function ForgotPasswordScreen() {
  const router = useRouter();
  const { forgotPassword, isLoading, error } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const { requestToken, challenge } = useTurnstileChallenge();

  const {
    control,
    handleSubmit,
    formState: { errors },
  } = useForm<ForgotPasswordForm>({
    resolver: zodResolver(forgotPasswordSchema),
    defaultValues: { email: '' },
  });

  const onSubmit = async (data: ForgotPasswordForm) => {
    try {
      const turnstileToken = ENV.TURNSTILE_ENABLED ? await requestToken('forgot_password') : undefined;
      await forgotPassword(data, turnstileToken);
      router.push({ pathname: '/(auth)/reset-password', params: { email: data.email } } as unknown as Href);
    } catch {
      // error displayed via useAuth state
    }
  };

  return (
    <AuthScreenLayout
      testID="forgot-password"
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
          <View className="flex-1 justify-center">
            {/* Icon et titre */}
            <View className="items-center mb-12">
              <View className="w-24 h-24 bg-[#EF4444]/20 rounded-full items-center justify-center mb-6">
                <View className="w-12 h-12 bg-[#EF4444] rounded-full items-center justify-center">
                  <Icon name="lock-closed" size={22} color="#FFFFFF" />
                </View>
              </View>

              <Text className="mb-3 text-2xl font-bold" style={{ color: colors.text }}>
                {t('auth.forgot.title')}
              </Text>
              
              <Text className="px-4 text-center text-base leading-6" style={{ color: colors.textSecondary }}>
                {t('auth.forgot.explanation')}
              </Text>
            </View>

            {/* Formulaire */}
            <View className="gap-6">
              <Controller
                control={control}
                name="email"
                render={({ field: { value, onChange, onBlur } }) => (
                  <Input
                    label=""
                    value={value}
                    onChangeText={onChange}
                    onBlur={onBlur}
                    placeholder={t('auth.forgot.identifier')}
                    keyboardType="email-address"
                    textContentType="emailAddress"
                    autoComplete="email"
                    error={errors.email ? t('auth.partnerScreen.emailInvalid') : undefined}
                  />
                )}
              />

              {error && (
                <Text className="text-[#EF4444] text-sm text-center">
                  {error}
                </Text>
              )}

              <Button
                label={t('auth.forgot.submit')}
                onPress={handleSubmit(onSubmit)}
                isLoading={isLoading}
              />
            </View>
          </View>

          {/* Lien vers connexion. L'espacement bas vient du gabarit (T1.1). */}
          <View className="mt-8 items-center">
            <TouchableOpacity onPress={() => router.replace('/(auth)/login')}>
              <Text className="text-sm" style={{ color: colors.textSecondary }}>
                {t('auth.forgot.backToLogin')}
              </Text>
            </TouchableOpacity>
          </View>
    </AuthScreenLayout>
  );
}
