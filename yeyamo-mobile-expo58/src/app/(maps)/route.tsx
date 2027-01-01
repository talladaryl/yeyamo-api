import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { NativeMap, NativeMarker, NativePolyline, PROVIDER_GOOGLE, type NativeMapRef } from '@/components/maps/NativeMap';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useLocation } from '@/hooks/useLocation';
import { useRoute } from '@/features/maps/useRoute';
import {
  TRAVEL_MODES,
  estimateDurationSeconds,
  formatDistance,
  formatDuration,
  routeFallback,
} from '@/features/maps/route-format';
import { haversineMeters, isUsableCoordinate, regionFor, type LatLng } from '@/utils/polyline';

/**
 * L'écran de trajet : la carte, la trace, et la distance (C6 R2).
 *
 * <p>Décision de Daryl : l'itinéraire reste dans YeYamo. Cet écran remplace
 * l'ouverture de Google Maps ou d'Apple Maps — la personne ne quitte plus
 * l'application pour voir comment se rendre à une sortie ou à un lieu.</p>
 *
 * <p>Ce que cet écran garantit sur le coût : <strong>un seul appel</strong> par
 * ouverture et par mode. Le calcul est demandé par {@link useRoute}, qui ne
 * redemande ni au retour de focus, ni à la reconnexion, ni au remontage. Changer
 * de mode est le SEUL geste qui peut déclencher un second appel, et c'est un
 * geste volontaire.</p>
 *
 * <p>Ce qu'il garantit sur l'honnêteté de l'affichage : quand le serveur ne rend
 * pas de trajet, la carte trace une ligne droite <em>pointillée</em> et l'encart
 * dit pourquoi. Jamais une route inventée, jamais un écran vide. La durée du
 * repli est annoncée comme une estimation.</p>
 */
