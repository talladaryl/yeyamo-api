import { useTypedT } from '@/features/language/useT';
import { View, Text, ScrollView, TouchableOpacity } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useLocalSearchParams, useRouter, Stack } from 'expo-router';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { CTAButton } from '@/components/ui/CTAButton';
import { TrendingPlaceCard } from '@/components/explore/TrendingPlaceCard';
import { EventCard } from '@/components/explore/EventCard';
import { useRegions, useTrendingPlaces } from '@/features/explore/useExplore';
import { useUpcomingEvents } from '@/features/events/useEvents';
import { useThemeStore } from '@/features/theme/theme.store';

export default function RegionDetailScreen() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const { data: regions = [] } = useRegions();
  const { data: trendingPlaces = [] } = useTrendingPlaces();
  const { data: backendEvents = [] } = useUpcomingEvents();
  const upcomingEvents = backendEvents.map((event) => ({
    id: event.id,
    title: event.title,
    date_start: event.start_date,
    date_end: event.end_date,
    location: event.location,
    image_url: event.cover_image_url ?? '',
    attendees_count: event.participants_count,
  }));

  const region = regions.find(r => r.id === Number(id)) || regions[0];
  if (!region) return null;

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: 'transparent' },
          headerTransparent: true,
          headerTintColor: '#FFFFFF',
          headerTitle: '',
          headerLeft: () => (
            <TouchableOpacity
              onPress={() => router.back()}
              className="ml-4 bg-black/50 w-10 h-10 rounded-full items-center justify-center"
            >
              <Icon library="ionicons" name="arrow-back" size={24} color="#FFFFFF" />
            </TouchableOpacity>
          ),
        }}
      />

      <ScrollView>
        {/* Cover Image */}
        <Image
          source={{ uri: region.cover_image_url }}
          style={{ width: '100%', height: 250 }}
          contentFit="cover"
        />

        {/* Region Info */}
        <View className="px-4 pt-4">
          {/* Badge */}
          <View className="bg-[#EF4444] self-start px-3 py-1.5 rounded-full mb-3">
            <Text className="text-xs font-semibold" style={{ color: colors.text }}>
              Région de l'Ouest{/* i18n-exempt: nom propre de région */}
            </Text>
          </View>

          {/* Title */}
          <Text className="text-2xl font-bold mb-2" style={{ color: colors.text }}>
            {region.name}
          </Text>

          {/* Description */}
          <Text className="text-sm leading-6 mb-4" style={{ color: colors.textSecondary }}>
            {region.description}
          </Text>

          {/* Stats */}
          <View className="flex-row items-center justify-around rounded-2xl py-4 mb-6" style={{ backgroundColor: colors.card }}>
            <View className="items-center">
              <Text className="text-2xl font-bold" style={{ color: colors.text }}>
                {region.places_count}
              </Text>
              <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{translate('explore.lists.placesTitle')}</Text>
            </View>

            <View className="w-px h-12" style={{ backgroundColor: colors.elevated }} />

            <View className="items-center">
              <Text className="text-2xl font-bold" style={{ color: colors.text }}>
                {region.events_count}
              </Text>
              <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{translate('explore.events')}</Text>
            </View>

            <View className="w-px h-12" style={{ backgroundColor: colors.elevated }} />

            <View className="items-center">
              <Text className="text-2xl font-bold" style={{ color: colors.text }}>
                {region.experiences_count}
              </Text>
              <Text className="text-xs mt-1" style={{ color: colors.textSecondary }}>{translate('explore.experiences')}</Text>
            </View>
          </View>
        </View>

        {/* À ne pas manquer */}
        <View className="mb-6">
          <View className="px-4 flex-row items-center justify-between mb-3">
            <Text className="text-lg font-bold" style={{ color: colors.text }}>
              {translate('regions.highlights')}
            </Text>
            <TouchableOpacity
              onPress={() => router.push('/(explore)/places')}
              activeOpacity={0.7}
            >
              <Text className="text-[#EF4444] text-sm font-semibold">{translate('common.seeAll')}</Text>
            </TouchableOpacity>
          </View>

          <ScrollView
            horizontal
            showsHorizontalScrollIndicator={false}
            contentContainerStyle={{ paddingHorizontal: 16 }}
          >
            {trendingPlaces.slice(0, 3).map((place) => (
              <TrendingPlaceCard
                key={place.id}
                place={place}
                onPress={() => router.push(`/(places)/${place.id}`)}
              />
            ))}
          </ScrollView>
        </View>

        {/* Prochains événements */}
        <View className="mb-6">
          <View className="px-4 flex-row items-center justify-between mb-3">
            <Text className="text-lg font-bold" style={{ color: colors.text }}>
              {translate('regions.upcomingEvents')}
            </Text>
            <TouchableOpacity
              onPress={() => router.push('/(explore)/events')}
              activeOpacity={0.7}
            >
              <Text className="text-[#EF4444] text-sm font-semibold">{translate('common.seeAll')}</Text>
            </TouchableOpacity>
          </View>

          <ScrollView
            horizontal
            showsHorizontalScrollIndicator={false}
            contentContainerStyle={{ paddingHorizontal: 16 }}
          >
            {upcomingEvents.map((event) => (
              <EventCard
                key={event.id}
                event={event}
                onPress={() => router.push(`/(events)/${event.id}`)}
              />
            ))}
          </ScrollView>
        </View>

        {/* Spacing for CTA */}
        <View className="h-24" />
      </ScrollView>

      {/* Fixed Bottom CTA */}
      <SafeAreaView className="absolute bottom-0 left-0 right-0 border-t px-4 py-3" style={{ borderColor: colors.border, backgroundColor: colors.background }}>
        <CTAButton
          title={translate('regions.exploreTheRegion')}
          variant="primary"
          onPress={() => router.push({
            pathname: '/(explore)/places',
            params: { region: region.id },
          })}
        />
      </SafeAreaView>
    </View>
  );
}
