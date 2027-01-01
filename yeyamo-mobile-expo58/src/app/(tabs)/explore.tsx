import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { ActivityIndicator, Alert, Animated, Modal, Pressable, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import { useIsFocused, useRouter } from 'expo-router';
import { useYeyamoTabBarHeight } from '@/components/navigation/useYeyamoTabBarHeight';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { MapPinPlus } from '@/components/explore/MapPinPlus';
import { Icon } from '@/components/ui/Icon';
import { CategoryCard } from '@/components/explore/CategoryCard';
import { TrendingPlaceCard } from '@/components/explore/TrendingPlaceCard';
import { DiscoveryTrendCard } from '@/components/explore/DiscoveryTrendCard';
import { CardMediaStrip } from '@/components/explore/CardMediaStrip';
import { useScrollState, VisibleArea } from '@/features/explore/VisibleArea';
import { useFabMasque, FAB_TRANSLATION, FAB_DUREE_MS } from '@/features/explore/fab-visibility';
import { ExploreQuickFilters } from '@/components/explore/ExploreQuickFilters';
import { useCategories, useRegions, useTrendingPlaces } from '@/features/explore/useExplore';
import type { Region } from '@/features/explore/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { mediaContentUrl, mediaThumbnailUrl } from '@/services/api/contracts';
import { isServiceUnavailable } from '@/services/api/errors';
import { useCountryStore } from '@/features/country/country.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { useCultureContents } from '@/features/culture/culture.hooks';
import { CultureContentCard } from '@/features/culture/components/CultureContentCard';
import { useArtworks } from '@/features/artworks/artworks.hooks';
import { ArtworkCard } from '@/features/artworks/components/ArtworkCard';
import { useArtisans } from '@/features/artisans/artisans.hooks';
import { ArtisanCard } from '@/features/artisans/components/ArtisanCard';
import { useDiscoveryTrending } from '@/features/discovery/discovery.hooks';
import type { DiscoveryItem, DiscoveryType } from '@/features/discovery/discovery.types';
import { discoveryHref } from '@/features/discovery/discovery.navigation';
import { recommendationAsDiscoveryItem } from '@/features/recommendations/recommendations.types';
import { useRecommendations } from '@/features/recommendations/recommendations.hooks';
import { useExplorerFeedback, useRemoveExplorerFeedback } from '@/features/interactions/generic-interactions.hooks';
import type { ExplorerFeedbackTarget, FeedbackType } from '@/features/interactions/generic-interactions.api';
import { useUpcomingEvents } from '@/features/events/useEvents';
import { usePublicOffers } from '@/features/offers/useOffers';
import type { Event } from '@/features/events/types';
import { eventAsDiscoveryItem } from '@/features/events/event-as-discovery';
import { useExploreLocationStore } from '@/features/explore/explore-location.store';
import { useAdventureAvailability } from '@/features/explore/adventure.availability';
import { useNearbyPlacesWidening, usePlacesInCity } from '@/features/places/usePlaces';
import { nearbyRadiusKm } from '@/features/places/distance';
import { categoryLabel, placeCoverFallback } from '@/features/places/place-cover';
import { useCountryProfile, useCountryCities } from '@/features/country/country.hooks';
import { useLocation } from '@/hooks/useLocation';
import type { Place } from '@/features/places/types';
import { hasAskedForLocation, nearbyScope, nearbyScopeLabel, rememberLocationAsked } from '@/features/explore/location-consent';
import { useT, useAppLanguage } from '@/features/language/useT';
import { formatDayBadge, formatMonthBadge } from '@/features/language/format';
import { areaName } from '@/features/country/area-name';

/** La largeur d'une carte de rail, en points : `w-56` de Tailwind. */
const RAIL_CARD_WIDTH = 224;

const HERO_FALLBACK_COLORS = ['#7F1D1D', '#EF4444', '#F59E0B'] as const;

/**
 * Les mesures du bouton flottant « + » d'Explorer (P1 f).
 *
 * <p>Elles sont nommées parce que DEUX endroits en dépendent : le bouton
 * lui-même, et la marge basse du défilement qui doit le dégager. Écrites deux
 * fois, elles finissaient par se désaccorder — c'est ce qui laissait le
 * « Voir tout » de « Pour vous » sous le bouton.</p>
 */
const FAB_SIZE = 56;
const FAB_BOTTOM_GAP = 12;

function recommendationFeedbackTarget(type: DiscoveryType): ExplorerFeedbackTarget | undefined {
  if (type === 'PLACE' || type === 'DESTINATION') return 'PLACE';
  if (type === 'EVENT') return 'EVENT';
  if (type === 'EXPERIENCE') return 'ACTIVITY';
  if (type === 'CONTENT') return 'POST';
  if (type === 'CULTURE' || type === 'LANGUAGE' || type === 'TRADITION') return 'CULTURE_CONTENT';
  return undefined;
}

export default function ExploreHomeScreen() {
  const t = useT();
  const language = useAppLanguage();
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const tabBarHeight = useYeyamoTabBarHeight();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const countryCode = useCountryStore((state) => state.selectedCountryCode ?? undefined);
  const preferredLanguageCode = useCountryStore((state) => state.preferredLanguageCode);

  const categoriesQuery = useCategories();
  const regionsQuery = useRegions();
  const categories = useMemo(() => categoriesQuery.data ?? [], [categoriesQuery.data]);
  const regions = useMemo(() => regionsQuery.data ?? [], [regionsQuery.data]);
  const selectedRegionId = useExploreLocationStore((state) => state.selectedRegionId);
  const [isCreateMenuOpen, setIsCreateMenuOpen] = useState(false);
  const [undoFeedback, setUndoFeedback] = useState<{ targetType: ExplorerFeedbackTarget; targetId: string } | null>(null);
  const feedbackMutation = useExplorerFeedback();
  const undoFeedbackMutation = useRemoveExplorerFeedback();

  const selectedRegion = useMemo(
    () => regions.find((region) => region.id === selectedRegionId),
    [regions, selectedRegionId],
  );
  const regionCode = selectedRegion?.code ?? (selectedRegion ? String(selectedRegion.id) : undefined);
  const trendingPlacesQuery = useTrendingPlaces({ regionCode });
  const trendingPlaces = useMemo(() => trendingPlacesQuery.data ?? [], [trendingPlacesQuery.data]);
  const selectedLocationLabel = selectedRegion?.name ?? t('explore.home.wholeCountry');

  const { data: culturePage } = useCultureContents({ countryCode, verified: true, size: 6 });
  const { data: artworksPage } = useArtworks({ countryCode, size: 6 });
  const { data: artisansPage } = useArtisans({ countryCode, verified: true, size: 6 });
  const { data: upcomingEvents = [] } = useUpcomingEvents();
  const trendCulture = useDiscoveryTrending({ type: 'CULTURE', countryCode, size: 6 });
  const trendArtworks = useDiscoveryTrending({ type: 'ARTWORK', countryCode, size: 6 });
  const trendArtisans = useDiscoveryTrending({ type: 'ARTISAN', countryCode, regionCode, size: 6 });
  const trendNearby = useDiscoveryTrending({ type: 'PLACE', countryCode, regionCode, size: 6 });
  /**
   * « Pres de vous », pour de vrai (T2-B 5.1).
   *
   * <p><strong>Le defaut corrige.</strong> Ce rail s'appelait « Pres de vous »
   * et son sous-titre disait « Les lieux a decouvrir dans votre pays » : il
   * lisait les lieux en vogue du PAYS, jamais la position. Le rayon
   * `local_radius_km` du profil, reglable de 1 a 500 km dans les preferences,
   * n'etait transmis a aucune requete.</p>
   *
   * <p>Trois sources, dans cet ordre, et le sous-titre dit toujours laquelle :
   * la position du telephone avec le rayon du profil ; a defaut la ville du
   * profil ; a defaut les lieux en vogue de la zone choisie. La position n'est
   * jamais demandee d'office — seul un geste sur « Utiliser ma position »
   * l'obtient.</p>
   */
  const { availability: adventureAvailability } = useAdventureAvailability();
  const location = useLocation();
  const countryProfile = useCountryProfile();
  const localRadiusKm = countryProfile.data?.localRadiusKm ?? null;
  const profileCityId = countryProfile.data?.cityId ?? null;
  const profileCities = useCountryCities(countryProfile.data?.countryCode ?? countryCode ?? null);
  const profileCityName = useMemo(
    () => (profileCities.data ?? []).find((city) => String(city.id) === String(profileCityId))?.name ?? null,
    [profileCities.data, profileCityId],
  );
  /*
   * H2 3.5. « Pres de vous » se charge SEUL, sans appui.
   *
   * <p>La permission etait demandee par un bandeau qu'il fallait toucher : une
   * personne qui ne le remarquait pas n'avait jamais de lieux proches, alors
   * qu'elle avait ouvert Explorer pour cela. Elle est desormais demandee a la
   * premiere ouverture, UNE SEULE FOIS -- `location-consent.ts` garde la trace
   * de la question posee, jamais de la reponse, qui appartient au systeme.</p>
   *
   * <p>Le bandeau reste pour qui a refuse : il devient discret et mene aux
   * reglages, comme avant. La liste, elle, se replie sur la region puis sur le
   * pays du profil.</p>
   */
  const askedForLocation = useRef(false);
  useEffect(() => {
    if (isDemo || askedForLocation.current) return;
    askedForLocation.current = true;
    void (async () => {
      if (await hasAskedForLocation()) return;
      await rememberLocationAsked();
      await location.requestLocation();
    })();
    // `location` change a chaque releve : la garde par reference suffit, et la
    // relire ici relancerait la demande en boucle.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isDemo]);

  /* F1.3 : position et mouvement de la liste, lus par les bandes media. */
  /*
   * Le focus est calcule ICI, une seule fois, avec le crochet d'expo-router --
   * celui de l'ecran. Les sections et les cartes le recoivent par le contexte de
   * defilement : aucune d'elles n'interroge la navigation.
   */
  const isFocused = useIsFocused();
  const scrollState = useScrollState(isFocused);
  const ScrollStateProvider = scrollState.Provider;

  /*
   * T2b.1 (b). La translation suit l'etat, et rien d'autre. `useNativeDriver`
   * est possible parce qu'on anime un `transform` : l'animation tourne hors du
   * fil JavaScript, donc elle ne saccade pas pendant le defilement.
   */
  const fabMasque = useFabMasque(scrollState.value.scrollY, scrollState.value.isScrolling);
  const fabTranslation = useRef(new Animated.Value(0)).current;
  useEffect(() => {
    const animation = Animated.timing(fabTranslation, {
      toValue: fabMasque ? Math.max(FAB_TRANSLATION, tabBarHeight + FAB_BOTTOM_GAP + FAB_SIZE) : 0,
      duration: FAB_DUREE_MS,
      useNativeDriver: true,
    });
    animation.start();
    return () => animation.stop();
  }, [fabMasque, fabTranslation, tabBarHeight]);

  const nearbyPlacesQuery = useNearbyPlacesWidening(location.location, localRadiusKm);
  const cityPlacesQuery = usePlacesInCity(location.location ? null : profileCityId);
  /**
   * Le rayon REELLEMENT utilise (P1 e).
   *
   * <p>Le sous-titre disait « Dans un rayon de 25 km » quel que soit le rayon
   * reellement interroge. Depuis l'elargissement automatique -- 25, puis 50, puis
   * 100 km -- il faut dire CELUI qui a rendu les lieux affiches, sinon la phrase
   * ment des que l'elargissement a joue.</p>
   */
  const effectiveRadiusKm = nearbyPlacesQuery.data?.radiusKm ?? nearbyRadiusKm(localRadiusKm);
  const nearbyPlaces: Place[] = useMemo(
    () => (location.location ? nearbyPlacesQuery.data?.places ?? [] : cityPlacesQuery.data ?? []),
    [cityPlacesQuery.data, location.location, nearbyPlacesQuery.data],
  );
  const nearbyCards = useMemo(
    () => nearbyPlaces.slice(0, 8).map((place) => ({
      id: place.id,
      name: place.name,
      /*
       * F1.4, preuve P3. C'etait `place.address`, qui donnait « Y » au lieu de
       * « Yaounde 1 ». Le detour par l'adresse compensait un `city: null` ecrit
       * en dur dans `basePlace` ; ce null est corrige, la ville est donc lue a
       * sa place. L'adresse reste le repli : un lieu d'avant la colonne
       * `city_name` n'a toujours rien d'autre.
       */
      city: place.city ?? place.address ?? '',
      region_id: '',
      category: place.category ?? '',
      distance_km: place.distance_km ?? null,
      image_url: place.cover_image_url,
      media_ids: place.media_ids ?? [],
      rating: place.rating,
    })),
    [nearbyPlaces],
  );
  /*
   * H2 3.5. Le repli : la position, puis la REGION, puis le PAYS.
   *
   * <p>Il n'y avait que la ville du profil. Un compte sans ville -- et la
   * colonne n'existe meme pas cote lieux -- n'avait donc aucun repli, et la
   * section restait vide sans rien dire.</p>
   */
  const scope = nearbyScope({
    hasPosition: Boolean(location.location),
    regionCode: selectedRegion ? regionCode : null,
    countryCode: countryProfile.data?.countryCode ?? countryCode ?? null,
  });
  const scopeLabel = nearbyScopeLabel(scope, effectiveRadiusKm);
  const nearbySubtitle = scope.kind === 'position'
    ? t('explore.home.withinRadius', { km: effectiveRadiusKm })
    // La ville reste le libelle le plus precis quand le profil en a une.
    : profileCityName
      ? t('explore.home.placesInCity', { city: profileCityName })
      : selectedRegion
        ? t('explore.home.placesInRegion', { region: areaName(selectedRegion, language) })
        // Le repli nomme : la region, puis le pays, puis rien de precis.
        : scopeLabel ?? t('explore.home.placesToDiscover');
  const trendEvents = useDiscoveryTrending({ type: 'EVENT', countryCode, regionCode, size: 6 });
  const recommendations = useRecommendations({ languageCodes: preferredLanguageCode ? [preferredLanguageCode] : [], size: 6 });
  /**
   * Les offres publiées, lues chez booking-service (T2-B 3.1).
   *
   * <p>`GET /offers` rend les offres `PUBLISHED` qui ont encore un créneau
   * futur ouvert et non complet. Une offre expirée ou épuisée en sort donc
   * d'elle-même, sans filtre côté application.</p>
   */
  const offersQuery = usePublicOffers(null);
  const offers = useMemo(
    () => (offersQuery.data?.pages ?? []).flatMap((page) => page.content).slice(0, 6),
    [offersQuery.data?.pages],
  );

  const recommendationItems = useMemo(
    () => (recommendations.data?.items ?? []).map(recommendationAsDiscoveryItem),
    [recommendations.data?.items],
  );
  /**
   * PROVISOIRE (T2-B 5.2) — « Pour vous » quand recommendation-service est absent.
   *
   * <p><strong>Le constat.</strong> Le conteneur recommendation-service n'a
   * jamais ete cree en production ; son profil Docker est `advanced` et les
   * deploiements se font service par service. `GET /recommendations` repond donc
   * 503, que `recommendations.api.ts` absorbe en page vide : le rail restait
   * vide, sans erreur et sans explication.</p>
   *
   * <p><strong>Le repli.</strong> Tant que le service n'a pas repondu
   * (`degraded`), le rail est alimente par l'index de decouverte deja charge
   * pour les autres rails — lieux, culture, oeuvres, artisans — et le
   * sous-titre dit la verite : ce sont les decouvertes du moment, pas des
   * recommandations personnelles. Aucune donnee n'est inventee : chaque carte
   * vient d'un document indexe.</p>
   *
   * <p>A RETIRER des que recommendation-service tourne : `degraded` sera
   * toujours faux et ce bloc deviendra du code mort. Voir le bloc
   * « Demarrer recommendation-service » du rapport T2-B.</p>
   */
  const recommendationsDegraded = recommendations.data?.degraded === true;
  /**
   * Le repli de « Pour vous » : des LIEUX et des ÉVÉNEMENTS d'abord (P1 d).
   *
   * <p><strong>Ce qui manquait.</strong> Le repli ne lisait que l'index de
   * découverte — lieux, culture, œuvres, artisans. Or cet index ne contient
   * AUCUN document `EVENT` (voir `openQuickFilter` plus bas), et ses documents
   * PLACE étaient eux-mêmes invisibles tant que `country_code` restait vide
   * (P1 a). « Pour vous » était donc vide alors que le pays comptait sept lieux
   * publiés et des événements à venir.</p>
   *
   * <p>Les événements viennent de `GET /events/upcoming`, la seule source qui en
   * porte, traduits en découvertes par `eventAsDiscoveryItem`. L'ordre dit la
   * priorité : les lieux, puis les événements, puis la culture — et le rail n'est
   * vide que si le pays n'a vraiment rien de publié.</p>
   */
  const upcomingEventItems = useMemo(
    () => upcomingEvents.slice(0, 4).map(eventAsDiscoveryItem),
    [upcomingEvents],
  );
  const forYouFallbackItems = useMemo(
    () => [
      ...(trendNearby.data?.items ?? []),
      ...upcomingEventItems,
      ...(trendCulture.data?.items ?? []),
      ...(trendArtworks.data?.items ?? []),
      ...(trendArtisans.data?.items ?? []),
    ].slice(0, 8),
    [trendArtisans.data?.items, trendArtworks.data?.items, trendCulture.data?.items, trendNearby.data?.items,
      upcomingEventItems],
  );
  const forYouItems = recommendationItems.length > 0 ? recommendationItems : forYouFallbackItems;
  const forYouSubtitle = recommendationItems.length > 0
    ? t('explore.home.basedOnPreferences')
    : recommendationsDegraded
      // Le service n'a pas repondu : on le dit sans jargon, et le rail reste plein.
      ? t('explore.home.trendingWhileWaiting')
      // Le service a repondu, mais n'a encore rien a proposer a ce compte.
      : t('explore.home.trendingNow');
  const cultureAndCreatorItems = useMemo(
    () => [
      ...(trendCulture.data?.items ?? []),
      ...(trendArtworks.data?.items ?? []),
      ...(trendArtisans.data?.items ?? []),
    ].slice(0, 8),
    [trendArtisans.data?.items, trendArtworks.data?.items, trendCulture.data?.items],
  );
  const filteredTrendingPlaces = useMemo(
    () => trendingPlaces.filter((place) => (regionCode ? String(place.region_id) === String(regionCode) : true)),
    [regionCode, trendingPlaces],
  );
  /**
   * « Près de vous » : la position, puis la RÉGION, puis le PAYS (P1 e).
   *
   * <p><strong>Ce qui manquait.</strong> Le repli s'arrêtait à
   * `filteredTrendingPlaces` : quand une région était choisie et qu'elle n'avait
   * aucun lieu indexé, la section affichait « aucun contenu » alors que le pays
   * en comptait. Le pays est le dernier recours, et il ne doit jamais être
   * sauté — la consigne est explicite : la section n'est jamais vide quand le
   * pays a des lieux.</p>
   *
   * <p>Les trois niveaux produisent la même carte ; seul le sous-titre dit
   * lequel a servi.</p>
   */
  const nearbyFallbackCards = useMemo(() => {
    if (nearbyCards.length > 0) return nearbyCards;
    if (filteredTrendingPlaces.length > 0) return filteredTrendingPlaces.slice(0, 8);
    return trendingPlaces.slice(0, 8);
  }, [filteredTrendingPlaces, nearbyCards, trendingPlaces]);
  const openPlacesForRegion = (category?: string) => {
    router.push({
      pathname: '/(explore)/places',
      params: {
        ...(selectedRegion ? { regionId: String(selectedRegion.id), regionCode, region: areaName(selectedRegion, language) } : {}),
        ...(category ? { category } : {}),
      },
    });
  };

  /**
   * Ouvre la liste des lieux d'une catégorie (T2-B 3.1 et 4.2).
   *
   * <p><strong>Le défaut corrigé.</strong> Cette fonction aiguillait sur huit
   * identifiants — `events`, `experiences`, `offers`, `culture`, `languages`,
   * `artworks`, `artisans`, `challenges` — alors que la grille qui l'appelle est
   * construite UNIQUEMENT à partir de `GET /categories`, c'est-à-dire des
   * catégories de LIEUX de place-service : `hotel`, `restaurant`, `culture`,
   * `loisir`, `commerce`, `nature`. Sept de ces huit branches étaient donc du
   * code mort, et la huitième était un piège : `culture` est un slug de
   * catégorie de lieu, donc appuyer sur la catégorie « Culture » ouvrait le
   * module culturel au lieu de la liste des lieux culturels.</p>
   *
   * <p>C'est aussi l'explication de B4 : « Offres » n'existait pas dans la
   * grille, donc aucun chemin d'Explorer ne menait aux offres. Elles ont
   * désormais leur propre rail, alimenté par `GET /offers`.</p>
   */
  const openCategory = (id: string) => openPlacesForRegion(id);

  const openDiscovery = (item: DiscoveryItem) => {
    const href = discoveryHref(item);
    if (href) return router.push(href);
    Alert.alert(t('explore.lists.contentUnavailableTitle'), t('explore.home.noDetailScreen'));
  };
  const applyRecommendationFeedback = (item: DiscoveryItem, feedbackType: FeedbackType) => {
    const targetType = recommendationFeedbackTarget(item.type);
    if (!targetType || feedbackMutation.isPending) return;
    const targetId = item.interactionTargetId ?? (item.sourceId.split(':').slice(1).join(':') || item.id);
    feedbackMutation.mutate({ targetType, targetId, feedbackType }, {
      onSuccess: () => {
        if (feedbackType === 'NOT_INTERESTED') setUndoFeedback({ targetType, targetId });
      },
    });
  };

  /**
   * Ouvre le filtre rapide choisi (T2-B 4.1).
   *
   * <p><strong>Le défaut corrigé.</strong> Tous les filtres menaient à la
   * recherche, qui interroge l'index de découverte. Or cet index ne contient
   * AUCUN document `EVENT` — `DiscoveryEventConsumer` ne consomme que
   * `catalog.events`, `content.events` et `interaction.events`. Le filtre
   * « Événements » rendait donc toujours « aucun événement », pendant que le rail
   * « Événements à venir », qui lit event-service en direct, en affichait. C'est
   * exactement l'asymétrie mesurée.</p>
   *
   * <p>Le filtre « Événements » va désormais à l'écran qui lit event-service :
   * une seule source, un seul critère — publié, public, non terminé, du pays du
   * compte. Les autres types restent sur la recherche, dont l'index les
   * contient.</p>
   */
  const openQuickFilter = ({ type, nearby }: { type?: DiscoveryType; nearby: boolean }) => {
    if (!nearby && type === 'EVENT') {
      router.push({
        pathname: '/(explore)/events',
        params: selectedRegion ? { region: areaName(selectedRegion, language), regionCode } : {},
      });
      return;
    }
    router.push({
      pathname: '/(explore)/search',
      params: nearby ? { nearby: '1', regionCode } : type ? { type } : {},
    });
  };

  const demoCreatorCards: ReactNode[] = isDemo ? [
    ...(culturePage?.content ?? []).slice(0, 3).map((content) => (
      <CultureContentCard key={`culture-${content.id}`} content={content} onPress={() => router.push(`/(explore)/culture/${content.id}`)} />
    )),
    ...(artworksPage?.content ?? []).slice(0, 2).map((artwork) => (
      <ArtworkCard key={`artwork-${artwork.assetId}`} artwork={artwork} onPress={() => router.push(`/(explore)/artworks/${artwork.assetId}`)} />
    )),
    ...(artisansPage?.content ?? []).slice(0, 2).map((artisan) => (
      <ArtisanCard key={`artisan-${artisan.partnerId}`} artisan={artisan} onPress={() => router.push(`/(explore)/artisans/${artisan.partnerId}`)} />
    )),
  ] : [];

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <View style={{ paddingTop: insets.top }} className="border-b px-4 pb-3 pt-2" >
        <View className="flex-row items-center justify-between">
          <View>
            <Text className="text-2xl font-black" style={{ color: colors.text }}>{t('explore.home.title')}</Text>
            <TouchableOpacity
              onPress={() => router.push('/(explore)/preferences')}
              className="mt-1 flex-row items-center"
              activeOpacity={0.75}
              accessibilityRole="button"
              accessibilityLabel={t('explore.home.changeArea', { area: selectedLocationLabel })}
            >
              <Icon name="location" size={15} color={colors.primary} />
              <Text className="ml-1 text-xs font-bold" style={{ color: colors.textSecondary }}>{selectedLocationLabel}</Text>
              <Icon name="chevron-down" size={13} color={colors.textMuted} />
            </TouchableOpacity>
          </View>

          <TouchableOpacity
            onPress={() => router.push('/(explore)/map')}
            className="h-11 w-11 items-center justify-center rounded-full border"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
            activeOpacity={0.78}
            accessibilityRole="button"
            accessibilityLabel={t('explore.home.openMap')}
          >
            <Icon name="map-outline" size={22} color={colors.text} />
          </TouchableOpacity>
        </View>
      </View>

      {/*
        P1 f. Rien ne reste sous la barre, ni sous le bouton « + ».

        <p>La marge basse valait `tabBarHeight + 28`. `tabBarHeight` vient de
        `tabBarMetrics` et porte déjà la hauteur de la pastille, la zone de
        sécurité et la respiration — ce n'était donc pas la barre qui coupait le
        dernier élément, mais le BOUTON FLOTTANT : il est ancré à
        `tabBarHeight + 12` et mesure 56, donc il recouvre tout ce qui s'arrête
        avant `tabBarHeight + 68`. C'est ce qui masquait le « Voir tout » de
        « Pour vous » sur la capture.</p>

        <p>La marge réserve maintenant cette hauteur-là : `FAB_BOTTOM_GAP`
        (12) + `FAB_SIZE` (56) + une respiration de 16. Les trois nombres sont
        nommés, et le bouton est posé avec les mêmes — déplacer le bouton
        déplace la marge, sans qu'on puisse les désaccorder.</p>
      */}
      {/*
        F1.3. Le defilement automatique des cartes n'est permis que pour une
        section REELLEMENT a l'ecran, et il s'arrete pendant que la liste bouge.
        Les deux informations sont mesurees ici, sur le seul ScrollView vertical
        de l'ecran, et mises a disposition par contexte -- voir `VisibleArea` pour
        la raison de ne pas les faire descendre de prop en prop.
      */}
      <ScrollStateProvider value={scrollState.value}>
      <ScrollView
        showsVerticalScrollIndicator={false}
        contentContainerStyle={{ paddingBottom: tabBarHeight + FAB_BOTTOM_GAP + FAB_SIZE + 16 }}
        {...scrollState.handlers}
      >
        <View className="mt-4 flex-row px-4">
          <TouchableOpacity
            onPress={() => router.push('/(explore)/search')}
            className="h-12 flex-1 flex-row items-center rounded-2xl border px-4"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
            activeOpacity={0.78}
            accessibilityRole="search"
            accessibilityLabel={t('explore.home.searchInExplore')}
          >
            <Icon name="search" size={20} color={colors.textSecondary} />
            <Text className="ml-3 flex-1 text-sm" style={{ color: colors.textSecondary }} numberOfLines={1}>{t('explore.home.searchHint')}</Text>
          </TouchableOpacity>
          <TouchableOpacity
            onPress={() => router.push({ pathname: '/(explore)/search', params: { filters: '1' } })}
            className="ml-2 h-12 w-12 items-center justify-center rounded-2xl border"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
            activeOpacity={0.78}
            accessibilityRole="button"
            accessibilityLabel={t('explore.home.openFilters')}
          >
            <Icon name="options-outline" size={21} color={colors.text} />
          </TouchableOpacity>
        </View>

        <View className="mt-3">
          <ExploreQuickFilters
            nearby={false}
            activeFilterCount={0}
            onSelect={openQuickFilter}
            onOpenAdvanced={() => router.push({ pathname: '/(explore)/search', params: { filters: '1' } })}
          />
        </View>

        {selectedRegion ? <FeaturedRegionCard region={selectedRegion} onPress={() => openPlacesForRegion()} /> : null}

        <SectionHeading title={t('explore.home.categories')} action={t('common.seeAll')} onPress={() => router.push('/(explore)/search')} />
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 4 }}>
          {categoriesQuery.isLoading ? <View className="h-20 w-20 items-center justify-center"><ActivityIndicator color={colors.primary} /></View> : null}
          {categoriesQuery.isError ? (
            isServiceUnavailable(categoriesQuery.error)
              ? <View className="mr-3 w-40 rounded-2xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Text className="text-xs font-bold" style={{ color: colors.textSecondary }}>{t('explore.home.sectionUnavailable')}</Text></View>
              : <RetryRailItem label={t('explore.home.categoriesUnavailable')} onPress={() => void categoriesQuery.refetch()} />
          ) : null}
          {!categoriesQuery.isLoading && !categoriesQuery.isError && categories.length === 0 ? <EmptyRailItem label={t('explore.home.noCategory')} /> : null}
          {categories.slice(0, 7).map((category) => (
            <View key={category.id} className="mr-2 w-20">
              <CategoryCard category={category} onPress={() => openCategory(category.id)} />
            </View>
          ))}
        </ScrollView>

        {/* T2-B 3, non-régression. La liste des expériences n'avait plus aucune
            entrée : son seul accès était la branche `if (id === 'experiences')`
            de `openCategory`, qui ne pouvait jamais s'exécuter. Elle retrouve un
            accès explicite, à côté des offres — ce sont deux choses à réserver,
            et non des catégories de lieux. */}
        <View className="mt-5 px-4">
          <TouchableOpacity
            onPress={() => router.push({ pathname: '/(explore)/experiences', params: selectedRegion ? { region: areaName(selectedRegion, language), regionCode } : {} })}
            className="flex-row items-center justify-between p-3"
            style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
            accessibilityRole="button"
            accessibilityLabel={t('explore.home.seeExperiences')}
          >
            <View className="flex-1">
              <Text className="text-sm font-bold" style={{ color: colors.text }}>{t('explore.home.experiences')}</Text>
              <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{t('explore.home.guidedActivities')}</Text>
            </View>
            <Icon library="ionicons" name="chevron-forward" size={18} color={colors.textMuted} />
          </TouchableOpacity>
        </View>

        {/* T2-B 3.1. Les offres ont enfin une entrée dans Explorer.
            Elles n'en avaient AUCUNE : la grille des catégories ne contient que
            les catégories de lieux, et la branche `offers` de `openCategory`
            était du code mort. L'offre publiée de Daryl existait bien, avec ses
            quatre créneaux à venir — rien ne menait jusqu'à elle. */}
        <View className="mt-7 px-4">
          <View className="mb-3 flex-row items-end justify-between">
            <View className="flex-1">
              <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{t('explore.home.offers')}</Text>
              <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{t('explore.home.bookableTables')}</Text>
            </View>
            <TouchableOpacity onPress={() => router.push('/(offers)')} accessibilityRole="button" accessibilityLabel={t('explore.home.seeAllOffers')}>
              <Text className="text-xs font-semibold" style={{ color: colors.primary }}>{t('common.seeAll')}</Text>
            </TouchableOpacity>
          </View>
          {offersQuery.isLoading ? (
            <ActivityIndicator color={colors.primary} />
          ) : offersQuery.isError ? (
            isServiceUnavailable(offersQuery.error)
              ? <Text className="text-xs" style={{ color: colors.textSecondary }}>{t('explore.home.sectionUnavailable')}</Text>
              : <RetryRailItem label={t('offers.listUnavailable')} onPress={() => void offersQuery.refetch()} />
          ) : offers.length === 0 ? (
            <EmptyRailItem label={t('explore.home.noOffer')} />
          ) : (
            <ScrollView horizontal showsHorizontalScrollIndicator={false}>
              {offers.map((offer) => (
                <TouchableOpacity
                  key={offer.id}
                  onPress={() => router.push(`/(offers)/${offer.id}` as never)}
                  className="mr-3 w-56 overflow-hidden rounded-2xl border"
                  style={{ borderColor: colors.border, backgroundColor: colors.card }}
                  accessibilityRole="button"
                  accessibilityLabel={t('explore.home.openOffer', { title: offer.title })}
                >
                  {offer.coverMediaId ? (
                    <Image source={{ uri: mediaThumbnailUrl(offer.coverMediaId) }} style={{ width: '100%', height: 96 }} contentFit="cover" />
                  ) : null}
                  <View className="p-3">
                    <Text numberOfLines={1} className="text-sm font-bold" style={{ color: colors.text }}>{offer.title}</Text>
                    <Text numberOfLines={1} className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                      {offer.locationName ?? t('explore.home.placeToConfirm')}
                    </Text>
                  </View>
                </TouchableOpacity>
              ))}
            </ScrollView>
          )}
        </View>

        <View className="mt-7">
          <TrendRail
            title={t('explore.home.forYou')}
            subtitle={forYouSubtitle}
            items={forYouItems}
            isDemo={isDemo}
            isLoading={recommendations.isLoading}
            // PROVISOIRE (T2-B 5.2) : un service de recommandation absent n'est
            // pas une erreur pour la personne — le repli decouverte prend le
            // relais. Seule une panne des DEUX sources s'affiche en erreur.
            isError={recommendations.isError && trendNearby.isError}
            error={recommendations.error ?? trendNearby.error}
            onRetry={() => { void recommendations.refetch(); void trendNearby.refetch(); }}
            onViewAll={() => router.push('/(explore)/search')}
            onPress={openDiscovery}
            onFeedback={applyRecommendationFeedback}
            feedbackDisabled={feedbackMutation.isPending}
          />

          {/*
            P1 c. Les LIEUX ont enfin leur section, juste sous « Pour vous ».

            <p>Explorer n'avait aucune entrée dédiée aux lieux : ils
            n'apparaissaient que dans « Près de vous », qui dépend de la position,
            et dans la grille des catégories, qui mène à une liste filtrée. Un
            visiteur sans position et sans catégorie en tête ne voyait donc jamais
            un seul lieu.</p>

            <p>Les cartes sont celles des offres, au pixel près : couverture en
            haut, nom, puis catégorie et localité. Un lieu sans photo reçoit le
            repli PLAT de sa catégorie — jamais un cadre vide, jamais une image
            téléchargée.</p>
          */}
          <View className="mb-8 px-4">
            <View className="mb-3 flex-row items-end justify-between">
              <View className="flex-1 pr-3">
                <Text className="text-lg font-black" style={{ color: colors.text }}>{t('explore.lists.placesTitle')}</Text>
                <Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }}>
                  {selectedRegion ? t('explore.home.discoverInRegion', { region: areaName(selectedRegion, language) }) : t('explore.home.discoverInCountry')}
                </Text>
              </View>
              <TouchableOpacity
                onPress={() => router.push({ pathname: '/(explore)/search', params: { type: 'PLACE' } })}
                className="min-h-11 justify-center"
                activeOpacity={0.7}
                accessibilityRole="button"
                accessibilityLabel={t('explore.home.seeAllPlaces')}
              >
                <Text className="text-xs font-extrabold" style={{ color: colors.primary }}>{t('common.seeAll')}</Text>
              </TouchableOpacity>
            </View>
            {trendingPlacesQuery.isLoading ? (
              <ActivityIndicator color={colors.primary} />
            ) : trendingPlacesQuery.isError ? (
              isServiceUnavailable(trendingPlacesQuery.error)
                ? <Text className="text-xs" style={{ color: colors.textSecondary }}>{t('explore.home.sectionUnavailable')}</Text>
                : <RetryRailItem label={t('explore.placesUnavailable')} onPress={() => void trendingPlacesQuery.refetch()} />
            ) : filteredTrendingPlaces.length === 0 ? (
              <EmptyRailItem label={t('explore.home.noPlace')} />
            ) : (
              /* F1.3 : les couvertures de ce rail ne defilent que s'il est a l'ecran. */
              <VisibleArea><ScrollView horizontal showsHorizontalScrollIndicator={false}>
                {filteredTrendingPlaces.slice(0, 8).map((place) => (
                  <PlaceRailCard
                    key={place.id}
                    place={place}
                    onPress={() => router.push(`/(places)/${place.id}`)}
                  />
                ))}
              </ScrollView></VisibleArea>
            )}
          </View>

          <TrendRail
            title={t('explore.home.nearYou')}
            subtitle={nearbySubtitle}
            /*
             * P1 e. Une SEULE forme de carte, et un repli explicite.
             *
             * <p>Ce rail passait ses vraies cartes en enfants ET un repli
             * `items` venu de l'index : avec la condition corrigée de
             * `showChildren`, deux sources concurrentes pour la même liste ne
             * feraient que rendre le résultat imprévisible. Les trois niveaux de
             * repli — position, région, pays — produisent désormais tous une
             * `TrendingPlaceCard`, donc une carte identique, avec sa distance
             * quand elle existe.</p>
             */
            items={undefined}
            isDemo={isDemo}
            isLoading={nearbyPlacesQuery.isLoading || cityPlacesQuery.isLoading || location.isLoading}
            isError={(nearbyPlacesQuery.isError || cityPlacesQuery.isError) && trendNearby.isError}
            error={nearbyPlacesQuery.error ?? cityPlacesQuery.error ?? trendNearby.error}
            onRetry={() => { void nearbyPlacesQuery.refetch(); void cityPlacesQuery.refetch(); void trendNearby.refetch(); }}
            onViewAll={() => openPlacesForRegion()}
            onPress={openDiscovery}
            actionLabel={t('explore.home.seeOnMap')}
          >
            {nearbyFallbackCards.map((place) => (
              <TrendingPlaceCard key={place.id} place={place} onPress={() => router.push(`/(places)/${place.id}`)} />
            ))}
          </TrendRail>

          {/*
            T2-B 5.1. La position n'est jamais demandee d'office : tant qu'elle
            n'est pas accordee, le rail ci-dessus dit d'ou viennent ses lieux et
            cette ligne propose, elle, d'utiliser la position. Un refus
            definitif n'offre plus « Reessayer », qui ne ferait rien, mais les
            reglages systeme.
          */}
          {!isDemo && !location.location ? (
            <TouchableOpacity
              onPress={() => (location.settingsRequired ? location.openSettings() : void location.requestLocation())}
              className="mx-4 -mt-2 mb-2 flex-row items-center rounded-xl border px-4 py-3"
              style={{ borderColor: colors.border, backgroundColor: colors.card }}
              activeOpacity={0.8}
              accessibilityRole="button"
              accessibilityLabel={location.settingsRequired ? t('explore.home.openLocationSettings') : t('explore.home.useMyPosition')}
            >
              <Icon library="ionicons" name="location-outline" size={18} color={colors.primary} />
              <Text className="ml-3 flex-1 text-xs" style={{ color: colors.textSecondary }}>
                {location.error ?? t('explore.home.useMyPositionHint')}
              </Text>
              <Text className="text-xs font-bold" style={{ color: colors.primary }}>
                {location.settingsRequired ? t('explore.home.settings') : t('create.useMyLocation')}
              </Text>
            </TouchableOpacity>
          ) : null}

          <EventRail
            events={upcomingEvents.slice(0, 8)}
            fallbackItems={trendEvents.data?.items ?? []}
            isDemo={isDemo}
            onViewAll={() => router.push({ pathname: '/(explore)/events', params: selectedRegion ? { region: areaName(selectedRegion, language), regionCode } : {} })}
            onOpenDiscovery={openDiscovery}
            onOpenEvent={(event) => router.push(`/(events)/${event.id}`)}
          />

          <TrendRail
            title={t('explore.home.cultureAndCreators')}
            subtitle={t('explore.home.cultureSubtitle')}
            items={cultureAndCreatorItems}
            isDemo={isDemo}
            isLoading={trendCulture.isLoading || trendArtworks.isLoading || trendArtisans.isLoading}
            isError={trendCulture.isError && trendArtworks.isError && trendArtisans.isError}
            error={trendCulture.error ?? trendArtworks.error ?? trendArtisans.error}
            onRetry={() => { void trendCulture.refetch(); void trendArtworks.refetch(); void trendArtisans.refetch(); }}
            onViewAll={() => router.push('/(explore)/culture')}
            onPress={openDiscovery}
          >
            {demoCreatorCards}
          </TrendRail>
        </View>
      </ScrollView>
      </ScrollStateProvider>

      {/*
        * T2b.1 (b). Le bouton S'EFFACE en descendant et REVIENT en remontant ou
        * à l'arrêt, par une translation courte. Pas de fondu, pas d'ombre
        * nouvelle : la règle du design plat vaut aussi pour une animation. La
        * décision vient de `faudraitMasquer`, une fonction pure que le harnais
        * conduit avec une suite de positions.
        */}
      <Animated.View
        accessibilityElementsHidden={fabMasque}
        importantForAccessibility={fabMasque ? 'no-hide-descendants' : 'auto'}
        pointerEvents={fabMasque ? 'none' : 'auto'}
        className="absolute right-5"
        style={{
          bottom: tabBarHeight + FAB_BOTTOM_GAP,
          transform: [{ translateY: fabTranslation }],
        }}
      >
      <TouchableOpacity
        onPress={() => setIsCreateMenuOpen(true)}
        activeOpacity={0.85}
        className="items-center justify-center rounded-full"
        /*
         * P1 f. Le bouton RESTE, et ce n'est pas un doublon du « + » de la barre.
         *
         * <p>Le « + » de la barre va à `/(create)/choice` ou `/(partner)/choice` :
         * publication, événement, offre. Celui-ci ouvre les deux actions PROPRES à
         * Explorer — « Créer une nouvelle aventure » et « Créer un lieu » — qui
         * n'existent nulle part ailleurs dans l'application. Le supprimer
         * supprimerait le seul accès à la suggestion de lieu d'un explorateur.</p>
         *
         * <p>Ses mesures sont celles que la marge basse du défilement réserve :
         * les deux lisent `FAB_SIZE` et `FAB_BOTTOM_GAP`, donc rien ne peut plus
         * s'arrêter dessous.</p>
         */
        style={{
          height: FAB_SIZE,
          width: FAB_SIZE,
          backgroundColor: '#DC2626',
          shadowColor: '#DC2626',
          shadowOpacity: 0.35,
          shadowRadius: 10,
          elevation: 8,
        }}
        accessibilityRole="button"
        accessibilityLabel={t('explore.home.createInExplore')}
      >
        <MapPinPlus size={28} color="#FFFFFF" />
      </TouchableOpacity>
      </Animated.View>

      <ExploreCreateMenu
        visible={isCreateMenuOpen}
        bottomInset={insets.bottom}
        onClose={() => setIsCreateMenuOpen(false)}
        onCreateAdventure={() => {
          setIsCreateMenuOpen(false);
          router.push('/(explore)/adventure');
        }}
        onSuggestPlace={() => {
          setIsCreateMenuOpen(false);
          router.push('/(create)/suggest-place-step1');
        }}
        adventureAvailable={adventureAvailability !== 'absent'}
      />
      {undoFeedback ? <View className="absolute bottom-5 left-4 right-20 flex-row items-center rounded-2xl border p-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="flex-1 text-xs" style={{ color: colors.text }}>{t('explore.home.suggestionHidden')}</Text><TouchableOpacity disabled={undoFeedbackMutation.isPending} onPress={() => void undoFeedbackMutation.mutateAsync(undoFeedback).then(() => setUndoFeedback(null)).catch(() => Alert.alert(t('explore.home.undoFailedTitle'), t('explore.home.undoFailed')))} accessibilityRole="button" accessibilityLabel={t('explore.home.undoHiding')}><Text className="text-xs font-extrabold" style={{ color: undoFeedbackMutation.isPending ? colors.textMuted : colors.primary }}>{t('common.cancel')}</Text></TouchableOpacity></View> : null}

    </View>
  );
}

