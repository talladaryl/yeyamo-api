import { apiClient, apiGet, apiPost } from '@/services/api/client';
import { collectionsApi } from '@/features/collections/collections.api';
import { createIdempotencyKey, mediaThumbnailUrl, type SpringPage } from '@/services/api/contracts';
import { secureStore } from '@/services/storage/secure-store';
import { getMediaAttachments } from '@/features/media/media.api';
import { traceProfileRuntime } from '@/features/social/social.runtime-trace';
import type { MediaAttachment } from '@/types/api.types';
import type {
  EventParticipation,
  FavoritePlace,
  PlaceSummary,
  ProfileStats,
  Reservation,
  UserPublication,
  UserReview,
} from './types';

interface BackendPost {
  id: string;
  mediaIds: string[];
  createdAt: string;
  caption?: string | null;
  content?: string | null;
  status?: string | null;
  /** C6c P3 : ajout de champ de content-service, absent des serveurs antérieurs. */
  pinned?: boolean;
}

interface BackendLikedPost {
  postId: string;
  likedAt: string;
}

interface BackendSavedPost {
  postId: string;
  savedAt: string;
}

interface BackendInteractionSummary {
  postId: string;
  likes: number;
  views: number;
  favoriteByViewer: boolean;
}

interface BackendEvent {
  id: string;
  placeId: string;
  title: string;
  locationName?: string | null;
  description: string | null;
  startAt: string;
  endAt: string | null;
  capacity: number | null;
  registeredCount: number;
  status: string;
  createdAt: string;
}

interface BackendBooking {
  id: string;
  reference: string;
  activityId: string;
  slotId: string;
  quantity: number;
  unitPrice: number | null;
  totalAmount: number | null;
  currency: string | null;
  status: string;
  paymentStatus: string | null;
  cancellationReason: string | null;
  createdAt: string;
  confirmedAt: string | null;
  cancelledAt: string | null;
  completedAt: string | null;
  automaticRefundAvailable: boolean;
  /** Ajoutes par P5 sur `BookingDtos.BookingView` ; nuls avant. */
  offerId: string | null;
  slotStartsAt: string | null;
  /** Ajoutes par F3.1 sur la meme vue, en fin de record ; nuls avant. */
  offerTitle: string | null;
  offerLocationName: string | null;
  offerCoverMediaId: string | null;
  amountDueOnSite: number | null;
  checkedInCount: number | null;
}

interface BackendReview {
  id: string;
  placeId: string;
  rating: number;
  comment: string;
  createdAt: string;
}

interface BackendStats {
  followersCount: number;
  followingCount: number;
}

function emptyPlace(id: string, name: string): PlaceSummary {
  return {
    id,
    name,
    category: { id: 'unknown', name: 'Non renseigné', icon: 'location' },
    address: '',
    city: '',
    region: '',
    latitude: 0,
    longitude: 0,
    photos: [],
    cover_photo_url: '',
    rating: 0,
    reviews_count: 0,
    price_range: 0,
    amenities: [],
    opening_hours: [],
    phone: null,
    website: null,
    is_verified: false,
    is_favorited: false,
    created_at: '',
  };
}

function mapReservation(booking: BackendBooking): Reservation {
  return {
    id: booking.id,
    reference: booking.reference,
    activity_id: booking.activityId,
    unit_price: booking.unitPrice,
    total_amount: booking.totalAmount,
    currency: booking.currency,
    payment_status: booking.paymentStatus,
    cancellation_reason: booking.cancellationReason,
    confirmed_at: booking.confirmedAt,
    cancelled_at: booking.cancelledAt,
    completed_at: booking.completedAt,
    automatic_refund_available: booking.automaticRefundAvailable,
    offer_id: booking.offerId ?? null,
    slot_starts_at: booking.slotStartsAt ?? null,
    offer_title: booking.offerTitle ?? null,
    offer_location_name: booking.offerLocationName ?? null,
    offer_cover_media_id: booking.offerCoverMediaId ?? null,
    amount_due_on_site: booking.amountDueOnSite ?? null,
    checked_in_count: booking.checkedInCount ?? null,
    /*
     * F3.1. booking-service ne rend ni lieu ni activité : il rend des champs de
     * carte. Le résumé de lieu reste donc vide, mais il porte désormais le NOM
     * de l'offre quand le serveur le donne, pour que tout écran qui lirait
     * `place.name` affiche un nom plutôt qu'une phrase d'excuse.
     */
    place: emptyPlace(booking.activityId,
      booking.offerTitle?.trim() || 'Informations de réservation non fournies'),
    reservation_date: booking.createdAt,
    guests_count: booking.quantity,
    status: booking.status.toLowerCase() as Reservation['status'],
    created_at: booking.createdAt,
  };
}

