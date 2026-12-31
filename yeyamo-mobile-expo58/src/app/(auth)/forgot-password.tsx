import React from 'react';
import { View, Text, TouchableOpacity, KeyboardAvoidingView, Platform } from 'react-native';
import { useRouter, type Href } from 'expo-router';
import { useForm, Controller } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { LanguageSelector } from '@/components/language/LanguageSelector';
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
    <SafeScreen>
      {ENV.TURNSTILE_ENABLED ? challenge : null}
      <KeyboardAvoidingView
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
        className="flex-1"
      >
        <View className="flex-1 px-6 py-8 justify-center">
          {/* Header avec bouton retour, et le sélecteur de langue en haut à droite (T1) */}
          <View className="absolute left-6 right-6 top-8 flex-row items-center justify-between">
            <TouchableOpacity onPress={() => router.back()} accessibilityRole="button" accessibilityLabel={t('common.back')}>
              <Icon name="arrow-back" size={24} color={colors.text} />
            </TouchableOpacity>
            <LanguageSelector testID="language-selector-forgot-password" />
          </View>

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
                    error={errors.email?.message}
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

          {/* Lien vers connexion */}
          <View className="items-center pb-8">
            <TouchableOpacity onPress={() => router.replace('/(auth)/login')}>
              <Text className="text-sm" style={{ color: colors.textSecondary }}>
                {t('auth.forgot.backToLogin')}
              </Text>
            </TouchableOpacity>
          </View>
        </View>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}