function ExploreCreateMenu({
  visible,
  bottomInset,
  onClose,
  onCreateAdventure,
  onSuggestPlace,
  adventureAvailable,
}: {
  visible: boolean;
  bottomInset: number;
  onClose: () => void;
  onCreateAdventure: () => void;
  onSuggestPlace: () => void;
  /** Faux quand recommendation-service ne repond pas : l'entree disparait (T2-B 5.2). */
  adventureAvailable: boolean;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <Modal visible={visible} transparent animationType="slide" onRequestClose={onClose} statusBarTranslucent>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0" style={{ backgroundColor: colors.overlay }} onPress={onClose} accessibilityLabel={t('explore.home.closeActions')} />
        <View className="rounded-t-[30px] border-t px-4 pt-3" style={{ backgroundColor: colors.card, borderColor: colors.border, paddingBottom: bottomInset + 20 }}>
          <View className="mb-4 h-1 w-10 self-center rounded-full" style={{ backgroundColor: colors.textMuted }} />
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('explore.home.createInExplore')}</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{adventureAvailable ? t('explore.home.actionsHint') : t('explore.home.actionsHintPlaceOnly')}</Text>
          {/*
            T2-B 5.2. Tant que recommendation-service ne repond pas, cette
            entree menait a un ecran qui echouait : elle disparait au lieu de
            promettre ce qui n'existe pas. Elle revient d'elle-meme des que le
            service repond, sans changement de code.
          */}
          {adventureAvailable ? <CreateMenuAction icon="compass-outline" title={t('explore.home.createAdventure')} description={t('explore.home.createAdventureHint')} onPress={onCreateAdventure} /> : null}
          <CreateMenuAction icon="location-outline" title={t('explore.home.createPlace')} description={t('explore.home.createPlaceHint')} onPress={onSuggestPlace} />
        </View>
      </View>
    </Modal>
  );
}