/**
 * Le NOMBRE de publications publiques d'un auteur (G3 R55).
 *
 * <p><strong>Pourquoi une route de comptage.</strong> Les deux écrans
 * comptaient la longueur de la page déjà chargée — `publicPosts.data?.length`
 * sur le profil public, et `publications_count` sur le sien avant P4. Or la
 * route de liste plafonne à 50 : un compte de deux cents publications affichait
 * « 50 ». content-service rend maintenant le vrai total, avec les MÊMES règles
 * de visibilité que la liste : zéro pour un compte fermé ou bloqué.</p>
 */
export async function fetchAuthorPostCount(authorId: string): Promise<number | null> {
  try {
    const response = await apiGet<{ authorId: string; count: number }>(
      `/posts/authors/${encodeURIComponent(authorId)}/count`,
    );
    return typeof response.count === 'number' ? response.count : null;
  } catch {
    // Un tiret vaut mieux qu'un zero faux : l'appelant affiche « — ».
    return null;
  }
}

/**
 * Les j'aime REÇUS par un compte (G3 R55).
 *
 * <p>La route par identifiant existait déjà côté serveur
 * (`InteractionController:71`) et respecte le blocage : elle rend zéro quand le
 * spectateur a masqué ce compte. Seul le mobile ne l'appelait pas — il n'avait
 * que la variante `/me`, d'où l'absence de ce compteur sur le profil public.</p>
 */
export async function fetchLikesReceived(userId: string): Promise<number | null> {
  try {
    const response = await apiGet<{ userId: string; likesReceived: number }>(
      `/interactions/users/${encodeURIComponent(userId)}/likes-received`,
    );
    return typeof response.likesReceived === 'number' ? response.likesReceived : null;
  } catch {
    return null;
  }
}

