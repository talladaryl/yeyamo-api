import { Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

type AppErrorScreenProps = {
  title?: string;
  message?: string;
  error?: Error;
  onRetry?: () => void;
  showContinue?: boolean;
};

export function AppErrorScreen({
  title,
  message,
  error,
  onRetry,
  showContinue = true,
}: AppErrorScreenProps) {
  const router = useRouter();
  const t = useT();
  /*
   * Les deux replis quittent la liste des parametres : « t » n'y existe pas
   * encore. C'est le meme defaut que `TrendRail` et `PhoneInput` ont revele.
   */
  const resolvedTitle = title ?? t('ui.errorTitle');
  const resolvedMessage = message ?? t('ui.errorBody');
  const colors = useThemeStore((state) => state.colors);

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(tabs)');
  };

  return (
    <SafeScreen>
      <View className="flex-1 items-center justify-center px-6">
        <View
          className="h-20 w-20 items-center justify-center rounded-full"
          style={{ backgroundColor: '#FEE2E2' }}
        >
          <Icon name="alert-circle-outline" size={44} color="#DC2626" />
        </View>

        <Text className="mt-6 text-center text-2xl font-extrabold" style={{ color: colors.text }}>
          {resolvedTitle}
        </Text>
        <Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>
          {resolvedMessage}
        </Text>

        {__DEV__ && error?.message ? (
          <View
            className="mt-5 w-full rounded-xl border p-3"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
          >
            <Text className="text-xs font-bold" style={{ color: colors.textSecondary }}>
              {t('ui.technicalDetail')}
            </Text>
            <Text className="mt-1 text-xs leading-5" selectable style={{ color: colors.textMuted }}>
              {error.message}
            </Text>
          </View>
        ) : null}

        <View className="mt-7 w-full gap-3">
          {onRetry ? (
            <TouchableOpacity
              accessibilityRole="button"
              accessibilityLabel={t('ui.retryLoading')}
              onPress={onRetry}
              className="items-center rounded-xl bg-[#EF4444] px-5 py-4"
            >
              <Text className="font-bold text-white">{t('common.retry')}</Text>
            </TouchableOpacity>
          ) : null}

          <TouchableOpacity
            accessibilityRole="button"
            accessibilityLabel={t('ui.goBackPage')}
            onPress={goBack}
            className="items-center rounded-xl border px-5 py-4"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
          >
            <Text className="font-bold" style={{ color: colors.text }}>{t('common.back')}</Text>
          </TouchableOpacity>

          {showContinue ? (
            <TouchableOpacity
              accessibilityRole="button"
              accessibilityLabel={t('ui.ignoreAndContinueLabel')}
              onPress={() => router.replace('/(tabs)')}
              className="items-center px-5 py-3"
            >
              <Text className="font-semibold text-[#EF4444]">{t('ui.ignoreAndContinue')}</Text>
            </TouchableOpacity>
          ) : null}
        </View>
      </View>
    </SafeScreen>
  );
}
