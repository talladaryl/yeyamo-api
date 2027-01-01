import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Stack, useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE, type NativeMapRef } from '@/components/maps/NativeMap';
import { Icon } from '@/components/ui/Icon';
import type { MapPlace } from '@/features/explore/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePlaces } from '@/features/places/usePlaces';
import { useLocation } from '@/hooks/useLocation';
import { useAuthStore } from '@/features/auth/auth.store';
import { routeScreenHref } from '@/features/maps/directions';
import { useT } from '@/features/language/useT';

const MAP_RADIUS_OPTIONS_KM = [10, 25, 50, 100] as const;
// A visual fallback only. It is never represented as the user's position and
// it never triggers a nearby-place query without an actual device location.
const FALLBACK_REGION = { latitude: 4.0511, longitude: 9.7679, latitudeDelta: 7.5, longitudeDelta: 7.5 };

export default function MapScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const [selectedPlace, setSelectedPlace] = useState<MapPlace | null>(null);
  const [radiusKm, setRadiusKm] = useState<(typeof MAP_RADIUS_OPTIONS_KM)[number]>(25);
  const [mapReady, setMapReady] = useState(false);
  const [mapLoadTimedOut, setMapLoadTimedOut] = useState(false);
  const mapRef = useRef<NativeMapRef>(null);
  const { location: currentLocation, error: locationError, isLoading: isLocationLoading, requestLocation, settingsRequired: locationSettingsRequired, openSettings: openLocationSettings } = useLocation();
  const searchLocation = currentLocation;
  const placesQuery = usePlaces({ lat: searchLocation?.latitude, lng: searchLocation?.longitude, radius_km: radiusKm });
  const mapPlaces = useMemo<MapPlace[]>(() =>
    (placesQuery.data?.pages.flatMap((page) => page.data) ?? [])
      .filter((place): place is typeof place & { lat: number; lng: number } => Number.isFinite(place.lat) && Number.isFinite(place.lng))
      .map((place) => ({
        id: place.id,
        name: place.name,
        coordinates: { latitude: place.lat, longitude: place.lng },
        rating: place.rating ?? 0,
        image_url: place.cover_image_url ?? '',
        category: place.category,
      })),
  [placesQuery.data]);

  useEffect(() => { void requestLocation(); }, [requestLocation]);
  useEffect(() => {
    if (!currentLocation) return;
    mapRef.current?.animateToRegion({ ...currentLocation, latitudeDelta: 0.04, longitudeDelta: 0.04 }, 500);
  }, [currentLocation]);
  useEffect(() => {
    if (mapReady) return undefined;
    const timeout = setTimeout(() => setMapLoadTimedOut(true), 8_000);
    return () => clearTimeout(timeout);
  }, [mapReady]);

  const recenter = async () => {
    const location = currentLocation ?? await requestLocation();
    if (location) mapRef.current?.animateToRegion({ ...location, latitudeDelta: 0.04, longitudeDelta: 0.04 }, 500);
  };
  const nextRadius = () => {
    const index = MAP_RADIUS_OPTIONS_KM.indexOf(radiusKm);
    setRadiusKm(MAP_RADIUS_OPTIONS_KM[(index + 1) % MAP_RADIUS_OPTIONS_KM.length]);
  };
  const selectedOrNoticeVisible = Boolean(selectedPlace || (!isDemo && !currentLocation));

  return <View className="flex-1" style={{ backgroundColor: colors.background }}>
    <Stack.Screen options={{ headerShown: false }} />
    <NativeMap
      ref={mapRef}
      provider={PROVIDER_GOOGLE}
      style={{ flex: 1 }}
      initialRegion={FALLBACK_REGION}
      showsUserLocation={Boolean(currentLocation)}
      showsMyLocationButton={false}
      onMapReady={() => { setMapReady(true); setMapLoadTimedOut(false); }}
      onPress={() => setSelectedPlace(null)}
    >
      {mapPlaces.map((place) => <NativeMarker key={String(place.id)} coordinate={place.coordinates} onPress={() => setSelectedPlace(place)}><View className="h-10 w-10 items-center justify-center rounded-full border-2" style={{ backgroundColor: colors.primary, borderColor: colors.card }}><Icon library="ionicons" name="location" size={20} color={colors.background} /></View></NativeMarker>)}
    </NativeMap>

    <SafeAreaView className="absolute left-0 right-0 top-0" pointerEvents="box-none">
      <View className="flex-row items-center justify-between px-4 pt-3">
        <MapControl onPress={() => router.back()} label={t('common.back')}><Icon library="ionicons" name="arrow-back" size={24} color={colors.text} /></MapControl>
        <View className="flex-row gap-3"><MapControl onPress={() => router.push('/(explore)/search')} label={t('common.search')}><Icon library="ionicons" name="search" size={24} color={colors.text} /></MapControl><MapControl onPress={nextRadius} label={t('explore.mapScreen.changeRadius', { km: radiusKm })}><Text className="text-xs font-extrabold" style={{ color: colors.primary }}>{radiusKm}</Text></MapControl></View>
      </View>
    </SafeAreaView>

    {!mapReady ? <View className="absolute left-4 right-4 top-28 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{mapLoadTimedOut ? t('explore.mapUnavailable') : t('explore.mapScreen.loading')}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{mapLoadTimedOut ? t('explore.mapScreen.nativeFailed') : t('explore.mapScreen.initializing')}</Text></View> : null}

    {selectedPlace ? <PlacePreview place={selectedPlace} onClose={() => setSelectedPlace(null)} onOpen={() => router.push(`/(places)/${selectedPlace.id}`)} onRoute={() => { const href = routeScreenHref({ latitude: selectedPlace.coordinates.latitude, longitude: selectedPlace.coordinates.longitude, label: selectedPlace.name }); if (href) router.push(href); }} /> : null}
    {!selectedPlace && !isDemo && !currentLocation ? <LocationNotice loading={isLocationLoading} message={locationError} onRetry={() => void requestLocation()} settingsRequired={locationSettingsRequired} onOpenSettings={openLocationSettings} /> : null}
    {!selectedPlace && Boolean(currentLocation) && placesQuery.isPending ? <MapNotice title={t('explore.mapScreen.searchingPlaces')} message={t('explore.mapScreen.loadingAround')} /> : null}
    {!selectedPlace && Boolean(currentLocation) && placesQuery.isError ? <MapNotice title={t('explore.placesUnavailable')} message={t('explore.mapScreen.loadFailed')} actionLabel={t('explore.mapScreen.retry')} onAction={() => void placesQuery.refetch()} /> : null}
    {!selectedPlace && Boolean(currentLocation) && !placesQuery.isPending && !placesQuery.isError && !mapPlaces.length ? <MapNotice title={t('explore.mapScreen.noPlaceInRadius')} message={t('explore.mapScreen.noPlaceInRadiusHint')} /> : null}

    <TouchableOpacity onPress={() => void recenter()} className="absolute right-4 h-12 w-12 items-center justify-center rounded-full shadow-lg" style={{ bottom: selectedOrNoticeVisible ? 230 : 32, backgroundColor: colors.card }} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={t('explore.mapScreen.recenter')}><Icon library="ionicons" name="locate" size={24} color={colors.primary} /></TouchableOpacity>
  </View>;
}

