import { useEffect } from 'react';
import { Text, View } from 'react-native';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import { useRouter } from 'expo-router';
import { OnboardingLayout } from '@/components/onboarding/OnboardingLayout';
import { Icon } from '@/components/ui/Icon';
import { useOnboardingStore } from '@/features/onboarding/onboarding.store';
import { useT } from '@/features/language/useT';
import { formatAmount } from '@/features/language/format';

/*
 * T2. La liste etait une CONSTANTE de module, donc figee a la langue de la
 * compilation. Elle devient une fabrique, appelee dans le rendu, pour que les
 * legendes suivent le basculement. « Festival Ngouon » et « Hotel La Falaise »
 * sont des noms propres : ils traversent les deux langues inchanges.
 */
function sampleExperiences(t: (key: string, values?: Record<string, string | number>) => string) {
  return [
    { title: t('onboarding.step3SampleTitle'), meta: t('onboarding.step3SampleDate'), icon: 'people', color: '#38BDF8' },
    { title: 'Festival Ngouon', meta: t('onboarding.step3FestivalDate'), icon: 'musical-notes', color: '#A78BFA' }, // i18n-exempt: nom d'evenement, non traduit (glossaire)
    { title: 'Hôtel La Falaise', meta: t('onboarding.fromPrice', { amount: formatAmount(25000) }), icon: 'bed', color: '#EF4444' }, // i18n-exempt: nom d'etablissement, non traduit (glossaire)
  ] as const;
}

export default function Step3Screen() {
  const t = useT();
  const experiences = sampleExperiences(t);
  const router = useRouter();
  const { previousStep, setCurrentStep, completeOnboarding } = useOnboardingStore();

  useEffect(() => setCurrentStep(3), [setCurrentStep]);

  const finishOnboarding = async () => {
    try {
      await completeOnboarding();
    } catch {
      // Navigation remains available even if secure persistence is temporarily unavailable.
    }
    router.replace('/(auth)/login');
  };

  return (
    <OnboardingLayout
      currentStep={3}
      totalSteps={3}
      onPrevious={() => {
        previousStep();
        router.back();
      }}
      onNext={finishOnboarding}
      nextButtonText={t('onboarding.welcomeAction')}
      onSkip={finishOnboarding}
      title={t('onboarding.step3Heading')}
      subtitle={t('onboarding.step3Body')}
    >
      <View className="mx-4 flex-1 overflow-hidden rounded-[28px] bg-[#FFEDD5]">
        <Image
          source="https://images.unsplash.com/photo-1500530855697-b586d89ba3ee?w=1200"
          style={{ width: '100%', height: '100%' }}
          contentFit="cover"
          transition={500}
        />
        <LinearGradient colors={['rgba(0,0,0,0.1)', 'rgba(0,0,0,0.58)']} className="absolute inset-0" />
        <View className="absolute inset-x-4 top-5 gap-3">
          {experiences.map((experience, index) => (
            <View
              key={experience.title}
              className="flex-row items-center rounded-2xl border border-white/40 bg-white/90 p-3"
              style={{ marginLeft: index === 1 ? 28 : index === 2 ? 12 : 0 }}
            >
              <View className="h-11 w-11 items-center justify-center rounded-xl" style={{ backgroundColor: `${experience.color}20` }}>
                <Icon name={experience.icon} size={21} color={experience.color} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold text-[#18181B]">{experience.title}</Text>
                <Text className="mt-1 text-[11px] text-[#71717A]">{experience.meta}</Text>
              </View>
              <Icon name={index === 2 ? 'arrow-forward-circle' : 'bookmark-outline'} size={20} color="#EF4444" />
            </View>
          ))}
        </View>
        <View className="absolute bottom-5 left-5 right-5 rounded-2xl bg-black/35 p-4">
          <Text className="text-xs font-semibold text-white/75">{t('onboarding.step3Badge')}</Text>
          <Text className="mt-1 text-base font-bold text-white">{t('onboarding.step3Caption')}</Text>
        </View>
      </View>
    </OnboardingLayout>
  );
}