function CreateMenuAction({ icon, title, description, onPress }: { icon: string; title: string; description: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity onPress={onPress} activeOpacity={0.78} className="mt-4 min-h-20 flex-row items-center rounded-2xl border p-4" style={{ backgroundColor: colors.surface, borderColor: colors.border }} accessibilityRole="button">
      <View className="h-11 w-11 items-center justify-center rounded-2xl" style={{ backgroundColor: '#DC262618' }}><Icon name={icon as never} size={22} color="#DC2626" /></View>
      <View className="ml-3 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{title}</Text><Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }}>{description}</Text></View>
      <Icon name="chevron-forward" size={20} color={colors.textMuted} />
    </TouchableOpacity>
  );
}

function FeaturedRegionCard({ region, onPress }: { region: Region; onPress: () => void }) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const hasImage = Boolean(region.cover_image_url);

  return (
    <TouchableOpacity
      onPress={onPress}
      activeOpacity={0.9}
      className="mx-4 mb-7 mt-1 h-56 overflow-hidden rounded-3xl"
      style={{ backgroundColor: colors.elevated }}
      accessibilityRole="button"
      accessibilityLabel={t('explore.home.discoverRegionNamed', { region: areaName(region, language) })}
    >
      {hasImage ? (
        <Image source={{ uri: region.cover_image_url }} style={{ position: 'absolute', inset: 0 }} contentFit="cover" transition={180} />
      ) : (
        <LinearGradient colors={HERO_FALLBACK_COLORS} style={{ position: 'absolute', inset: 0 }} />
      )}
      <LinearGradient colors={['rgba(6, 12, 24, 0.05)', 'rgba(6, 12, 24, 0.88)']} style={{ position: 'absolute', inset: 0 }} />
      <View className="flex-1 justify-between p-5">
        <View className="self-start rounded-full bg-black/35 px-3 py-1.5">
          <Text className="text-[11px] font-extrabold uppercase tracking-wider text-white">{t('explore.home.featured')}</Text>
        </View>
        <View>
          <Text className="text-2xl font-black text-white">{t('explore.visitRegion', { region: region.name })}</Text>
          <Text className="mt-1 text-sm leading-5 text-white/85" numberOfLines={2}>
            {region.description || t('explore.home.regionSubtitle')}
          </Text>
          <View className="mt-4 flex-row items-center self-start rounded-full bg-white px-4 py-2.5">
            <Text className="text-xs font-extrabold text-[#162033]">{t('explore.home.discover')}</Text>
            <Icon name="arrow-forward" size={15} color="#162033" />
          </View>
        </View>
      </View>
    </TouchableOpacity>
  );
}

