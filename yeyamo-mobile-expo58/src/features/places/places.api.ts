import { apiDelete, apiGet, apiPatch, apiPost } from '@/services/api/client';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { traceCreateRuntime } from '@/features/create/create.runtime-trace';
import { normalizeDiscoveryId } from '@/features/discovery/discovery.navigation';
import { mediaContentUrl } from '@/services/api/contracts';
import { DEFAULT_LOCAL_RADIUS_KM, MAX_NEARBY_RADIUS_KM, nearbyRadiusKm } from './distance';
import { createIdempotencyKey, toPaginatedResponse, type SpringPage } from '@/services/api/contracts';
import type { EntityId, PaginatedResponse } from '@/types/api.types';
import type {
  BackendActivity,
  BackendActivityPage,
  BackendBooking,
  CreateActivityBookingInput,
  Place,
  PlacesQuery,
} from './types';

interface BackendPlaceSummary {
  id: string;
  name: string;
  latitude: number | null;
  longitude: number | null;
  address: string | null;
  categoryName: string | null;
  /**
   * T2b.1 : le SLUG de la categorie, ajoute au resume du serveur.
   *
   * <p>C'est lui qui sert de cle de traduction. `categoryName` reste le repli,
   * pour un slug que le mobile ne connait pas encore et pour un serveur plus
   * ancien que ce champ.</p>
   */
  categorySlug?: string | null;
  /** Renseigné par `GET /places/nearby` seulement : ailleurs, pas de point de référence (T2-B 5.1). */
  distanceKm?: number | null;
  /**
   * F1.4, preuve P3. Deux champs AJOUTÉS au résumé côté serveur.
   *
   * <p>Ils n'existaient pas : `PlaceSummaryResponse` ne portait ni ville ni
   * média. D'où les deux symptômes de la capture — l'icône de repli sur une
   * carte dont le lieu a pourtant une couverture, et la ville réduite à « Y »,
   * parce que l'écran compensait l'absence de ville par l'ADRESSE.</p>
   *
   * <p>Facultatifs ici : une réponse d'un serveur pas encore déployé ne les
   * portera pas, et la carte retombe alors exactement sur son comportement
   * d'avant.</p>
   */
  cityName?: string | null;
  coverMediaId?: string | null;
}

interface BackendPlace extends BackendPlaceSummary {
  description: string | null;
  cityName: string;
  regionName: string;
  phone: string | null;
  website: string | null;
  status: string;
  media: { url: string; mediaId?: string | null; displayOrder?: number | null }[];
  schedules: { dayOfWeek: number; openTime: string; closeTime: string }[];
}

export interface PlaceCategoryReference { id: number; name: string; slug?: string | null; active: boolean; }
export interface PlaceRegionReference { id: number; name: string; active: boolean; }
export interface PlaceCityReference {
  id: string;
  regionId: number;
  name: string;
  active: boolean;
  /**
   * CP 5.2. Les coordonnées de la ville, que `CityResponse` rend depuis
   * toujours et que ce type ignorait.
   *
   * <p>Elles servent à déduire la ville la plus PROCHE de l'adresse choisie,
   * quand son libellé ne la nomme pas. Facultatives : une ville du référentiel
   * peut n'en avoir aucune, et elle est alors simplement écartée du
   * rapprochement par distance.</p>
   */
  latitude?: number | null;
  longitude?: number | null;
}
/**
 * Un établissement créé par un partenaire approuvé (T2-B 1.2).
 *
 * <p>`status` a été RETIRÉ. L'application envoyait `'DRAFT'` en dur, et le type
 * n'autorisait même pas `'PUBLISHED'` : l'établissement restait donc brouillon,
 * invisible partout, et absent de la file de validation de la console. C'est le
 * serveur qui décide désormais — un partenaire approuvé publie chez lui — et un
 * client n'a plus aucun moyen de décider de la visibilité d'un contenu.</p>
 */
/**
 * Une photo d'un lieu, telle que place-service l'accepte (P2 a).
 *
 * <p>Un IDENTIFIANT de media-service, jamais une URL : une URL signée a une durée
 * de vie, et le serveur compose lui-même le chemin canonique du contenu. L'ordre
 * vient de la position dans la liste — la première est la couverture.</p>
 */
