import { Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
export default function LessonResultScreen() { const t = useT(); const { score } = useLocalSearchParams<{ score?: string }>(); const router = useRouter(); const colors = useThemeStore((state) => state.colors); return <SafeScreen><View className="flex-1 items-center justify-center px-8"><View className="h-20 w-20 items-center justify-center rounded-full bg-[#DCFCE7]"><Icon name="checkmark" size={42} color="#15803D" /></View><Text className="mt-6 text-3xl font-extrabold" style={{ color: colors.text }}>{t('explore.lessons.lessonDone')}</Text><Text className="mt-2 text-center text-base" style={{ color: colors.textSecondary }}>{t('explore.lessons.progressSaved')}</Text><Text className="mt-6 text-4xl font-extrabold text-[#EF4444]">{score ?? '—'}%</Text><TouchableOpacity onPress={() => router.replace('/(tabs)/profile')} className="mt-8 rounded-xl bg-[#EF4444] px-6 py-4"><Text className="font-bold text-white">{t('explore.lessons.seeMyProgress')}</Text></TouchableOpacity></View></SafeScreen>; }