/**
 * La carte d'un lieu dans la section « Lieux » (P1 c).
 *
 * <p>Même forme que la carte d'une offre — largeur 56, bord à rayon 16,
 * couverture de 96 de haut, puis deux lignes de texte : c'est la demande, et deux
 * composants qui se ressemblent à 90 % seraient pires qu'un seul répété.</p>
 *
 * <p>La seule différence est volontaire : une offre sans couverture n'affiche
 * aucune image, un LIEU sans couverture affiche le repli plat de sa catégorie.
 * Les sept lieux publiés n'ont aucune photo ; un cadre vide ne dirait rien,
 * l'icône de la catégorie dit au moins s'il s'agit d'un hôtel ou d'un
 * restaurant.</p>
 */
function PlaceRailCard({
  place,
  onPress,
}: {
  place: { id: string | number; name: string; city?: string | null; category?: string | null; image_url?: string | null; media_ids?: string[] };
  onPress: () => void;
}) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const fallback = placeCoverFallback(place.category, colors, language);
  const subtitle = [categoryLabel(place.category, language), place.city].filter(Boolean).join(' · ');
  /* F1.3 : un appui long met le defilement de la carte en pause. */
  const [longPressing, setLongPressing] = useState(false);
  const mediaIds = place.media_ids ?? [];
  return (
    <TouchableOpacity
      onPress={onPress}
      className="mr-3 w-56 overflow-hidden rounded-2xl border"
      style={{ borderColor: colors.border, backgroundColor: colors.card }}
      onLongPress={() => setLongPressing(true)}
      onPressOut={() => setLongPressing(false)}
      delayLongPress={250}
      activeOpacity={0.82}
      accessibilityRole="button"
      accessibilityLabel={t('explore.home.openPlace', { name: place.name })}
    >
      {mediaIds.length || place.image_url ? (
        /* F1.3 : la couverture, puis la galerie en fondu toutes les 4 s. */
        <CardMediaStrip
          mediaIds={mediaIds}
          fallbackUrl={place.image_url ?? null}
          width={RAIL_CARD_WIDTH}
          height={96}
          longPressing={longPressing}
        />
      ) : (
        <View
          style={{ width: '100%', height: 96, backgroundColor: fallback.backgroundColor }}
          className="items-center justify-center"
          accessible
          accessibilityLabel={fallback.accessibilityLabel}
        >
          <Icon library="ionicons" name={fallback.icon as never} size={26} color={fallback.iconColor} />
        </View>
      )}
      <View className="p-3">
        <Text numberOfLines={1} className="text-sm font-bold" style={{ color: colors.text }}>{place.name}</Text>
        <Text numberOfLines={1} className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
          {subtitle || t('explore.home.placeToDiscover')}
        </Text>
      </View>
    </TouchableOpacity>
  );
}