export const profileApi = {
  getUserPublications: async (): Promise<UserPublication[]> => {
    traceProfileRuntime('PROFILE_POSTS_REQUEST', { flow: 'profile', method: 'GET', url: '/posts/me' });
    const { data } = await apiClient.get<BackendPost[]>('/posts/me');
    traceProfileRuntime('PROFILE_POSTS_RESPONSE', { flow: 'profile', method: 'GET', url: '/posts/me', status: 200, postCount: data.length });
    return mapProfilePosts(data);
  },

  getLikedPublications: async (): Promise<UserPublication[]> => {
    traceProfileRuntime('PROFILE_LIKES_REQUEST', { flow: 'profile', method: 'GET', url: '/interactions/me/likes' });
    const { data: likes } = await apiClient.get<BackendLikedPost[]>('/interactions/me/likes');
    traceProfileRuntime('PROFILE_LIKES_RESPONSE', { flow: 'profile', method: 'GET', url: '/interactions/me/likes', status: 200, postCount: likes.length });
    if (!likes.length) return [];
    const query = likes.map(({ postId }) => `ids=${encodeURIComponent(postId)}`).join('&');
    const { data: posts } = await apiClient.get<BackendPost[]>(`/posts/batch?${query}`);
    return mapProfilePosts(posts);
  },

  getSavedPublications: async (): Promise<UserPublication[]> => {
    traceProfileRuntime('PROFILE_SAVED_REQUEST', { flow: 'profile', method: 'GET', url: '/saves' });
    const { data: saved } = await apiClient.get<BackendSavedPost[]>('/saves');
    traceProfileRuntime('PROFILE_SAVED_RESPONSE', { flow: 'profile', method: 'GET', url: '/saves', status: 200, postCount: saved.length });
    if (!saved.length) return [];
    const query = saved.map(({ postId }) => `ids=${encodeURIComponent(postId)}`).join('&');
    const { data: posts } = await apiClient.get<BackendPost[]>(`/posts/batch?${query}`);
    const mapped = await mapProfilePosts(posts, new Set(saved.map(({ postId }) => String(postId))));
    const byId = new Map(mapped.map((post) => [String(post.id), post]));
    return saved.map(({ postId }) => byId.get(String(postId))).filter((post): post is UserPublication => Boolean(post));
  },

  getPublicationsByAuthor: async (authorId: string): Promise<UserPublication[]> => {
    const { data } = await apiClient.get<BackendPost[]>(`/posts/authors/${encodeURIComponent(authorId)}`);
    return mapProfilePosts(data);
  },

  getUserFavorites: async (): Promise<FavoritePlace[]> => {
    const collections = await collectionsApi.getUserCollections();
    const details = await Promise.all(collections.map((item) => collectionsApi.getCollection(item.id)));
    const unique = new Map<string, FavoritePlace>();
    details.flatMap((collection) => collection.places).forEach((place) => {
      unique.set(String(place.id), {
        ...place,
        category: { ...place.category, icon: place.category.icon ?? 'location' },
        cover_photo_url: place.cover_photo_url,
        price_range: place.price_range ?? 0,
        is_favorited: true,
        favorited_at: place.added_at,
        is_priority: place.is_priority ?? false,
      });
    });
    return [...unique.values()];
  },

  getUserEvents: async (): Promise<EventParticipation[]> => {
    const { data } = await apiClient.get<BackendEvent[]>('/events/me');
    return data.map((event) => ({
      id: event.id,
      event: {
        id: event.id,
        title: event.title,
        description: event.description,
        cover_image_url: null,
        place: {
          id: event.placeId,
          name: event.locationName ?? 'Lieu non renseigné',
          city: '',
        },
        organizer: {
          id: event.id,
          username: '',
          display_name: '',
          avatar_url: null,
          is_verified: false,
        },
        start_date: event.startAt,
        end_date: event.endAt,
        max_participants: event.capacity,
        current_participants: event.registeredCount,
        participants: [],
        price: null,
        visibility: 'public',
        allow_strangers: true,
        status: event.status.toLowerCase() as EventParticipation['event']['status'],
        user_participation_status: 'going',
        created_at: event.createdAt,
      },
      status: 'confirmed',
      participants: [],
      participants_count: event.registeredCount,
      total_participants: event.registeredCount,
      joined_at: event.createdAt,
    }));
  },

  getUserReservations: async (page = 0, size = 20): Promise<SpringPage<Reservation>> => {
    const { data } = await apiClient.get<SpringPage<BackendBooking>>('/bookings/me', { params: { page, size } });
    return { ...data, content: data.content.map(mapReservation) };
  },

  cancelUserReservation: async (id: string, reason: string, idempotencyKey = createIdempotencyKey()): Promise<Reservation> => {
    const { data } = await apiClient.post<BackendBooking>(`/bookings/${encodeURIComponent(id)}/cancel`, { reason }, {
      headers: { 'Idempotency-Key': idempotencyKey },
    });
    return mapReservation(data);
  },

  getUserReviews: async (): Promise<UserReview[]> => {
    const userId = await secureStore.get(secureStore.KEYS.USER_ID);
    if (!userId) return [];
    const { data } = await apiClient.get<BackendReview[]>(
      `/interactions/users/${encodeURIComponent(userId)}/reviews`,
    );
    return data.map((review) => ({
      id: review.id,
      place: emptyPlace(review.placeId, 'Lieu non renseigné'),
      rating: review.rating,
      comment: review.comment,
      created_at: review.createdAt,
      helpful_count: 0,
    }));
  },

  getProfileStats: async (): Promise<ProfileStats> => {
    /*
     * P4. Les « j'aime » reçus, lus chez interaction-service.
     *
     * <p>Deux requêtes, pas une : les abonnements vivent chez user-service et les
     * j'aime chez interaction-service. Elles partent EN PARALLÈLE, donc la
     * latence reste celle de la plus lente, et un échec du total des j'aime ne
     * fait pas tomber les deux autres chiffres — la statistique affiche alors un
     * tiret, ce qui est honnête, plutôt qu'un zéro, qui serait faux.</p>
     */
    const [{ data: stats }, likesReceived] = await Promise.all([
      apiClient.get<BackendStats>('/users/social/stats'),
      apiGet<{ userId: string; likesReceived: number }>('/interactions/me/likes-received')
        .then((response) => response.likesReceived)
        .catch(() => null),
    ]);
    const result = {
      // The canonical profile-post query owns this count. Keeping it out of
      // social stats prevents a second competing GET /posts/me request.
      publications_count: 0,
      followers_count: stats.followersCount,
      following_count: stats.followingCount,
      likes_received_count: likesReceived,
    };
    return result;
  },
};

