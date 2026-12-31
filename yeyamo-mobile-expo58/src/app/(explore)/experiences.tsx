import { ActivityIndicator, FlatList, TouchableOpacity, View } from 'react-native';
import { useRouter, Stack } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { ExperienceCard } from '@/components/experiences/ExperienceCard';
import { OfferCard } from '@/components/offers/OfferCard';
import { mockExperiences } from '@/features/experiences/mockData';
import { useThemeStore } from '@/features/theme/theme.store';
import { ListStateMessage } from '@/components/explore/ListStateMessage';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePublicOffers } from '@/features/offers/useOffers';
import type { PublicOffer } from '@/features/offers/offers.types';
import { useT } from '@/features/language/useT';

/**
 * AP 2.7 a — « Expériences » liste les offres de type ACTIVITY.
 *
 * <p><strong>Le défaut corrigé.</strong> Cet écran appelait
 * {@code useDiscoverySearch('', 'EXPERIENCE')}. Aucun consommateur n'écrit de
 * document {@code EXPERIENCE} dans l'index de découverte :
 * `DiscoveryEventConsumer` ne traite que `catalog.events`, `content.events` et
 * `interaction.events`, et aucun de ces flux ne porte d'expérience. La réponse
 * était donc toujours vide, quoi qu'il y ait en base — exactement le même défaut
 * que le filtre « Événements » de T2-B 4.1, et il était resté ici.</p>
 *
 * <p><strong>Ce que l'écran montre maintenant.</strong> Les offres réservables de
 * type {@code ACTIVITY}, lues par {@code GET /offers?kind=ACTIVITY} — c'est-à-dire
 * les « activités guidées et ateliers » que l'entrée d'Explorer promet. La donnée
 * existe et elle est servie par booking-service : l'offre publiée avec ses quatre
 * créneaux était déjà là, rien ne menait jusqu'à elle par cet écran.</p>
 *
 * <p>La carte est celle de « À réserver » (`components/offers/OfferCard.tsx`) :
 * une seule carte pour un seul objet, et la destination est la vraie page de
 * l'offre — pas un renvoi vers la recherche, qui était la destination précédente
 * et ne menait nulle part non plus.</p>
 *
 * <p>Le mode démonstration garde ses expériences fictives : elles ne passent par
 * aucun service, et c'est le seul endroit où le type « expérience » existe
 * vraiment dans l'application.</p>
 */
export default function ExperiencesListScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const query = usePublicOffers('ACTIVITY');
  const offers = query.data?.pages.flatMap((page) => page.content) ?? [];

  const header = <Stack.Screen options={{
    headerShown: true,
    headerStyle: { backgroundColor: colors.background },
    headerTintColor: colors.text,
    headerTitle: t('explore.lists.experiencesTitle'),
    headerLeft: () => <TouchableOpacity onPress={() => router.back()} className="ml-4"><Icon name="arrow-back" size={24} color={colors.text} /></TouchableOpacity>,
  }} />;

  if (isDemo) return <View className="flex-1" style={{ backgroundColor: colors.background }}>{header}<FlatList
    data={mockExperiences}
    keyExtractor={(item) => String(item.id)}
    contentContainerStyle={{ padding: 16, paddingBottom: 32 }}
    renderItem={({ item }) => <ExperienceCard id={item.id} title={item.title} location={item.location} rating={item.rating} reviewsCount={item.reviews_count} priceFrom={item.price_from} currency={item.currency} imageUrl={item.cover_image_url} isSaved={item.is_saved} onPress={() => router.push(`/(experiences)/${item.id}`)} />}
  /></View>;

  if (query.isPending) return <View className="flex-1 items-center justify-center" style={{ backgroundColor: colors.background }}>{header}<ActivityIndicator color={colors.primary} /></View>;

  return <View className="flex-1" style={{ backgroundColor: colors.background }}>{header}<FlatList<PublicOffer>
    data={offers}
    keyExtractor={(item) => item.id}
    contentContainerStyle={{ padding: 16, paddingBottom: 32 }}
    refreshing={query.isRefetching}
    onRefresh={() => void query.refetch()}
    onEndReached={() => { if (query.hasNextPage && !query.isFetchingNextPage) void query.fetchNextPage(); }}
    onEndReachedThreshold={0.4}
    ListFooterComponent={query.isFetchingNextPage ? <ActivityIndicator className="py-4" color={colors.primary} /> : undefined}
    renderItem={({ item }) => <OfferCard offer={item} onPress={() => router.push(`/(offers)/${item.id}`)} />}
    ListEmptyComponent={<ListStateMessage
      isError={query.isError}
      onRetry={() => void query.refetch()}
      emptyLabel={t('explore.lists.noBookableActivity')}
      errorLabel={t('explore.lists.activitiesLoadFailed')}
      icon="sparkles-outline"
    />}
  /></View>;
}