function SectionHeading({ title, action, onPress }: { title: string; action: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="mb-4 flex-row items-center justify-between px-4">
      <Text className="text-xl font-black" style={{ color: colors.text }}>{title}</Text>
      <TouchableOpacity onPress={onPress} className="min-h-11 justify-center" accessibilityRole="button">
        <Text className="text-sm font-bold" style={{ color: colors.primary }}>{action}</Text>
      </TouchableOpacity>
    </View>
  );
}

function TrendRail({
  title,
  subtitle,
  items,
  isDemo,
  isLoading = false,
  isError = false,
  error,
  onRetry,
  children,
  onViewAll,
  onPress,
  onFeedback,
  feedbackDisabled = false,
  actionLabel,
}: {
  title: string;
  subtitle: string;
  items?: DiscoveryItem[];
  isDemo: boolean;
  isLoading?: boolean;
  isError?: boolean;
  /** The query's error, read only to tell a stopped service from a real failure. */
  error?: unknown;
  onRetry?: () => void;
  children?: ReactNode;
  onViewAll: () => void;
  onPress: (item: DiscoveryItem) => void;
  onFeedback?: (item: DiscoveryItem, feedbackType: FeedbackType) => void;
  feedbackDisabled?: boolean;
  actionLabel?: string;
}) {
  const t = useT();
  /*
   * T2b : `actionLabel` etait un PARAMETRE PAR DEFAUT appelant `t`, donc
   * evalue avant le corps et avant `useT()`. Il est resolu ici, ce qui le fait
   * en plus suivre un changement de langue.
   */
  const resolvedActionLabel = actionLabel ?? t('common.seeAll');
  const colors = useThemeStore((state) => state.colors);
  const showDiscovery = !isDemo && Boolean(items?.length);
  /**
   * P1 a (mobile). Les cartes passées en enfants s'affichent aussi EN VRAI.
   *
   * <p><strong>Le défaut corrigé.</strong> Cette condition était
   * `isDemo && Boolean(children)` : les enfants n'étaient rendus qu'en mode
   * démonstration. Elle a été écrite quand les seuls enfants étaient les cartes
   * de démonstration de « Culture et créateurs ». Depuis T2-B 5.1, « Près de
   * vous » passe ses VRAIES cartes en enfants et met `items` à `undefined` dès
   * qu'il en a — donc, en production, `showDiscovery` était faux (pas d'`items`)
   * ET `showChildren` était faux (pas en démonstration) : le rail affichait
   * « Aucun contenu disponible pour le moment » alors qu'il tenait des lieux
   * prêts à afficher. C'est la seconde cause, purement mobile, d'un
   * « Près de vous » vide — indépendante du pays manquant côté serveur.</p>
   *
   * <p>En production, `items` reste prioritaire quand il est renseigné ; les
   * enfants prennent le relais sinon. En démonstration, `showDiscovery` est faux
   * par construction, donc les cartes de démonstration s'affichent comme
   * avant.</p>
   */
  const showChildren = !showDiscovery && Boolean(children)
    && (!Array.isArray(children) || children.filter(Boolean).length > 0);
  // A service that is switched off will not answer on a retry, so offering the
  // button only invites the user to tap it in vain.
  const unavailable = isError && isServiceUnavailable(error);
  return (
    <View className="mb-8">
      <View className="mb-3 flex-row items-end justify-between px-4">
        <View className="flex-1 pr-3">
          <Text className="text-lg font-black" style={{ color: colors.text }}>{title}</Text>
          <Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }}>{subtitle}</Text>
        </View>
        <TouchableOpacity onPress={onViewAll} className="min-h-11 justify-center" activeOpacity={0.7} accessibilityRole="button">
          <Text className="text-xs font-extrabold" style={{ color: colors.primary }}>{resolvedActionLabel}</Text>
        </TouchableOpacity>
      </View>
      {isLoading && !showDiscovery && !showChildren ? <View className="h-24 items-center justify-center"><ActivityIndicator color={colors.primary} /></View> : null}
      {isError && !showDiscovery && !showChildren ? (
        unavailable
          ? <RailFeedback label={t('explore.home.sectionUnavailable')} />
          : <RailFeedback label={t('explore.home.selectionFailed')} action={t('explore.home.retry')} onPress={onRetry} />
      ) : null}
      {!isLoading && !isError && !showDiscovery && !showChildren ? <RailFeedback label={t('explore.home.noContent')} /> : null}
      {/* F1.3 : les cartes de ce rail ne defilent que s'il est a l'ecran. */}
      {showDiscovery || showChildren ? <VisibleArea><ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingHorizontal: 16 }}>
        {showDiscovery ? items!.map((item) => {
          const canGiveFeedback = Boolean(onFeedback && recommendationFeedbackTarget(item.type));
          return <DiscoveryTrendCard key={item.id} item={item} onPress={() => onPress(item)} onInterested={canGiveFeedback ? () => onFeedback?.(item, 'INTERESTED') : undefined} onNotInterested={canGiveFeedback ? () => onFeedback?.(item, 'NOT_INTERESTED') : undefined} feedbackDisabled={feedbackDisabled} />;
        }) : children}
      </ScrollView></VisibleArea>
      : null}
    </View>
  );
}