/** Maps posts using one batch request and intentionally has no N+1 fallback. */
/**
 * La taille d'un lot de resumes d'interactions (C3 M5).
 *
 * <p>Exactement la borne du serveur : `@Size(max = 50)` sur
 * `PostSummariesRequest.postIds`. Les deux doivent rester egales ; si le serveur
 * la change, c'est ici qu'il faut suivre.</p>
 */
const SUMMARIES_BATCH_SIZE = 50;

/**
 * L'adresse de la vignette d'une case de la grille (C3 M4.3).
 *
 * <p><strong>Les deux defauts corriges.</strong></p>
 *
 * <p>1. Pour une VIDEO sans vignette, l'ancien repli donnait `attachment.url` --
 * l'original. La grille le passait alors a un `<Image>`, qui ne sait pas rendre
 * une video : la case restait vide, sans erreur a rattraper, et sur un reseau
 * mobile la tentative telechargeait quelques megaoctets pour rien. Une video sans
 * vignette rend maintenant une chaine vide, et la grille affiche sa case neutre a
 * l'icone « play ».</p>
 *
 * <p>2. Quand la resolution des medias a echoue -- un seul `GET /media/batch` en
 * echec et aucun media n'est resolu -- l'ancien dernier repli etait
 * `mediaContentUrl`, c'est-a-dire l'ORIGINAL. Pour une publication video, le meme
 * probleme ; pour une photo, plusieurs megaoctets par case. C'est desormais
 * `mediaThumbnailUrl`, un JPEG de ~36 kio, et un 404 y est franc : la grille
 * bascule sur sa case neutre au lieu d'attendre.</p>
 *
 * <p>Ce qui n'est PAS une cause : l'echec de `POST /interactions/posts/summaries`.
 * Il est rattrape plus haut et ne coute que les compteurs -- l'image ne depend pas
 * de lui. C'est la regle de C3 M4.2, et elle etait deja tenue.</p>
 */
function gridPreviewUrl(attachment: MediaAttachment | undefined, firstMediaId: string | null): string {
  if (attachment?.thumbnail_url) return attachment.thumbnail_url;
  // Une video n'a pas d'image a montrer sans sa vignette : la case neutre le dit.
  if (attachment) return attachment.type === 'video' ? '' : attachment.url;
  // Media non resolu : la VIGNETTE, jamais l'original. Un 404 y est franc, et la
  // grille bascule alors sur sa case neutre.
  return firstMediaId ? mediaThumbnailUrl(firstMediaId) : '';
}

