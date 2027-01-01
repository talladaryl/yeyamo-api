import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { useRouter } from 'expo-router';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { FilterChips, PartnerPage } from '@/components/partner-dashboard/PartnerPage';
import { useMyPartnerPlaces } from '@/features/partner/partner-places.hooks';
import { useThemeStore } from '@/features/theme/theme.store';

const FILTERS = ['partner.filters.allItems', 'partner.filters.activeItems', 'partner.filters.pending', 'partner.filters.inactive'] as const;

export default function EstablishmentsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const places = useMyPartnerPlaces();
  const [filter, setFilter] = useState<string>(FILTERS[0]);
  return (
    <PartnerPage title={translate('partner.myVenues')} subtitle={translate('partner.manageYourPlacesAndTheirDetails')} actionIcon="add" onAction={() => router.push('/(partner)/add-place-step1')}>
      <FilterChips values={FILTERS} selected={filter} onSelect={setFilter} />
      {places.isLoading ? <ActivityIndicator className="mt-10" color={colors.primary} /> : null}
      {places.isError ? <View className="mt-8 items-center"><Text style={{ color: colors.textSecondary }}>{translate('partner.couldntLoadYourVenues')}</Text><TouchableOpacity onPress={() => places.refetch()} className="mt-4 rounded-full bg-[#EF4444] px-5 py-3"><Text className="font-bold text-white">{translate('common.retry')}</Text></TouchableOpacity></View> : null}
      {!places.isLoading && !places.isError && (places.data?.length ?? 0) === 0 ? <Text className="mt-10 text-center" style={{ color: colors.textSecondary }}>{translate('partner.noVenuesYet')}</Text> : null}
      {(places.data ?? []).map((item) => (
        <View key={item.id} className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          <TouchableOpacity onPress={() => router.push(`/(places)/${item.id}`)} accessibilityRole="button" accessibilityLabel={translate('partner.openV0', { v0: String(item.name) })}>
            <Text className="text-base font-bold" style={{ color: colors.text }}>{item.name}</Text>
            <Text className="mt-2 text-xs font-semibold" style={{ color: item.status === 'PUBLISHED' ? '#10B981' : colors.textSecondary }}>{item.status === 'PUBLISHED' ? translate('partner.published') : item.status}</Text>
          </TouchableOpacity>
          {/*
            P2 e. Le seul chemin qui donne une photo à un lieu déjà publié.

            <p>Les six lieux en ligne n'en ont aucune : le parcours de création
            n'en demandait pas, et aucun écran ne permettait d'en ajouter après
            coup. Sans cette entrée, leur carte resterait le visuel de leur
            catégorie pour toujours.</p>
          */}
          <TouchableOpacity
            onPress={() => router.push({ pathname: '/(partner)/edit-place-photos', params: { placeId: String(item.id) } })}
            className="mt-3 min-h-11 flex-row items-center justify-between"
            accessibilityRole="button"
            accessibilityLabel={translate('partner.editPhotosOfV0', { v0: String(item.name) })}
          >
            <Text className="text-xs font-extrabold" style={{ color: colors.primary }}>{translate('partner.editPhotos')}</Text>
            <Text className="text-xs" style={{ color: colors.textMuted }}>{translate('partner.coverAndGallery')}</Text>
          </TouchableOpacity>
        </View>
      ))}
    </PartnerPage>
  );
}
