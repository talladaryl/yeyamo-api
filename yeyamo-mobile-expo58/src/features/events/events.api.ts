import { apiDelete, apiGet, apiPost } from '@/services/api/client';
import { createIdempotencyKey, mediaContentUrl, type SpringPage } from '@/services/api/contracts';
import type { EntityId } from '@/types/api.types';
import type { Event } from './types';
import { traceCreateRuntime } from '@/features/create/create.runtime-trace';
import type { ActivityKind } from './activity-action';

interface BackendEvent {
  id: string;
  placeId: string | null;
  ownerUserId?: string;
  title: string;
  description?: string | null;
  startAt: string;
  endAt: string;
  capacity: number | null;
  registeredCount: number;
  coverMediaId?: string | null;
  /**
   * F2.2. La NATURE de la couverture : `IMAGE`, `VIDEO`, ou absente.
   *
   * <p>Absente sur une reponse d'un serveur pas encore deploye, ou sur un
   * evenement que le rattrapage n'a pas encore atteint : aucun badge n'est alors
   * affiche, ce qui est le comportement d'avant. Un badge pose a tort sur une
   * photo serait pire qu'un badge absent sur une video.</p>
   */
  coverMediaType?: string | null;
  createdAt?: string;
  locationName?: string | null;
  locationAddress?: string | null;
  locationLatitude?: number | null;
  locationLongitude?: number | null;
  visibility?: 'PUBLIC' | 'PRIVATE';
  status?: 'DRAFT' | 'PENDING' | 'PENDING_REVIEW' | 'PUBLISHED' | 'SUSPENDED' | 'REJECTED' | 'ARCHIVED' | 'CANCELLED' | 'COMPLETED';
  socialDistribution?: {
    publishToFeed: boolean;
    publishToStory: boolean;
    feedStatus?: string;
    storyStatus?: string;
    feedPostId?: string | null;
    storyId?: string | null;
  } | null;
  organizerType?: 'EXPLORER' | 'PARTNER';
  /** Sortie ou événement, posé par le serveur (T2-C 2.3). Absent d'une réponse d'avant T2-C. */
  activityKind?: ActivityKind | null;
  /** T2-C 5.1 : calculés par le serveur. Absents d'une réponse d'avant T2-C. */
  closed?: boolean | null;
  closedAt?: string | null;
  partnerId?: string | null;
  proposedPlaceStatus?: 'PENDING' | 'MATCHED' | 'VALIDATED' | 'REJECTED' | null;
  /**
   * F1.2. La galerie, dans l'ordre, position 0 = couverture.
   *
   * <p>Elle etait DEJA declaree ici, et event-service la rend depuis toujours --
   * `EventResponse.java:50`, remplie par `EventService.java:151` via `gallery()`.
   * Ce qui manquait, c'est `mapEvent` : il ne recopiait que `coverMediaId`, donc
   * la page d'un evenement ne recevait jamais qu'un seul media et
   * `MediaCarousel` rend alors sa page unique sans liste ni compteur
   * (`MediaCarousel.tsx:188`). C'est la cause du carrousel qui ne defile pas
   * (preuve P5), et elle tient a une seule ligne de recopie manquante.</p>
   */
  mediaIds?: string[];
}

export interface CreateEventInput {
  placeId?: string;
  locationName?: string;
  locationAddress?: string;
  locationLatitude?: number;
  locationLongitude?: number;
  /** Reference du lieu retenu dans la recherche d'adresse du serveur (C5 K3). */
  locationPlaceId?: string;
  title: string;
  description?: string;
  coverMediaId?: string;
  startAt: string;
  endAt: string;
  capacity: number;
  visibility?: 'PUBLIC' | 'PRIVATE';
  allowUninvitedParticipants?: boolean;
  commentsParticipantsOnly?: boolean;
  showParticipants?: boolean;
  sharingEnabled?: boolean;
  countryCode?: string;
  socialDistribution?: {
    publishToFeed: boolean;
    publishToStory: boolean;
  };
  /** Retained for existing partner creation screens; public API ignores client publishing status. */
  status?: string;
  idempotencyKey?: string;
}