function RailFeedback({ label, action, onPress }: { label: string; action?: string; onPress?: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="px-4 py-4"><Text className="text-sm" style={{ color: colors.textSecondary }}>{label}</Text>{action && onPress ? <TouchableOpacity onPress={onPress} className="mt-2 self-start"><Text className="text-sm font-bold" style={{ color: colors.primary }}>{action}</Text></TouchableOpacity> : null}</View>;
}

function RetryRailItem({ label, onPress }: { label: string; onPress: () => void }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="mr-3 w-40 rounded-2xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Icon name="reload-outline" size={20} color={colors.primary} /><Text className="mt-2 text-xs font-bold" style={{ color: colors.text }}>{label}</Text><Text className="mt-1 text-xs font-bold" style={{ color: colors.primary }}>{t('explore.home.retry')}</Text></TouchableOpacity>;
}

function EmptyRailItem({ label }: { label: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="w-44 justify-center rounded-2xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text></View>;
}

function EventRail({
  events,
  fallbackItems,
  isDemo,
  onViewAll,
  onOpenEvent,
  onOpenDiscovery,
}: {
  events: Event[];
  fallbackItems: DiscoveryItem[];
  isDemo: boolean;
  onViewAll: () => void;
  onOpenEvent: (event: Event) => void;
  onOpenDiscovery: (item: DiscoveryItem) => void;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const useEvents = events.length > 0;
  if (!useEvents && fallbackItems.length === 0) return null;

  return (
    <View className="mb-8">
      <View className="mb-3 flex-row items-end justify-between px-4">
        <View className="flex-1 pr-3">
          <Text className="text-lg font-black" style={{ color: colors.text }}>{t('explore.home.upcomingEvents')}</Text>
          <Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }}>{t('explore.home.upcomingEventsSubtitle')}</Text>
        </View>
        <TouchableOpacity onPress={onViewAll} className="min-h-11 justify-center" accessibilityRole="button">
          <Text className="text-xs font-extrabold" style={{ color: colors.primary }}>{t('common.seeAll')}</Text>
        </TouchableOpacity>
      </View>
      {/* F1.3 : meme regle pour le rail de repli. */}
      <VisibleArea><ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingHorizontal: 16 }}>
        {useEvents
          ? events.map((event) => <EventPreviewCard key={event.id} event={event} onPress={() => onOpenEvent(event)} />)
          : !isDemo
            ? fallbackItems.map((item) => <DiscoveryTrendCard key={item.id} item={item} onPress={() => onOpenDiscovery(item)} />)
            : null}
      </ScrollView></VisibleArea>
    </View>
  );
}