export interface PlaceMediaInput { mediaId: string; type: 'IMAGE' | 'VIDEO'; displayOrder: number; }

/**
 * Les champs d'une création de lieu.
 *
 * <p><strong>`idempotencyKey` (G0.3).</strong> Facultative, et c'est l'appelant
 * qui doit la fournir quand il veut que deux envois comptent pour UN SEUL. Sans
 * elle, une clé neuve est tirée à chaque appel — ce qui était le défaut : deux
 * appuis rapides envoyaient deux clés différentes, donc deux tentatives
 * distinctes aux yeux du serveur, donc deux lieux (R19).</p>
 */
export interface CreatePlaceInput { partnerId: string; categoryId: number; regionId: number; cityId: string; name: string; latitude: number; longitude: number; address?: string; phone?: string; website?: string; media?: PlaceMediaInput[]; idempotencyKey?: string; }
export interface PlaceSuggestionInput {
  name: string;
  address: string;
  description?: string;
  category?: string;
  placeType?: string;
  region?: string;
  countryCode: string;
  administrativeAreaId?: string;
  cityId?: string;
  localityId?: string;
  mediaIds?: string[];
  latitude: number;
  longitude: number;
}

export interface PlaceSuggestionMedia {
  mediaId: string;
  type: 'IMAGE' | 'VIDEO';
  contentType: string | null;
  contentUrl: string | null;
  thumbnailUrl: string | null;
  displayOrder: number;
}

/** Exact public response from place-service for a moderated suggestion. */
export interface PlaceSuggestion {
  id: string;
  submitterUserId: string;
  name: string;
  address: string;
  description: string | null;
  category: string | null;
  placeType: string | null;
  region: string | null;
  countryCode: string;
  latitude: number;
  longitude: number;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  canonicalPlaceId: string | null;
  moderationReason: string | null;
  reviewedAt: string | null;
  createdAt: string;
  updatedAt: string;
  administrativeAreaId: string | null;
  cityId: string | null;
  localityId: string | null;
  media: PlaceSuggestionMedia[];
}

export interface PlaceSuggestionDuplicateCandidate {
  kind: 'CANONICAL_PLACE' | 'PENDING_SUGGESTION';
  id: string;
  name: string;
  address: string;
  distanceMeters: number;
  certain: boolean;
}

export interface PlaceSuggestionDuplicateCheckInput {
  name: string;
  address: string;
  countryCode: string;
  cityId?: string;
  latitude: number;
  longitude: number;
}
export interface PartnerPlaceReference { id: string; name: string; status: 'PUBLISHED'; }
export interface PartnerPlacePage {
  content: PartnerPlaceReference[];
  page?: { size: number; number: number; totalElements: number; totalPages: number };
}

interface DiscoveryDocument {
  sourceId: string;
  title: string;
  description: string | null;
  categoryCode: string | null;
  regionCode: string | null;
  city: string | null;
  latitude: number | null;
  longitude: number | null;
  publishedAt: string | null;
}

interface DiscoveryPage {
  page: number;
  size: number;
  hasNext: boolean;
  items: DiscoveryDocument[];
}

/**
 * Le résumé d'un lieu, tel que les cartes le lisent.
 *
 * <p><strong>F1.4, preuve P3. Deux champs manquaient, et ils manquaient CÔTÉ
 * SERVEUR.</strong> `PlaceSummaryResponse` ne portait ni le nom de la ville ni
 * la couverture ; ce mappeur les mettait donc à `null`, faute de mieux. Les deux
 * symptômes de la capture en découlent :</p>
 *
 * <ul>
 *   <li>`cover_image_url: null` laissait les cartes de « Près de vous » sur leur
 *       icône de repli, alors que « Daryl » a bien une couverture -- visible dans
 *       la section « Lieux », qui passe par un autre chemin ;</li>
 *   <li>`city: null` a poussé l'écran d'Explorer à compenser avec l'ADRESSE
 *       (`explore.tsx`, `city: place.address`), d'où la ville réduite à « Y ».</li>
 * </ul>
 *
 * <p>Le serveur les rend maintenant, par une projection en une seule requête :
 * la ville est jointe, et la couverture est le média de plus petit
 * `display_order`. L'identifiant de media-service est préféré à l'URL, parce
 * qu'une URL signée expire alors que l'identifiant non.</p>
 */