export default function RouteMapScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const parameters = useLocalSearchParams<{
    destinationLat?: string;
    destinationLng?: string;
    originLat?: string;
    originLng?: string;
    label?: string;
  }>();

  const [mode, setMode] = useState<'DRIVE' | 'WALK'>('DRIVE');
  const mapRef = useRef<NativeMapRef>(null);
  const {
    location: currentLocation,
    error: locationError,
    isLoading: locationLoading,
    requestLocation,
    settingsRequired,
    openSettings,
  } = useLocation();

  const destination = useMemo(() => point(parameters.destinationLat, parameters.destinationLng), [
    parameters.destinationLat, parameters.destinationLng,
  ]);
  // Une origine explicite sert la création de sortie : la personne y compare un
  // lieu envisagé à un point de départ choisi, qui n'est pas forcément le sien.
  const fixedOrigin = useMemo(() => point(parameters.originLat, parameters.originLng), [
    parameters.originLat, parameters.originLng,
  ]);
  // Memoise : l'objet de position sert de dependance a la region cadree et a la
  // ligne droite. Reconstruit a chaque rendu, il recadrerait la carte sans arret.
  const origin = useMemo<LatLng | null>(() => fixedOrigin ?? (currentLocation
    ? { latitude: currentLocation.latitude, longitude: currentLocation.longitude }
    : null), [fixedOrigin, currentLocation]);
  const label = typeof parameters.label === 'string' && parameters.label.trim()
    ? parameters.label.trim()
    : translate('explore.trendTypes.destination');

  useEffect(() => {
    if (!fixedOrigin) void requestLocation();
  }, [fixedOrigin, requestLocation]);

  const route = useRoute(origin, destination, mode);

  // La carte se cadre sur le trajet entier dès qu'il est connu : sans cela, elle
  // s'ouvre sur l'origine et il faut pincer pour voir où l'on va.
  const straightLine = useMemo<LatLng[]>(
    () => (origin && destination ? [origin, destination] : []),
    [origin, destination],
  );
  const tracedPoints = route.data?.points?.length ? route.data.points : [];
  const framed = useMemo(
    () => regionFor(tracedPoints.length ? tracedPoints : straightLine),
    // La trace est reconstruite à chaque rendu : la longueur suffit à savoir
    // qu'elle a changé, et évite de recadrer la carte à chaque passage.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [tracedPoints.length, straightLine],
  );
  useEffect(() => {
    if (framed) mapRef.current?.fitToCoordinates?.([
      { latitude: framed.latitude - framed.latitudeDelta / 2, longitude: framed.longitude - framed.longitudeDelta / 2 },
      { latitude: framed.latitude + framed.latitudeDelta / 2, longitude: framed.longitude + framed.longitudeDelta / 2 },
    ], { edgePadding: { top: 90, right: 60, bottom: 260, left: 60 }, animated: true });
  }, [framed]);

  const fallback = route.isError ? routeFallback(route.error?.code) : null;
  const showStraightLine = Boolean(straightLine.length === 2
    && (fallback?.showStraightLine || (!route.isPending && tracedPoints.length === 0 && !route.isError)));
  const straightMeters = straightLine.length === 2
    ? haversineMeters(straightLine[0], straightLine[1])
    : null;

  const distanceText = tracedPoints.length
    ? formatDistance(route.data?.distanceMeters)
    : formatDistance(straightMeters);
  const durationText = tracedPoints.length
    ? formatDuration(route.data?.durationSeconds)
    : straightMeters != null ? formatDuration(estimateDurationSeconds(straightMeters, mode)) : '—';

  const recenter = async () => {
    if (framed) {
      mapRef.current?.animateToRegion?.(framed, 400);
      return;
    }
    const position = currentLocation ?? await requestLocation();
    if (position) {
      mapRef.current?.animateToRegion?.(
        { latitude: position.latitude, longitude: position.longitude, latitudeDelta: 0.04, longitudeDelta: 0.04 },
        400,
      );
    }
  };

  return <View className="flex-1" style={{ backgroundColor: colors.background }}>
    <Stack.Screen options={{ headerShown: false }} />

    {destination ? <NativeMap
      ref={mapRef}
      provider={PROVIDER_GOOGLE}
      style={{ flex: 1 }}
      initialRegion={framed ?? { ...destination, latitudeDelta: 0.08, longitudeDelta: 0.08 }}
      showsUserLocation={Boolean(currentLocation) && !fixedOrigin}
      showsMyLocationButton={false}
    >
      {origin ? <NativeMarker coordinate={origin} title={translate('maps.startingPoint')} pinColor={colors.textSecondary} /> : null}
      <NativeMarker coordinate={destination} title={label} pinColor={colors.primary} />
      {tracedPoints.length ? <NativePolyline
        coordinates={tracedPoints}
        strokeColor={colors.primary}
        strokeWidth={5}
      /> : null}
      {showStraightLine ? <NativePolyline
        coordinates={straightLine}
        strokeColor={colors.primary}
        strokeWidth={3}
        lineDashPattern={[10, 8]}
      /> : null}
    </NativeMap> : <View className="flex-1 items-center justify-center px-8">
      <Icon library="feather" name="map-pin" size={28} color={colors.textMuted} />
      <Text className="mt-3 text-center text-base font-bold" style={{ color: colors.text }}>{translate('maps.locationUnknown')}</Text>
      <Text className="mt-1 text-center text-sm" style={{ color: colors.textSecondary }}>
        {translate('maps.weCantShowDirectionsBecauseThisDestination')}
      </Text>
    </View>}

    <SafeAreaView className="absolute left-0 right-0 top-0" pointerEvents="box-none">
      <View className="flex-row items-center justify-between px-4 pt-3">
        <TouchableOpacity
          onPress={() => router.back()}
          className="h-11 w-11 items-center justify-center rounded-xl"
          style={{ backgroundColor: colors.card }}
          activeOpacity={0.8}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
        >
          <Icon library="feather" name="arrow-left" size={22} color={colors.text} />
        </TouchableOpacity>
        {route.isFetching ? <View className="flex-row items-center rounded-xl px-3 py-2" style={{ backgroundColor: colors.card }}>
          <ActivityIndicator size="small" color={colors.primary} />
          <Text className="ml-2 text-xs font-bold" style={{ color: colors.text }}>{translate('maps.calculatingRoute')}</Text>
        </View> : null}
      </View>

      {/* L'autorisation de localisation, dite en français et avec une issue. */}
      {!fixedOrigin && !currentLocation && !locationLoading ? <View
        className="mx-4 mt-3 rounded-xl border p-4"
        style={{ backgroundColor: colors.card, borderColor: colors.border }}
      >
        <Text className="text-base font-bold" style={{ color: colors.text }}>{translate('explore.mapScreen.locationUnavailable')}</Text>
        <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>
          {locationError ?? translate('maps.allowLocationAccessToGetDirectionsFrom')}
        </Text>
        <TouchableOpacity
          onPress={settingsRequired ? openSettings : () => void requestLocation()}
          className="mt-3 self-start rounded-xl px-4 py-2"
          style={{ backgroundColor: colors.primary }}
          activeOpacity={0.8}
          accessibilityRole="button"
        >
          <Text className="text-sm font-extrabold text-white">
            {settingsRequired ? translate('explore.lists.openSettings') : translate('maps.allowLocationAccess')}
          </Text>
        </TouchableOpacity>
      </View> : null}

      {fallback ? <View
        className="mx-4 mt-3 rounded-xl border p-4"
        style={{ backgroundColor: colors.card, borderColor: colors.border }}
      >
        <Text className="text-base font-bold" style={{ color: colors.text }}>{fallback.title}</Text>
        <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{fallback.message}</Text>
        {fallback.retryable ? <TouchableOpacity
          onPress={() => void route.refetch()}
          className="mt-3 self-start"
          activeOpacity={0.8}
          accessibilityRole="button"
        >
          <Text className="text-sm font-extrabold" style={{ color: colors.primary }}>{translate('common.retry')}</Text>
        </TouchableOpacity> : null}
      </View> : null}
    </SafeAreaView>

    {destination ? <TouchableOpacity
      onPress={() => void recenter()}
      className="absolute right-4 h-12 w-12 items-center justify-center rounded-xl"
      style={{ bottom: 208, backgroundColor: colors.card }}
      activeOpacity={0.8}
      accessibilityRole="button"
      accessibilityLabel={translate('maps.centerOnRoute')}
    >
      <Icon library="feather" name="crosshair" size={22} color={colors.primary} />
    </TouchableOpacity> : null}

    {destination ? <View
      className="absolute bottom-0 left-0 right-0 border-t p-4"
      style={{ backgroundColor: colors.card, borderColor: colors.border, borderTopLeftRadius: 12, borderTopRightRadius: 12 }}
    >
      <View className="flex-row items-start gap-2">
        <Icon library="feather" name="map-pin" size={18} color={colors.primary} />
        <Text className="flex-1 text-base font-bold" style={{ color: colors.text }} numberOfLines={2}>{label}</Text>
      </View>

      <View className="mt-3 flex-row items-center gap-6">
        <View>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('experiences.distance')}</Text>
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{distanceText}</Text>
        </View>
        <View>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>
            {tracedPoints.length ? translate('experiences.duration') : translate('maps.estimatedDuration')}
          </Text>
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{durationText}</Text>
        </View>
      </View>

      {!tracedPoints.length && !route.isPending ? <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
        {translate('maps.straightLineDistanceTheActualRouteWill')}
      </Text> : null}

      <View className="mt-4 flex-row gap-3">
        {TRAVEL_MODES.map((option) => {
          const active = option.key === mode;
          return <TouchableOpacity
            key={option.key}
            onPress={() => setMode(option.key)}
            className="min-h-12 flex-1 flex-row items-center justify-center rounded-xl border px-4 py-3"
            style={{
              backgroundColor: active ? colors.primary : colors.elevated,
              borderColor: active ? colors.primary : colors.border,
            }}
            activeOpacity={0.8}
            accessibilityRole="button"
            accessibilityState={{ selected: active }}
            accessibilityLabel={translate('maps.routeV0', { v0: String(option.label) })}
          >
            <Icon library="feather" name={option.icon} size={18} color={active ? '#FFFFFF' : colors.text} />
            <Text
              className="ml-2 text-sm font-extrabold"
              style={{ color: active ? '#FFFFFF' : colors.text }}
            >
              {option.label}
            </Text>
          </TouchableOpacity>;
        })}
      </View>
    </View> : null}
  </View>;
}

/** Une coordonnée de paramètre d'URL, ou null si elle n'est pas utilisable. */
function point(latitude?: string, longitude?: string): LatLng | null {
  const candidate = { latitude: Number(latitude), longitude: Number(longitude) };
  return isUsableCoordinate(candidate) ? candidate : null;
}