function MapControl({ onPress, label, children }: { onPress: () => void; label: string; children: ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.card }} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={label}>{children}</TouchableOpacity>;
}

function MapNotice({ title, message, actionLabel, onAction }: { title: string; message: string; actionLabel?: string; onAction?: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="absolute bottom-6 left-4 right-4 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{title}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{message}</Text>{actionLabel && onAction ? <TouchableOpacity onPress={onAction} className="mt-3 self-start" accessibilityRole="button"><Text className="font-bold" style={{ color: colors.primary }}>{actionLabel}</Text></TouchableOpacity> : null}</View>;
}

// R2 lot B : quand l'autorisation est refusee definitivement, « Reessayer » ne fait
// RIEN -- le systeme ne representera plus la boite de dialogue. Le bouton doit alors
// mener aux reglages, seule issue reelle.
function LocationNotice({ loading, message, onRetry, settingsRequired, onOpenSettings }: { loading: boolean; message: string | null; onRetry: () => void; settingsRequired: boolean; onOpenSettings: () => void }) {
  const t = useT();
  const actionLabel = loading ? undefined : settingsRequired ? t('explore.mapScreen.openSettings') : t('explore.mapScreen.retry');
  return <MapNotice title={loading ? t('explore.mapScreen.locating') : t('explore.mapScreen.locationUnavailable')} message={message ?? t('explore.mapScreen.locationHint')} actionLabel={actionLabel} onAction={settingsRequired ? onOpenSettings : onRetry} />;
}

// C6 R2. « Voir le trajet » depuis la carte elle-meme : c'est l'endroit ou la
// question se pose vraiment -- on regarde un point sur la carte et on veut savoir
// comment y aller. Le bouton mene a l'ecran de trajet interne, jamais a Google Maps.
function PlacePreview({ place, onClose, onOpen, onRoute }: { place: MapPlace; onClose: () => void; onOpen: () => void; onRoute: () => void }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="absolute bottom-0 left-0 right-0 rounded-t-3xl border-t p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><TouchableOpacity onPress={onOpen} activeOpacity={0.9} className="flex-row gap-3" accessibilityRole="button" accessibilityLabel={t('explore.mapScreen.openPlace', { name: place.name })}>{place.image_url ? <Image source={{ uri: place.image_url }} style={{ width: 100, height: 100, borderRadius: 12 }} contentFit="cover" /> : <View className="h-[100px] w-[100px] items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}><Icon name="location-outline" size={26} color={colors.textMuted} /></View>}<View className="flex-1 justify-center"><Text className="mb-1 text-lg font-bold" style={{ color: colors.text }}>{place.name}</Text>{place.rating != null ? <View className="mb-2 flex-row items-center gap-1"><Icon library="ionicons" name="star" size={16} color={colors.primary} /><Text className="text-sm" style={{ color: colors.text }}>{place.rating}</Text></View> : null}<TouchableOpacity onPress={onClose} className="absolute right-0 top-0" accessibilityRole="button" accessibilityLabel={t('common.close')}><Icon library="ionicons" name="close" size={24} color={colors.textMuted} /></TouchableOpacity></View></TouchableOpacity><TouchableOpacity onPress={onRoute} className="mt-3 min-h-12 flex-row items-center justify-center rounded-xl px-4 py-3" style={{ backgroundColor: colors.primary }} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={t('explore.mapScreen.routeTo', { name: place.name })}><Icon library="feather" name="navigation" size={18} color="#FFFFFF" /><Text className="ml-2 text-sm font-extrabold text-white">{t('explore.mapScreen.seeRoute')}</Text></TouchableOpacity></View>;
}