function basePlace(item: BackendPlaceSummary): Place {
  return {
    id: item.id,
    name: item.name,
    description: null,
    city: item.cityName ?? null,
    address: item.address,
    lat: item.latitude ?? null,
    lng: item.longitude ?? null,
    cover_image_url: item.coverMediaId ? mediaContentUrl(item.coverMediaId) : null,
    /**
     * Le résumé ne porte que la COUVERTURE, pas la galerie entière.
     *
     * <p>C'est délibéré : une carte n'affiche qu'une image à la fois, et faire
     * transiter toute la galerie de trente lieux pour n'en montrer que la
     * première coûterait de la bande passante pour rien. Le défilement
     * automatique de F1.3 se contente alors d'une page — c'est-à-dire qu'il ne
     * défile pas, ce qui est le bon comportement : il n'y a rien à montrer
     * d'autre tant que la personne n'a pas ouvert la fiche.</p>
     */
    media_ids: item.coverMediaId ? [item.coverMediaId] : [],
    category: item.categorySlug ?? item.categoryName,
    categoryName: item.categoryName,
    distance_km: item.distanceKm ?? null,
    rating: null,
    reviews_count: null,
    events_count: null,
    posts_count: null,
  };
}

/**
 * L'échec laisse-t-il penser que le serveur a pu écrire quand même ? (F0.2)
 *
 * <p>Trois familles, et elles seules : le délai client dépassé, la coupure
 * réseau, et les passerelles qui abandonnent (502, 503, 504). Dans ces trois cas
 * la requête est partie et sa réponse s'est perdue — l'écriture a pu aboutir.</p>
 *
 * <p>Un 400, un 403, un 409 ou un 422 sont des refus FRANCS : le serveur a
 * répondu, rien n'a été écrit, et il n'y a rien à retrouver.</p>
 */
function placeCreationMayHaveSucceeded(error: unknown): boolean {
  if (!error || typeof error !== 'object') return false;
  const code = (error as { code?: unknown }).code;
  if (code === 'ECONNABORTED' || code === 'ETIMEDOUT' || code === 'ERR_NETWORK') return true;
  const status = (error as { response?: { status?: unknown } }).response?.status;
  return status === 502 || status === 503 || status === 504;
}

/** Le lieu créé sous cette clé, ou `null`. Une lecture, jamais une écriture. */
async function findCreatedPlace(partnerId: EntityId, idempotencyKey: string): Promise<BackendPlace | null> {
  try {
    return await apiGet<BackendPlace>(
      `/places/by-idempotency-key/${encodeURIComponent(idempotencyKey)}?partnerId=${encodeURIComponent(String(partnerId))}`,
    );
  } catch {
    // 404 : rien n'a été créé. Toute autre erreur : on ne sait pas, et on laisse
    // l'erreur d'origine parler plutôt que celle de la vérification.
    return null;
  }
}

