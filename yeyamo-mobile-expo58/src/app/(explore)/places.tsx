import { useState } from 'react';
import { ActivityIndicator, View, Text, FlatList, TouchableOpacity } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter, useLocalSearchParams, Stack } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { PlaceListItem, type PlaceListItemModel } from '@/components/explore/PlaceListItem';
import { useCategories, useTrendingPlaces } from '@/features/explore/useExplore';
import { usePlaces } from '@/features/places/usePlaces';
import { nearbyRadiusKm } from '@/features/places/distance';
import { useCountryProfile } from '@/features/country/country.hooks';
import { useLocation } from '@/hooks/useLocation';
import { useAuthStore } from '@/features/auth/auth.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

type FilterTab = 'all' | 'popular' | 'nearby';

export default function PlacesListScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const params = useLocalSearchParams();
  const { data: trendingPlaces = [] } = useTrendingPlaces();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const currentLocation = useLocation();
  const [activeFilter, setActiveFilter] = useState<FilterTab>('all');
  const regionId = typeof params.regionId === 'string' ? Number(params.regionId) : null;
  const regionCode = typeof params.regionCode === 'string' ? params.regionCode : null;
  const regionName = typeof params.region === 'string' ? params.region : null;
  const category = typeof params.category === 'string' ? params.category : null;

  const filters: { id: FilterTab; label: string }[] = [
    { id: 'all', label: t('explore.catalog.allCategories') },
    { id: 'popular', label: t('explore.popular') },
    { id: 'nearby', label: t('explore.lists.nearMe') },
  ];

  const allPlacesQuery = usePlaces({ city: regionCode ?? undefined, categoryCode: category ?? undefined });
  /**
   * Le filtre « Pres de moi » respecte enfin le rayon du profil (T2-B 5.1).
   *
   * <p>Il etait fige a 25 km, quelle que soit la valeur enregistree dans
   * `local_radius_km` ; `nearbyRadiusKm` reprend celle du profil et la borne a
   * ce que `GET /places/nearby` accepte.</p>
   */
  const localRadiusKm = useCountryProfile().data?.localRadiusKm ?? null;
  const nearbyPlacesQuery = usePlaces({ lat: currentLocation.location?.latitude, lng: currentLocation.location?.longitude, radius_km: nearbyRadiusKm(localRadiusKm) });
  const remoteAllPlaces = allPlacesQuery.data?.pages.flatMap((page) => page.data) ?? [];
  const nearbyPlaces = nearbyPlacesQuery.data?.pages.flatMap((page) => page.data) ?? [];
  const popularPlaces = trendingPlaces.filter((place) => !regionCode || String(place.region_id) === String(regionCode));
  /**
   * Le nom affiché de la catégorie demandée (T2-B 4.2).
   *
   * <p>L'URL porte le slug — « restaurant » — et l'état vide doit nommer la
   * catégorie telle que la personne l'a vue. Le référentiel est déjà chargé par
   * Explorer ; cette lecture vient du même cache.</p>
   */
  const { data: categories = [] } = useCategories();
  const categoryLabel = category
    ? categories.find((item) => item.id === category)?.label ?? null
    : null;

  const filteredPlaces: PlaceListItemModel[] = isDemo ? trendingPlaces.filter((place) => (!regionCode || String(place.region_id) === String(regionCode) || String(place.region_id) === String(regionId)) && (!category || place.category === category)) : activeFilter === 'nearby' ? nearbyPlaces : activeFilter === 'popular' ? popularPlaces : remoteAllPlaces;

  return (
    <SafeAreaView className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: colors.background },
          headerTintColor: colors.text,
          headerTitle: regionName ? `${t('explore.lists.placesTitle')} - ${regionName}` : t('explore.lists.placesTitle'),
          headerLeft: () => (
            <TouchableOpacity onPress={() => router.back()} className="pl-4">
              <Icon library="ionicons" name="arrow-back" size={28} color={colors.text} />
            </TouchableOpacity>
          ),
        }}
      />

      {/* Filter Tabs */}
      <View className="px-4 pt-3 pb-4">
        <View className="flex-row gap-2">
          {filters.map((filter) => (
            <TouchableOpacity
              key={filter.id}
              onPress={() => { setActiveFilter(filter.id); if (filter.id === 'nearby' && !currentLocation.location) void currentLocation.requestLocation(); }}
              className={`px-4 py-2 rounded-full ${
                activeFilter === filter.id
                  ? 'bg-[#EF4444]'
                  : ''
              }`}
              style={activeFilter === filter.id ? undefined : { backgroundColor: colors.card, borderColor: colors.border, borderWidth: 1 }}
              activeOpacity={0.8}
            >
              <Text
                className={`text-sm font-medium ${
                  activeFilter === filter.id
                    ? 'text-white'
                    : ''
                }`}
                style={activeFilter === filter.id ? undefined : { color: colors.textSecondary }}
              >
                {filter.label}
              </Text>
            </TouchableOpacity>
          ))}
        </View>
      </View>

      {/* Places List */}
      <FlatList<PlaceListItemModel>
        data={filteredPlaces}
        keyExtractor={(item) => String(item.id)}
        contentContainerClassName="px-4 pb-20"
        renderItem={({ item }) => (
              <PlaceListItem
                place={item}
                onPress={() => router.push(`/(places)/${item.id}`)}
              />
        )}
        ListEmptyComponent={
          /*
           * T2-B 4.2. L'état vide dit la VRAIE raison, et nomme la catégorie.
           *
           * <p>Il n'y en avait aucun : la liste affichait « 0 lieu » et rien
           * d'autre, ce qui ne distingue pas « aucun lieu publié » de « la
           * requête a échoué » ni de « vous n'avez pas autorisé la
           * localisation ».</p>
           */
          allPlacesQuery.isLoading || nearbyPlacesQuery.isLoading ? (
            <View className="items-center py-16"><ActivityIndicator color={colors.primary} /></View>
          ) : allPlacesQuery.isError || nearbyPlacesQuery.isError ? (
            <View className="items-center px-8 py-16">
              <Icon library="ionicons" name="cloud-offline-outline" size={36} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
                {t('explore.lists.placesLoadFailed')}
              </Text>
              <TouchableOpacity onPress={() => { void allPlacesQuery.refetch(); void nearbyPlacesQuery.refetch(); }} className="mt-4" accessibilityRole="button">
                <Text className="font-bold text-[#EF4444]">{t('common.retry')}</Text>
              </TouchableOpacity>
            </View>
          ) : activeFilter === 'nearby' && !isDemo && !currentLocation.location ? (
            <View className="items-center px-8 py-16">
              <Icon library="ionicons" name="location-outline" size={36} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
                {currentLocation.error ?? t('explore.lists.placesLocationHint')}
              </Text>
            </View>
          ) : (
            <View className="items-center px-8 py-16">
              <Icon library="ionicons" name="compass-outline" size={36} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
                {categoryLabel
                  ? t('explore.lists.noPublishedCategory', { category: categoryLabel.toLowerCase() })
                  : t('explore.lists.noPlace')}
              </Text>
            </View>
          )
        }
        ListHeaderComponent={
          <View><Text className="text-sm mb-4" style={{ color: colors.textSecondary }}>
            {t('explore.lists.placesCount', { count: filteredPlaces.length })}
            {regionName ? ` ${t('explore.lists.inRegion', { region: regionName })}` : ''}
          </Text></View>
        }
      />

      {/* FAB Button */}
      <TouchableOpacity
        onPress={() => router.push('/(explore)/map')}
        className="absolute bottom-20 right-4 bg-[#EF4444] w-14 h-14 rounded-full items-center justify-center shadow-lg"
        activeOpacity={0.8}
      >
        <Icon library="ionicons" name="map" size={28} color="#FFFFFF" />
      </TouchableOpacity>
    </SafeAreaView>
  );
}