function EventPreviewCard({ event, onPress }: { event: Event; onPress: () => void }) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  // A card wants the generated preview, not the original: for a video cover the
  // original is the whole file. mediaThumbnailUrl is the twin of the
  // mediaContentUrl the profile already uses — neither is duplicated here.
  // Three steps, because thumbnail generation does fail on this data set
  // (RAPPORT_14 §4): thumbnail, then the full cover, then the placeholder.
  const [coverStep, setCoverStep] = useState<'thumbnail' | 'full' | 'failed'>('thumbnail');
  const coverUri = event.cover_media_id
    ? (coverStep === 'thumbnail' ? mediaThumbnailUrl(event.cover_media_id)
      : coverStep === 'full' ? mediaContentUrl(event.cover_media_id) : null)
    : (coverStep === 'failed' ? null : event.cover_image_url);
  const day = formatDayBadge(event.start_date);
  const month = formatMonthBadge(event.start_date, language);

  return (
    <TouchableOpacity
      onPress={onPress}
      activeOpacity={0.86}
      className="mr-3 w-72 overflow-hidden rounded-3xl border"
      style={{ backgroundColor: colors.card, borderColor: colors.border }}
      accessibilityRole="button"
      accessibilityLabel={t('explore.home.openEvent', { title: event.title })}
    >
      <View className="h-36 overflow-hidden" style={{ backgroundColor: colors.elevated }}>
        {coverUri ? (
          <Image
            source={{ uri: coverUri }}
            style={{ width: '100%', height: '100%' }}
            contentFit="cover"
            transition={180}
            onError={() => setCoverStep((step) => (step === 'thumbnail' ? 'full' : 'failed'))}
          />
        ) : (
          <View className="flex-1 items-center justify-center rounded-xl" style={{ backgroundColor: '#1F1F1F' }}>
            <Icon library="feather" name="calendar" size={28} color="#9CA3AF" />
          </View>
        )}
        <View className="absolute left-3 top-3 items-center rounded-2xl bg-white px-2.5 py-1.5">
          <Text className="text-base font-black text-[#162033]">{day}</Text>
          <Text className="text-[10px] font-extrabold uppercase text-[#EF4444]">{month}</Text>
        </View>
      </View>
      <View className="p-4">
        <Text className="text-base font-extrabold" style={{ color: colors.text }} numberOfLines={1}>{event.title}</Text>
        <View className="mt-2 flex-row items-center">
          <Icon name="location-outline" size={14} color={colors.textMuted} />
          <Text className="ml-1 flex-1 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{event.location || event.city}</Text>
        </View>
      </View>
    </TouchableOpacity>
  );
}

