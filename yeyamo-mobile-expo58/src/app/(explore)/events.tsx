import { ActivityIndicator, View, Text, TouchableOpacity, FlatList } from 'react-native';
import { useRouter, Stack } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { EventCard } from '@/components/events/EventCard';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { useUpcomingEvents } from '@/features/events/useEvents';
import { useT, useAppLanguage } from '@/features/language/useT';
import { formatDayMonthYear } from '@/features/language/format';

export default function EventsListScreen() {
  const t = useT();
  const language = useAppLanguage();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const eventsQuery = useUpcomingEvents();
  const events = eventsQuery.data ?? [];

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: colors.background },
          headerTintColor: colors.text,
          headerTitle: t('explore.lists.eventsTitle'),
          headerTitleStyle: { fontSize: 18, fontWeight: '600' },
          headerLeft: () => (
            <TouchableOpacity onPress={() => router.back()} className="ml-4">
              <Icon library="ionicons" name="arrow-back" size={24} color={colors.text} />
            </TouchableOpacity>
          ),
        }}
      />

      {/* Events List */}
      <FlatList
        data={events}
        keyExtractor={(item) => item.id.toString()}
        contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 20 }}
        showsVerticalScrollIndicator={false}
        renderItem={({ item }) => {
          const formattedDate = formatDayMonthYear(item.start_date, language);

          return (
            <EventCard
              id={item.id}
              title={item.title}
              date={formattedDate}
              location={item.location}
              city={item.city}
              // T2-D 4.2. La vignette générée, pas l'original : une couverture
              // vidéo n'est pas une image, et la carte afficherait un vide.
              imageUrl={item.cover_media_id ? mediaThumbnailUrl(item.cover_media_id) : item.cover_image_url}
              // F2.2 : badge de lecture sur une couverture video ; dans Explorer
              // elle reste une miniature, elle ne se lit pas.
              coverMediaType={item.cover_media_type ?? null}
              isSaved={item.is_saved}
              onPress={() => router.push(`/(events)/${item.id}`)}
            />
          );
        }}
        ListEmptyComponent={
          /*
           * T2-B 4.2. Cet ecran n'avait AUCUN etat vide : sans evenement il
           * restait entierement blanc, et un echec reseau etait indiscernable
           * d'un agenda vide. C'est desormais la destination du filtre rapide
           * « Evenements » (T2-B 4.1), donc la vraie raison doit s'afficher.
           */
          eventsQuery.isLoading ? (
            <View className="items-center py-16"><ActivityIndicator color={colors.primary} /></View>
          ) : eventsQuery.isError ? (
            <View className="items-center px-8 py-16">
              <Icon library="ionicons" name="cloud-offline-outline" size={36} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
                {t('explore.lists.eventsLoadFailed')}
              </Text>
              <TouchableOpacity onPress={() => void eventsQuery.refetch()} className="mt-4" accessibilityRole="button">
                <Text className="font-bold text-[#EF4444]">{t('common.retry')}</Text>
              </TouchableOpacity>
            </View>
          ) : (
            <View className="items-center px-8 py-16">
              <Icon library="ionicons" name="calendar-outline" size={36} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
                {t('explore.lists.noEvent')}
              </Text>
            </View>
          )
        }
      />
    </View>
  );
}