export async function mapProfilePosts(posts: BackendPost[], savedPostIds: ReadonlySet<string> = new Set()): Promise<UserPublication[]> {
  const mediaIds = [...new Set(posts.flatMap((post) => post.mediaIds ?? []).map(String).filter(Boolean))];
  traceProfileRuntime('PROFILE_MEDIA_BATCH_REQUEST', { flow: 'profile', postCount: posts.length, uniqueMediaCount: mediaIds.length });
  let mediaById = new Map<string, MediaAttachment>();
  if (mediaIds.length) {
    try {
      mediaById = await getMediaAttachments(mediaIds);
    } catch (error) {
      traceProfileRuntime('PROFILE_MEDIA_RESOLUTION_ERROR', { flow: 'profile', request: 'batch', errorType: error instanceof Error ? error.name : 'UnknownError' });
    }
  }
  traceProfileRuntime('PROFILE_MEDIA_BATCH_RESPONSE', { flow: 'profile', requestedCount: mediaIds.length, resolvedCount: mediaById.size });
  const summariesByPostId = new Map<string, BackendInteractionSummary>();
  if (posts.length) {
    try {
      // C3 M5. Par LOTS DE 50, et c'est la cause du 400 systematique.
      //
      // Le contrat du serveur borne la liste : `PostSummariesRequest` declare
      // `@NotEmpty @Size(max = 50) List<@NotNull UUID> postIds`
      // (`interaction-service/.../PostSummariesRequest.java:12`). Le mobile
      // envoyait TOUS les identifiants de la page : des la cinquante-et-uniememe
      // publication, la validation refusait la requete entiere et le profil
      // perdait tous ses compteurs d'un coup, pas seulement ceux du surplus.
      //
      // Le decoupage, et non une borne cote serveur relachee : 50 est une
      // decision du serveur -- `InteractionQueryService.summaries` tronque lui
      // aussi a 50 -- et la relacher ferait grossir une requete de lecture sans
      // limite. Les lots partent en parallele, et un lot en echec ne coute que
      // ses propres compteurs.
      const batches: string[][] = [];
      for (let index = 0; index < posts.length; index += SUMMARIES_BATCH_SIZE) {
        batches.push(posts.slice(index, index + SUMMARIES_BATCH_SIZE).map((post) => String(post.id)));
      }
      const results = await Promise.allSettled(batches.map((postIds) =>
        apiPost<BackendInteractionSummary[]>('/interactions/posts/summaries', { postIds })));
      results.forEach((result) => {
        if (result.status !== 'fulfilled') return;
        result.value.forEach((summary) => summariesByPostId.set(String(summary.postId), summary));
      });
      const failed = results.filter((result) => result.status === 'rejected').length;
      if (failed) {
        traceProfileRuntime('PROFILE_INTERACTION_SUMMARIES_ERROR', {
          flow: 'profile', postCount: posts.length, batches: batches.length, failedBatches: failed,
          errorType: 'BatchRejected',
        });
      }
    } catch (error) {
      traceProfileRuntime('PROFILE_INTERACTION_SUMMARIES_ERROR', { flow: 'profile', postCount: posts.length, errorType: error instanceof Error ? error.name : 'UnknownError' });
    }
  }
  return posts.map((post) => {
    const firstMediaId = post.mediaIds?.[0] ?? null;
    const attachment = firstMediaId ? mediaById.get(String(firstMediaId)) : undefined;
    const hasMedia = Boolean(firstMediaId);
    const type = !hasMedia ? 'text' : (post.mediaIds?.length ?? 0) > 1 ? 'carousel' : attachment?.type ?? 'image';
    const interaction = summariesByPostId.get(String(post.id));
    traceProfileRuntime('PROFILE_POST_MEDIA_RESOLVE', { postId: post.id, mediaId: firstMediaId, found: Boolean(attachment?.url), mediaType: attachment?.type ?? 'text' });
    return {
      id: post.id,
      type,
      media_url: gridPreviewUrl(attachment, firstMediaId),
      media_id: firstMediaId,
      media_type: attachment?.type ?? null,
      caption: post.caption ?? post.content ?? null,
      likes_count: interaction?.likes ?? 0,
      views_count: interaction?.views ?? 0,
      is_saved: savedPostIds.has(String(post.id)) || interaction?.favoriteByViewer === true,
      created_at: post.createdAt,
      // C6c P3 et X3. Le statut était déjà lu par le serveur mais jamais porté
      // jusqu'à la grille : c'est lui qui en écarte les publications archivées.
      pinned: post.pinned === true,
      status: post.status ?? null,
    };
  });
}
