import { View, Text, ScrollView, TouchableOpacity } from 'react-native';
import { useRouter, Stack } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { CreationOptionCard } from '@/components/create/CreationOptionCard';
import { LoadingState } from '@/components/ui/ViewStates';
import { useAuthStore } from '@/features/auth/auth.store';
import { useCountryFeature } from '@/features/country/country.hooks';
import { useCountryStore } from '@/features/country/country.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { traceCountryRuntime } from '@/features/country/country.runtime-trace';
import type { CreationOption } from '@/features/create/types';

const commonOptions: CreationOption[] = [
  { id: 'publication', title: 'Créer une publication', description: 'Partagez une photo, une vidéo ou un texte', icon: 'phone-portrait', iconLibrary: 'ionicons', color: '#EF4444' },
  { id: 'story', title: 'Créer une story', description: 'Partagez un moment qui disparaît après 24h', icon: 'book', iconLibrary: 'ionicons', color: '#F59E0B' },
  { id: 'event', title: 'Créer une sortie', description: 'Invitez la communauté à une activité', icon: 'calendar', iconLibrary: 'ionicons', color: '#10B981' },
  { id: 'place', title: 'Suggérer un lieu', description: 'Proposez un lieu à découvrir sur Yeyamo', icon: 'location', iconLibrary: 'ionicons', color: '#3B82F6' },
  { id: 'culture', title: 'Transmettre un savoir', description: 'Proposez un récit, une tradition ou une expression', icon: 'leaf', iconLibrary: 'ionicons', color: '#B45309' },
];
const artworkOption: CreationOption = { id: 'artwork', title: 'Ajouter une œuvre', description: 'Présentez une création de votre atelier', icon: 'color-palette', iconLibrary: 'ionicons', color: '#7C3AED' };

export default function CreateChoiceScreen() {
  const router = useRouter();
  const userType = useAuthStore((state) => state.user?.user_type);
  const cultureEnabled = useCountryFeature('cultureModuleEnabled');
  const commerceEnabled = useCountryFeature('artisanCommerceEnabled');
  const contentPublishingEnabled = useCountryFeature('contentPublishingEnabled');
  const placePublishingEnabled = useCountryFeature('placePublishingEnabled');
  const eventFeatureEnabled = useCountryFeature('eventFeatureEnabled');
  // Les options derivent entierement de la configuration pays. Un echec de
  // chargement les met donc toutes a `false`, ce qui est indistinguable d'un
  // pays ou la publication n'est pas activee : il faut lire l'etat de
  // resolution pour ne pas accuser le pays d'une panne (cf. RAPPORT_15 D2).
  const resolutionStatus = useCountryStore((state) => state.resolutionStatus);
  const configurationError = useCountryStore((state) => state.configurationError);
  const bootstrapAttempt = useCountryStore((state) => state.bootstrapAttempt);
  const retryCountryBootstrap = useCountryStore((state) => state.retryCountryBootstrap);
  const colors = useThemeStore((state) => state.colors);
  // Seule une session backend amorce reellement le pays : pour une session
  // demo, `resolutionStatus` reste PROFILE_LOADING indefiniment (l'effet de
  // `_layout.tsx` est reserve au mode backend). Afficher l'indicateur de
  // chargement sur cet etat y tournerait sans fin : ces sessions gardent donc
  // le comportement d'origine, pilote par les seuls drapeaux.
  const isBackendSession = useAuthStore((state) => state.sessionMode === 'backend');
  const isResolving = isBackendSession && (resolutionStatus === 'PROFILE_LOADING' || resolutionStatus === 'COUNTRY_LOADING');
  const isUnavailable = isBackendSession && configurationError === 'unavailable';
  const options = [
    ...commonOptions.filter((option) => {
      if (option.id === 'publication' || option.id === 'story') return contentPublishingEnabled;
      if (option.id === 'event') return contentPublishingEnabled && eventFeatureEnabled;
      if (option.id === 'place') return contentPublishingEnabled || placePublishingEnabled;
      return cultureEnabled && contentPublishingEnabled;
    }),
    ...(userType === 'partner' && commerceEnabled ? [artworkOption] : []),
  ];
  const close = () => { if (router.canGoBack()) router.back(); else router.replace('/(tabs)'); };
  const open = (id: CreationOption['id']) => {
    const routes: Partial<Record<CreationOption['id'], string>> = { publication: '/(create)/publication', story: '/(create)/story', event: '/(create)/event', place: '/(create)/suggest-place-step1', culture: '/(create)/culture-contribution', artwork: '/(create)/artwork/basic-information' };
    const route = routes[id]; if (route) router.push(route as never);
  };
  const retry = () => {
    traceCountryRuntime('COUNTRY_BOOTSTRAP_RETRY', {
      trigger: 'manual',
      bootstrapAttempt: bootstrapAttempt + 1,
    });
    retryCountryBootstrap();
  };

  return <View className="flex-1" style={{ backgroundColor: colors.background }}><Stack.Screen options={{ presentation: 'modal', headerShown: true, headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.text, headerTitle: '', headerLeft: () => null }} />
    {isResolving
      ? <LoadingState label="Chargement des options de création…" />
      : <ScrollView className="flex-1 px-4" showsVerticalScrollIndicator={false}>
          <View className="pb-6 pt-4">
            <Text className="mb-2 text-2xl font-bold" style={{ color: colors.text }}>Bonjour</Text>
            <Text className="text-2xl font-bold" style={{ color: colors.text }}>Que souhaitez-vous partager aujourd’hui ?</Text>
          </View>
          <View className="pb-6">
            {isUnavailable
              ? <View className="items-center rounded-2xl px-5 py-8" style={{ backgroundColor: colors.card }}>
                  <Icon library="ionicons" name="cloud-offline-outline" size={32} color={colors.textMuted} />
                  <Text className="mt-3 text-center text-lg font-bold" style={{ color: colors.text }}>Options indisponibles</Text>
                  <Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>Impossible de charger les options de création. Vérifiez votre connexion.</Text>
                  <View className="mt-5 w-full">
                    <Button label="Réessayer" onPress={retry} disabled={isResolving} />
                  </View>
                </View>
              : <>
                  {options.map((option) => <CreationOptionCard key={option.id} option={option} onPress={() => open(option.id)} />)}
                  {options.length === 0 ? <Text className="py-8 text-center text-sm" style={{ color: colors.textMuted }}>La publication n’est pas activée pour votre pays.</Text> : null}
                </>}
          </View>
        </ScrollView>}
    <TouchableOpacity onPress={close} className="absolute bottom-8 left-1/2 -ml-6 h-12 w-12 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} activeOpacity={0.7}><Icon library="ionicons" name="close" size={24} color={colors.textSecondary} /></TouchableOpacity>
  </View>;
}
