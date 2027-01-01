import type { ReactNode } from 'react';
import { ActivityIndicator, Text, View } from 'react-native';
import { Button } from '@/components/ui/Button';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

export function LoadingState({ label }: { label?: string }) {
  const t = useT();
  // Le repli ne peut pas rester un parametre par defaut : « t » n'existe pas
  // encore a cet endroit. Il est resolu dans le corps.
  const resolvedLabel = label ?? t('ui.loading');
  const colors = useThemeStore((state) => state.colors);
  return <View className="flex-1 items-center justify-center px-6"><ActivityIndicator color={colors.primary} /><Text className="mt-3 text-center" style={{ color: colors.textSecondary }}>{resolvedLabel}</Text></View>;
}

export function ErrorState({ title, message, retry }: { title?: string; message?: string; retry?: () => void }) {
  const t = useT();
  const resolvedTitle = title ?? t('ui.pageLoadFailed');
  const colors = useThemeStore((state) => state.colors);
  return <View className="flex-1 items-center justify-center px-8"><Text className="text-center text-lg font-bold" style={{ color: colors.text }}>{resolvedTitle}</Text>{message ? <Text className="mt-2 text-center" style={{ color: colors.textSecondary }}>{message}</Text> : null}{retry ? <View className="mt-5"><Button label={t('common.retry')} onPress={retry} /></View> : null}</View>;
}

export function EmptyState({ title, message, icon }: { title: string; message?: string; icon?: ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="flex-1 items-center justify-center px-8">{icon}<Text className="mt-4 text-center text-lg font-semibold" style={{ color: colors.text }}>{title}</Text>{message ? <Text className="mt-2 text-center" style={{ color: colors.textSecondary }}>{message}</Text> : null}</View>;
}