export const placesApi = {
  categories: () => apiGet<PlaceCategoryReference[]>('/categories'),
  regions: () => apiGet<PlaceRegionReference[]>('/regions'),
  cities: (regionId: number) => apiGet<PlaceCityReference[]>(`/cities/region/${regionId}`),
  /**
   * CP 5.2. Tout le référentiel des villes, régions confondues.
   *
   * <p>L'étape de localisation d'un lieu en a besoin pour DÉDUIRE la région et la
   * ville de l'adresse choisie : chercher dans la seule région déjà choisie
   * n'aurait aucun sens, c'est elle que l'on cherche.</p>
   */
  allCities: () => apiGet<PlaceCityReference[]>('/cities'),
  /**
   * Les lieux publiés d'une ville (T2-B 5.1).
   *
   * <p>C'est le repli de « Près de vous » quand la position n'est pas
   * disponible : la ville du profil est une information que la personne a
   * elle-même donnée, et `GET /places?cityId=` ne rend que des lieux
   * `PUBLISHED`. Aucune position n'est envoyée ni journalisée dans ce cas.</p>
   */
  placesInCity: async (cityId: string, size = 12): Promise<Place[]> => {
    const page = await apiGet<SpringPage<BackendPlaceSummary>>('/places', { params: { cityId, page: 0, size } });
    return (page.content ?? []).map(basePlace);
  },
  /**
   * Remplace la galerie d'un lieu, et rien d'autre (P2 e).
   *
   * <p>`PUT /places/{id}` applique la requête ENTIÈRE : y passer pour ajouter une
   * photo obligerait à relire puis renvoyer toute la fiche, et le moindre champ
   * oublié l'effacerait. Les six lieux publiés n'ont aucune photo ; leur en
   * ajouter ne doit pas pouvoir casser leur fiche.</p>
   *
   * <p>La liste est complète et ordonnée : la première photo est la couverture.
   * C'est aussi le geste qui réordonne et qui supprime.</p>
   */
  updatePlaceMedia: (placeId: EntityId, media: PlaceMediaInput[]) =>
    apiPatch<BackendPlace>(`/places/${encodeURIComponent(String(placeId))}/media`, { media }),
  myPlaces: () => apiGet<PartnerPlacePage>('/places/me?page=0&size=20'),
  /**
   * Crée un lieu, avec une clé de tentative et une reprise après expiration (F0.2).
   *
   * <p><strong>Ce que la production a montré.</strong> Le 28/12, le mobile a
   * abandonné à seize secondes sans statut ; le lieu « Falaise À » a été créé
   * trois secondes plus tard. La personne a vu « Création impossible » quatre fois
   * pour un lieu qui existait. Le délai client expirant AVANT le serveur est le
   * pire des cas : on ne sait pas si l'écriture a eu lieu.</p>
   *
   * <p><strong>La clé est tirée UNE fois par SOUMISSION, pas par appel</strong>
   * (G0.3). C'était le défaut de R19 : elle était tirée ici, donc deux appuis
   * rapides partaient avec deux clés, et la porte d'idempotence du serveur —
   * qui s'appuie sur `(partner_id, idempotency_key)` — y voyait deux tentatives
   * légitimes. Résultat : deux lieux. L'écran la garde maintenant dans un
   * `useRef` et la passe ici.</p>
   *
   * <p>Elle est aussi réutilisée par la reprise : si elle changeait entre
   * l'envoi et la vérification, la vérification ne trouverait rien — et un
   * nouvel envoi créerait un doublon.</p>
   *
   * <p><strong>La reprise n'est pas un nouvel envoi.</strong> C'est une LECTURE
   * (`GET /places/by-idempotency-key/…`) : elle ne peut rien créer, donc l'appeler
   * à tort est sans conséquence. Si le serveur a créé le lieu, elle le rend ; s'il
   * ne l'a pas fait, elle rend 404 et l'erreur d'origine remonte.</p>
   */
  createPlace: async (input: CreatePlaceInput) => {
    /*
     * G0.3. La clé vient de l'appelant quand il en a une. L'écran de création la
     * garde dans un `useRef` pour toute la durée d'une soumission : c'est la
     * seule façon que deux appuis, ou un renvoi après une coupure, désignent la
     * même tentative. Le repli reste une clé neuve, pour les appels qui n'ont
     * pas de formulaire derrière eux.
     */
    const idempotencyKey = input.idempotencyKey ?? createIdempotencyKey();
    const { idempotencyKey: _ignored, ...body } = input;
    try {
      traceMediaRuntime('PARTNER_PLACE_CREATE_DISPATCHED', { flow: 'partner-place', url: '/places' });
      const created = await apiPost<BackendPlace>('/places', body, {
        headers: { 'Idempotency-Key': idempotencyKey },
        yeyamoTrace: { flow: 'partner-place', stage: 'PARTNER_PLACE_CREATE' },
      });
      return created;
    } catch (error) {
      traceMediaRuntime('PARTNER_PLACE_CREATE_ERROR', { flow: 'partner-place', url: '/places' });

      /*
       * La reprise. Elle ne vaut que pour les échecs où l'écriture a PU avoir
       * lieu : un délai dépassé, une coupure réseau, un 502/503/504 de la
       * passerelle. Un 400 ou un 403 sont des refus francs, rien n'a été écrit —
       * tenter une lecture y serait du bruit.
       */
      if (placeCreationMayHaveSucceeded(error) && input.partnerId) {
        const recovered = await findCreatedPlace(input.partnerId, idempotencyKey);
        if (recovered) {
          traceMediaRuntime('PARTNER_PLACE_CREATE_RECOVERED', { flow: 'partner-place', url: '/places' });
          return recovered;
        }
      }
      throw error;
    }
  },
  suggestPlace: async (input: PlaceSuggestionInput) => {
    try {
      traceCreateRuntime('PLACE_SUBMIT_REQUEST', { flow: 'place_suggestion', mediaCount: input.mediaIds?.length ?? 0, countryCode: input.countryCode });
      const created = await apiPost<PlaceSuggestion>('/place-suggestions', input, { yeyamoTrace: { flow: 'place_suggestion', stage: 'PLACE_SUGGESTION_CREATE' } });
      traceCreateRuntime('PLACE_SUBMIT_RESPONSE', { flow: 'place_suggestion', suggestionId: created.id, status: created.status });
      return created;
    } catch (error) {
      traceCreateRuntime('PLACE_SUBMIT_ERROR', { flow: 'place_suggestion', errorType: error instanceof Error ? error.name : 'UnknownError' });
      throw error;
    }
  },
  checkPlaceSuggestionDuplicates: (input: PlaceSuggestionDuplicateCheckInput) =>
    apiPost<{ possibleDuplicates: PlaceSuggestionDuplicateCandidate[] }>('/place-suggestions/check-duplicates', input),
  myPlaceSuggestions: (page = 0, size = 20) =>
    apiGet<SpringPage<PlaceSuggestion>>('/place-suggestions/me', { params: { page, size } }),
  deleteOwnedMedia: (mediaId: string) => apiDelete<void>(`/media/${encodeURIComponent(mediaId)}`),
  /**
   * Les lieux proches, en ÉLARGISSANT le rayon jusqu'à en trouver (P1 e).
   *
   * <p><strong>Le défaut corrigé.</strong> « Près de vous » interrogeait
   * `GET /places/nearby` avec un seul rayon — celui du profil, 25 km par défaut —
   * et affichait « aucun contenu » s'il ne rendait rien. À Yaoundé, les sept lieux
   * publiés tiennent dans ce rayon ; ailleurs au Cameroun, la section était vide
   * alors que le pays compte des lieux publiés à 60 ou 150 km.</p>
   *
   * <p>On essaie donc le rayon du profil, puis 50, puis 100 km — la borne que le
   * serveur accepte (`@DecimalMax("100")`). Le premier rayon qui rend quelque
   * chose gagne, et l'appelant reçoit CELUI-LÀ : le sous-titre de la section doit
   * dire le rayon réellement utilisé, pas celui demandé.</p>
   *
   * <p>Trois requêtes au pire, une seule dans le cas courant : la boucle s'arrête
   * dès le premier résultat, et les rayons déjà couverts sont écartés — un profil
   * réglé à 100 km ne déclenche qu'un seul appel.</p>
   *
   * <p>La position envoyée est celle que l'appelant lui donne : c'est à lui de
   * l'arrondir (`coarsePosition`). Rien n'est journalisé ici.</p>
   */
  nearbyWidening: async (
    latitude: number,
    longitude: number,
    startRadiusKm: number,
  ): Promise<{ places: Place[]; radiusKm: number }> => {
    const radii = [...new Set([nearbyRadiusKm(startRadiusKm), 50, MAX_NEARBY_RADIUS_KM])]
      .filter((radius) => radius >= nearbyRadiusKm(startRadiusKm))
      .sort((a, b) => a - b);
    let lastRadius = radii[0] ?? DEFAULT_LOCAL_RADIUS_KM;
    for (const radiusKm of radii) {
      lastRadius = radiusKm;
      const params = new URLSearchParams({
        lat: String(latitude),
        lng: String(longitude),
        radiusKm: String(radiusKm),
        limit: '20',
      });
      const items = await apiGet<BackendPlaceSummary[]>(`/places/nearby?${params}`);
      if (items.length > 0) {
        return { places: items.map(basePlace), radiusKm };
      }
    }
    return { places: [], radiusKm: lastRadius };
  },

  getPlaces: async (query: PlacesQuery): Promise<PaginatedResponse<Place>> => {
    const page = query.page ?? 0;
    if (query.lat != null && query.lng != null) {
      const params = new URLSearchParams({
        lat: String(query.lat),
        lng: String(query.lng),
        // Le rayon vient du profil (`local_radius_km`) via `nearbyRadiusKm`, qui
        // le borne à ce que le serveur accepte. Le défaut de 25 km est celui de
        // l'écran de préférences ; 5 km, l'ancienne valeur, n'était choisie
        // nulle part (T2-B 5.1).
        radiusKm: String(nearbyRadiusKm(query.radius_km)),
        limit: '20',
      });
      const items = await apiGet<BackendPlaceSummary[]>(`/places/nearby?${params}`);
      return toPaginatedResponse(items.map(basePlace), page, 20, false);
    }

    const params = new URLSearchParams({ type: 'PLACE', page: String(page), size: '20' });
    if (query.search) params.set('q', query.search);
    if (query.city) params.set('regionCode', query.city);
    if (query.categoryCode) params.set('categoryCode', query.categoryCode);
    const response = await apiGet<DiscoveryPage>(`/discovery/search?${params}`);
    return toPaginatedResponse(
      response.items.map((item) => ({
        ...basePlace({
          id: normalizeDiscoveryId(item.sourceId),
          name: item.title,
          latitude: item.latitude,
          longitude: item.longitude,
          address: null,
          categoryName: item.categoryCode,
        }),
        description: item.description,
        city: item.city ?? '',
      })),
      response.page,
      response.size,
      response.hasNext,
    );
  },

  getPlace: async (placeId: EntityId): Promise<{ data: Place }> => {
    const place = await apiGet<BackendPlace>(`/places/${placeId}`);
    /*
     * P2 d. La galerie, dans l'ordre d'affichage.
     *
     * <p>`display_order` fait foi : la première photo est la couverture, et
     * `place_media` n'est pas trié par la base. Les photos qui portent un
     * identifiant de media-service sont affichées par lui — c'est le seul lien
     * qui reste juste, alors qu'une URL signée expire.</p>
     */
    const ordered = [...place.media].sort(
      (left, right) => (left.displayOrder ?? 0) - (right.displayOrder ?? 0),
    );
    const photos = ordered.map((media) => (media.mediaId ? mediaContentUrl(media.mediaId) : media.url));
    const mediaIds = ordered
      .map((media) => media.mediaId)
      .filter((mediaId): mediaId is string => typeof mediaId === 'string' && mediaId.length > 0);
    return {
      data: {
        ...basePlace(place),
        description: place.description,
        city: place.cityName,
        cover_image_url: photos[0] ?? null,
        photos,
        media_ids: mediaIds,
        phone: place.phone ?? undefined,
        website: place.website ?? undefined,
        opening_hours: place.schedules
          .map((schedule) => `${schedule.dayOfWeek}: ${schedule.openTime}-${schedule.closeTime}`)
          .join(', '),
      },
    };
  },

  getPlaceActivities: (placeId: EntityId, page = 0): Promise<BackendActivityPage> =>
    apiGet<BackendActivityPage>('/activities', {
      params: { placeId: String(placeId), page, size: 20 },
    }),

  getActivityAvailability: (activityId: EntityId): Promise<BackendActivity[]> =>
    apiGet<BackendActivity[]>(`/activities/${encodeURIComponent(String(activityId))}/availability`),

  getActivityBooking: (bookingId: EntityId): Promise<BackendBooking> =>
    apiGet<BackendBooking>(`/bookings/${encodeURIComponent(String(bookingId))}`),

  createActivityBooking: ({ slotId, quantity, operator, phoneNumber, idempotencyKey }: CreateActivityBookingInput): Promise<BackendBooking> =>
    apiPost<BackendBooking>(
      '/bookings',
      {
        slotId: String(slotId),
        quantity,
        ...(operator && phoneNumber ? { operator, phoneNumber } : {}),
      },
      { headers: { 'Idempotency-Key': idempotencyKey ?? createIdempotencyKey() } },
    ),
};