/** Maps only fields returned by EventResponse/EventSummaryResponse. */
function mapEvent(event: BackendEvent): Event {
  return {
    id: event.id,
    // A custom location is not a canonical place. Keeping this undefined avoids
    // querying place-service with a display label or an event id.
    place_id: event.placeId ?? undefined,
    title: event.title,
    description: event.description ?? null,
    cover_image_url: event.coverMediaId ? mediaContentUrl(event.coverMediaId) : null,
    cover_media_id: event.coverMediaId ?? null,
    cover_media_type: event.coverMediaType ?? null,
    /*
     * F1.2. La couverture d'abord, puis le reste de la galerie, sans doublon.
     *
     * `gallery()` place deja la couverture en position 0, mais une reponse ou
     * elle manquerait -- ou la porterait deux fois -- ne doit pas produire deux
     * pages identiques dans le carrousel. Le `Set` s'en charge, et l'ordre
     * d'insertion d'un `Set` est celui de la galerie.
     */
    media_ids: [...new Set([event.coverMediaId, ...(event.mediaIds ?? [])]
      .filter((mediaId): mediaId is string => Boolean(mediaId)))],
    start_date: event.startAt,
    end_date: event.endAt,
    start_time: new Date(event.startAt).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }),
    end_time: new Date(event.endAt).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }),
    participants_count: event.registeredCount,
    max_participants: event.capacity ?? undefined,
    remaining_capacity: event.capacity == null ? undefined : Math.max(0, event.capacity - event.registeredCount),
    is_participating: false,
    price: null,
    location: event.locationName ?? null,
    address: event.locationAddress ?? null,
    latitude: event.locationLatitude ?? null,
    longitude: event.locationLongitude ?? null,
    organizer_type: event.organizerType,
    activity_kind: event.activityKind ?? null,
    closed: event.closed ?? null,
    closed_at: event.closedAt ?? null,
    organizer_auth_user_id: event.ownerUserId ?? null,
    partner_id: event.partnerId ?? null,
    proposed_place_status: event.proposedPlaceStatus ?? null,
    created_at: event.createdAt ?? event.startAt,
    status: event.status,
    social_distribution: event.socialDistribution ? {
      publishToFeed: event.socialDistribution.publishToFeed,
      publishToStory: event.socialDistribution.publishToStory,
      feedStatus: event.socialDistribution.feedStatus ?? 'NOT_REQUESTED',
      storyStatus: event.socialDistribution.storyStatus ?? 'NOT_REQUESTED',
      feedPostId: event.socialDistribution.feedPostId,
      storyId: event.socialDistribution.storyId,
    } : undefined,
  };
}

export const eventsApi = {
  createEvent: async (input: CreateEventInput) => {
    try {
      traceCreateRuntime('OUTING_CREATE_REQUEST', { flow: 'outing', hasCoverMedia: Boolean(input.coverMediaId) });
      const { idempotencyKey = createIdempotencyKey(), ...body } = input;
      const created = await apiPost<BackendEvent>('/events', {
        visibility: 'PUBLIC',
        allowUninvitedParticipants: true,
        commentsParticipantsOnly: false,
        showParticipants: true,
        sharingEnabled: true,
        ...body,
      }, { headers: { 'Idempotency-Key': idempotencyKey }, yeyamoTrace: { flow: 'outing', stage: 'OUTING_CREATE' } });
      const mapped = mapEvent(created);
      traceCreateRuntime('OUTING_CREATE_RESPONSE', { flow: 'outing', outingId: mapped.id, status: mapped.status ?? 'UNKNOWN' });
      return mapped;
    } catch (error) {
      traceCreateRuntime('OUTING_CREATE_ERROR', { flow: 'outing', errorType: error instanceof Error ? error.name : 'UnknownError' });
      throw error;
    }
  },
  /**
   * Les événements à venir du pays du compte (T2-B 4.1).
   *
   * <p>Le serveur applique LE critère, et lui seul : publié, public, non terminé
   * (`endAt >= maintenant`), et du pays demandé. Un événement sans pays reste
   * visible partout — aucun événement existant ne disparaît.</p>
   */
  upcoming: async (countryCode?: string): Promise<Event[]> =>
    (await apiGet<BackendEvent[]>('/events/upcoming', {
      params: countryCode ? { countryCode } : undefined,
    })).map(mapEvent),

  organizedByMe: async (page = 0, size = 20): Promise<SpringPage<Event>> => {
    const response = await apiGet<SpringPage<BackendEvent>>('/events/organized/me', { params: { page, size } });
    return { ...response, content: response.content.map(mapEvent) };
  },

  detail: async (eventId: EntityId): Promise<Event> => {
    const [detail, mine] = await Promise.all([
      apiGet<BackendEvent>(`/events/${eventId}`),
      apiGet<BackendEvent[]>('/events/me?limit=100').catch(() => []),
    ]);
    const event = mapEvent(detail);
    event.is_participating = mine.some((item) => item.id === detail.id);
    return event;
  },

  register: async (eventId: EntityId): Promise<Event> => {
    const event = mapEvent(await apiPost<BackendEvent>(`/events/${eventId}/register`));
    event.is_participating = true;
    return event;
  },

  unregister: async (eventId: EntityId): Promise<Event> => {
    const event = mapEvent(await apiDelete<BackendEvent>(`/events/${eventId}/unregister`));
    event.is_participating = false;
    return event;
  },

  invite: (eventId: string, userId: string) => apiPost(`/events/${eventId}/invitations`, { userId }),
};
