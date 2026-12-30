import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { CreationOptionCard } from '@/components/create/CreationOptionCard';
import { useAuth } from '@/features/auth/useAuth';
import { useThemeStore } from '@/features/theme/theme.store';
import { PartnerStatusScreen } from '@/components/partner-dashboard/PartnerStatusScreen';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import type { PartnerCreationOption, PartnerCreationType } from '@/features/partner/types';

const OPTIONS: PartnerCreationOption[] = [
  { id: 'publication', title: 'Créer une publication', description: 'Partagez une photo, une vidéo ou un carrousel', icon: 'images-outline', iconLibrary: 'ionicons', color: '#E60012' },
  { id: 'story', title: 'Créer une story', description: 'Publiez un moment éphémère visible pendant 24 h', icon: 'radio-button-on-outline', iconLibrary: 'ionicons', color: '#2563EB' },
  { id: 'place', title: 'Ajouter un lieu', description: 'Référencez votre établissement ou un nouveau lieu', icon: 'location-outline', iconLibrary: 'ionicons', color: '#E60012' },
  { id: 'event', title: 'Ajouter un événement', description: 'Annoncez une activité et gérez ses informations', icon: 'calendar-outline', iconLibrary: 'ionicons', color: '#F59E0B' },
  { id: 'offer', title: 'Créer une offre', description: 'Mettez en avant une promotion ou un package spécial', icon: 'pricetag-outline', iconLibrary: 'ionicons', color: '#16A34A' },
  { id: 'artwork', title: 'Publier une œuvre', description: 'Présentez une création artisanale et son histoire', icon: 'color-palette-outline', iconLibrary: 'ionicons', color: '#7C3AED' },
];

export default function PartnerChoiceScreen() {
  const router = useRouter();
  const { user } = useAuth();
  const colors = useThemeStore((state) => state.colors);
  // C3 M1. Le hub de creation partenaire est l'autre porte de l'espace partenaire,
  // celle du groupe `(partner)`. Elle passe par le MEME garde que
  // `(partner-dashboard)`, sinon « Ajouter un lieu » et « Creer une offre »
  // resteraient atteignables a un dossier non approuve -- et echoueraient en 403
  // apres que la personne a rempli le formulaire.
  const partnerAccess = usePartnerAccess();

  const open = (id: PartnerCreationType) => {
    const routes = {
      publication: '/(create)/publication',
      story: '/(partner)/story',
      place: '/(partner)/add-place-step1',
      event: '/(partner-dashboard)/events/create',
      // CP 4.2. Pointait sur `/(partner)/offer`, une maquette qui n'appelait
      // aucune API et refusait de publier hors demonstration. Le vrai ecran
      // existait deja et passait par `useCreateOffer` -- « Creer un evenement »
      // avait ete migre, « Creer une offre » avait ete oublie.
      offer: '/(partner-dashboard)/offers/create',
      artwork: '/(create)/artwork/basic-information',
    } as const;
    router.push(routes[id]);
  };

  if (!partnerAccess.canUsePartnerFeatures) {
    return (
      <>
        <PartnerStatusScreen />
      </>
    );
  }

  return (
    <SafeScreen>
      {/* F6.4. La presentation vient du layout, et de lui seul. Declaree ICI,
          elle ecrasait la correction du groupe : `choice` redevenait la
          premiere route modale de sa pile native, donc expo-router
          l'avertissait de nouveau. Le layout declare deja `headerShown: false`
          et `presentation: 'card'` pour cette route. */}
      <View className="flex-row items-center justify-between px-5 pb-3 pt-2">
        <View className="rounded-full bg-[#FEE2E2] px-3 py-1.5"><Text className="text-xs font-extrabold text-[#E60012]">ESPACE PARTENAIRE</Text></View>
        <TouchableOpacity onPress={() => router.replace('/(tabs)')} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} accessibilityLabel="Fermer">
          <Icon name="close" size={22} color={colors.text} />
        </TouchableOpacity>
      </View>
      <ScrollView contentContainerStyle={{ paddingHorizontal: 20, paddingBottom: 36 }} showsVerticalScrollIndicator={false}>
        <View className="pb-6 pt-3">
          <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>Bonjour {user?.display_name?.split(' ')[0] ?? 'partenaire'}</Text>
          <Text className="mt-2 text-3xl font-extrabold leading-9" style={{ color: colors.text }}>Que souhaitez-vous créer aujourd’hui ?</Text>
          <Text className="mt-2 text-sm leading-5" style={{ color: colors.textSecondary }}>Développez votre activité et faites rayonner vos offres sur Yeyamo.</Text>
        </View>
        {OPTIONS.map((option) => <CreationOptionCard key={option.id} option={option} onPress={() => open(option.id)} />)}
        <View className="mt-2 flex-row rounded-2xl bg-[#FEE2E2] p-4">
          <Icon name="shield-checkmark-outline" size={22} color="#E60012" />
          <Text className="ml-3 flex-1 text-xs leading-5 text-[#991B1B]">Les lieux, événements et offres sont vérifiés avant leur publication afin de protéger la communauté.</Text>
        </View>
      </ScrollView>
    </SafeScreen>
  );
}