export function RegionPicker({
  visible,
  regions,
  selectedRegion,
  isLoading,
  isError,
  bottomInset,
  onClose,
  onSelect,
  onSelectCountry,
  onRetry,
}: {
  visible: boolean;
  regions: Region[];
  selectedRegion?: Region;
  isLoading: boolean;
  isError: boolean;
  bottomInset: number;
  onClose: () => void;
  onSelect: (region: Region) => void;
  onSelectCountry: () => void;
  onRetry: () => void;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <Modal visible={visible} transparent animationType="slide" onRequestClose={onClose} statusBarTranslucent>
      <View className="flex-1 justify-end">
        <Pressable className="absolute inset-0" style={{ backgroundColor: colors.overlay }} onPress={onClose} accessibilityLabel={t('explore.home.closeRegionPicker')} />
        <View className="max-h-[78%] rounded-t-[30px] border-t px-4 pt-3" style={{ backgroundColor: colors.card, borderColor: colors.border, paddingBottom: bottomInset + 16 }}>
          <View className="mb-4 h-1 w-10 self-center rounded-full" style={{ backgroundColor: colors.textMuted }} />
          <View className="mb-3 flex-row items-center justify-between">
            <View>
              <Text className="text-xl font-black" style={{ color: colors.text }}>{t('explore.home.chooseRegion')}</Text>
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{t('explore.home.personalizeNearby')}</Text>
            </View>
            <TouchableOpacity onPress={onClose} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} accessibilityRole="button" accessibilityLabel={t('common.close')}>
              <Icon name="close" size={22} color={colors.text} />
            </TouchableOpacity>
          </View>
          <ScrollView showsVerticalScrollIndicator={false}>
            <TouchableOpacity
              onPress={onSelectCountry}
              className="mb-2 min-h-14 flex-row items-center rounded-2xl border px-4 py-3"
              style={{ backgroundColor: !selectedRegion ? `${colors.primary}12` : colors.background, borderColor: !selectedRegion ? colors.primary : colors.border }}
              activeOpacity={0.78}
              accessibilityRole="radio"
              accessibilityState={{ selected: !selectedRegion }}
            >
              <View className="h-9 w-9 items-center justify-center rounded-xl" style={{ backgroundColor: !selectedRegion ? `${colors.primary}1F` : colors.elevated }}>
                <Icon name="earth-outline" size={19} color={!selectedRegion ? colors.primary : colors.textSecondary} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="font-bold" style={{ color: colors.text }}>{t('explore.home.wholeCountry')}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }}>{t('explore.home.doNotLimitToRegion')}</Text>
              </View>
              {!selectedRegion ? <Icon name="checkmark-circle" size={22} color={colors.primary} /> : null}
            </TouchableOpacity>
            {isLoading ? <View className="items-center py-6"><ActivityIndicator color={colors.primary} /></View> : null}
            {isError ? <View className="items-center px-4 py-6"><Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{t('explore.home.regionsUnavailable')}</Text><TouchableOpacity onPress={onRetry} className="mt-3 rounded-xl px-4 py-2" style={{ backgroundColor: colors.elevated }}><Text className="text-sm font-bold" style={{ color: colors.primary }}>{t('explore.home.retry')}</Text></TouchableOpacity></View> : null}
            {!isLoading && !isError && regions.length === 0 ? <Text className="px-4 py-6 text-center text-sm" style={{ color: colors.textSecondary }}>{t('explore.home.noRegion')}</Text> : null}
            {regions.map((region) => {
              const active = region.id === selectedRegion?.id;
              return (
                <TouchableOpacity
                  key={region.id}
                  onPress={() => onSelect(region)}
                  className="mb-2 min-h-14 flex-row items-center rounded-2xl border px-4 py-3"
                  style={{ backgroundColor: active ? `${colors.primary}12` : colors.background, borderColor: active ? colors.primary : colors.border }}
                  activeOpacity={0.78}
                  accessibilityRole="radio"
                  accessibilityState={{ selected: active }}
                >
                  <View className="h-9 w-9 items-center justify-center rounded-xl" style={{ backgroundColor: active ? `${colors.primary}1F` : colors.elevated }}>
                    <Icon name="location-outline" size={19} color={active ? colors.primary : colors.textSecondary} />
                  </View>
                  <View className="ml-3 flex-1">
                    <Text className="font-bold" style={{ color: colors.text }}>{region.name}</Text>
                    <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }}>{region.places_count ? t('navigation.v0PlacesAvailable', { v0: String(region.places_count) }) : t('explore.home.discoverThisRegion')}</Text>
                  </View>
                  {active ? <Icon name="checkmark-circle" size={22} color={colors.primary} /> : null}
                </TouchableOpacity>
              );
            })}
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}
