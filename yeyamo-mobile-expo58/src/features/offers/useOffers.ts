import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import type { SpringPage } from '@/services/api/contracts';
import { offersApi } from './offers.api';
import type {
  CancellationOutcome,
  MyBooking,
  OfferKind,
  PublicOffer,
} from './offers.types';

export const offerKeys = {
  all: ['offers'] as const,
  list: (kind: OfferKind | null) => ['offers', kind ?? 'all'] as const,
  detail: (offerId: string) => ['offer', offerId] as const,
  booking: (bookingId: string) => ['booking', bookingId] as const,
};

/** Les offres publiées, par page. */
export function usePublicOffers(kind: OfferKind | null) {
  return useInfiniteQuery({
    queryKey: offerKeys.list(kind),
    initialPageParam: 0,
    queryFn: ({ pageParam }) => offersApi.list(kind, Number(pageParam), 20),
    getNextPageParam: (last) => (last.last ? undefined : last.number + 1),
    staleTime: 60_000,
  });
}

/**
 * Les offres publiées d'un lieu (T2-B 3.1).
 *
 * <p>La fiche d'un lieu n'avait aucun moyen de les montrer : `GET /offers`
 * n'acceptait que le type d'offre.</p>
 */
export function usePlaceOffers(placeId: string | undefined) {
  return useQuery({
    queryKey: [...offerKeys.all, 'by-place', placeId ?? ''],
    enabled: Boolean(placeId),
    staleTime: 60_000,
    queryFn: () => offersApi.list(null, 0, 10, placeId),
  });
}

export function usePublicOffer(offerId: string) {
  return useQuery<PublicOffer>({
    queryKey: offerKeys.detail(offerId),
    queryFn: () => offersApi.detail(offerId),
    enabled: Boolean(offerId),
    // Les places restantes bougent : court, mais pas de rechargement continu.
    staleTime: 15_000,
  });
}

/**
 * Réserve, puis répercute le résultat là où il se lit.
 *
 * <p>La réservation créée est écrite dans son propre cache : l'écran de suivi l'affiche
 * sans second appel. Deux caches sont en revanche rechargés, et seulement eux : le
 * détail de l'offre, dont les places restantes viennent de changer, et la liste
 * « Mes réservations », à laquelle il manque une ligne qu'on ne peut pas fabriquer ici
 * — elle est servie dans la forme héritée de `profile.api.ts`, pas dans celle du
 * serveur.</p>
 */
export function useBookOffer(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: offersApi.book,
    onSuccess: (booking) => {
      client.setQueryData(offerKeys.booking(booking.id), booking);
      void client.invalidateQueries({ queryKey: offerKeys.detail(offerId) });
      void client.invalidateQueries({ queryKey: ['reservations', 'backend'] });
    },
  });
}

/**
 * Suit une réservation dont le paiement n'est pas tranché.
 *
 * <p>Même rythme que le parcours des billets : cinq secondes, et seulement quand
 * l'écran le demande.</p>
 */
export function useBookingStatus(bookingId: string, shouldPoll: boolean) {
  return useQuery<MyBooking>({
    queryKey: offerKeys.booking(bookingId),
    queryFn: () => offersApi.booking(bookingId),
    enabled: Boolean(bookingId),
    refetchInterval: shouldPoll ? 5_000 : false,
  });
}

export function useMyBooking(bookingId: string) {
  return useQuery<MyBooking>({
    queryKey: offerKeys.booking(bookingId),
    queryFn: () => offersApi.booking(bookingId),
    enabled: Boolean(bookingId),
  });
}

/** Le contenu du QR, demandé seulement pour une réservation confirmée. */
export function useBookingQr(bookingId: string) {
  return useQuery({
    queryKey: ['booking-qr', bookingId] as const,
    queryFn: () => offersApi.qr(bookingId),
    enabled: Boolean(bookingId),
    staleTime: 60_000,
  });
}

/**
 * Annule une réservation d'offre et répercute la réponse du serveur.
 *
 * <p>La réponse ne porte pas une réservation complète mais la décision
 * (`CancellationOutcome`) : les trois champs qu'elle apporte sont écrits sur la
 * réservation en cache, et rien d'autre n'est inventé.</p>
 */
export function useCancelOfferBooking(bookingId: string) {
  const client = useQueryClient();
  return useMutation<CancellationOutcome, unknown, string>({
    mutationFn: (reason: string) => offersApi.cancel(bookingId, reason),
    onSuccess: (outcome) => {
      applyOutcome(client, bookingId, outcome);
    },
  });
}

/**
 * Écrit la décision du serveur là où la réservation se lit : son détail, et la ligne
 * correspondante de « Mes réservations ».
 *
 * <p>Aucune invalidation : les trois champs que l'annulation change sont connus, donc
 * écrits. La liste est servie dans la forme héritée (`Reservation`, états en
 * minuscules), ce qui explique la conversion.</p>
 */
function applyOutcome(client: QueryClient, bookingId: string, outcome: CancellationOutcome) {
  client.setQueryData<MyBooking>(offerKeys.booking(bookingId), (current) => (current
    ? {
      ...current,
      status: outcome.status,
      paymentStatus: outcome.paymentStatus,
      amountRetained: outcome.amountRetained,
    }
    : current));

  const legacyStatus = outcome.status.toLowerCase();
  client.setQueriesData<{ pages: SpringPage<LegacyReservationRow>[]; pageParams: unknown[] }>(
    { queryKey: ['reservations'] },
    (current) => (current
      ? {
        ...current,
        pages: current.pages.map((page) => ({
          ...page,
          content: page.content.map((item) => (String(item.id) === bookingId
            ? { ...item, status: legacyStatus, payment_status: outcome.paymentStatus }
            : item)),
        })),
      }
      : current),
  );
}

/**
 * Ce que cette mise à jour touche d'une ligne de la liste héritée.
 *
 * <p>Volontairement partiel : le reste de la ligne n'a pas changé, et le décrire ici en
 * entier ferait de ce fichier un second domicile pour le type `Reservation`.</p>
 */
interface LegacyReservationRow {
  id: string | number;
  status: string;
  payment_status?: string | null;
}
