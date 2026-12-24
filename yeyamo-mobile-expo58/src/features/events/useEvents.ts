import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { useCountryStore } from '@/features/country/country.store';
import type { EntityId } from '@/types/api.types';
import { mockEvents } from './mockData';
import { eventsApi } from './events.api';

/**
 * Les événements à venir, du pays du compte (T2-B 4.1).
 *
 * <p>UNE source pour le rail « Événements à venir » ET pour le filtre
 * « Événements » d'Explorer : le filtre lisait auparavant l'index de découverte,
 * qui ne contient aucun document `EVENT`, d'où « aucun événement » pendant que le
 * rail en affichait. Le pays entre dans la clé de cache : changer de pays
 * recharge la liste.</p>
 */
export function useUpcomingEvents() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const countryCode = useCountryStore((state) => state.selectedCountryCode ?? undefined);
  return useQuery({
    queryKey: ['events', isDemo ? 'demo' : 'backend', 'upcoming', countryCode ?? 'all'],
    queryFn: () => isDemo ? Promise.resolve(mockEvents) : eventsApi.upcoming(countryCode),
  });
}

export function useMyOrganizedEvents() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['events', isDemo ? 'demo' : 'backend', 'organized', 'me'],
    queryFn: () => isDemo
      ? Promise.resolve(mockEvents)
      : eventsApi.organizedByMe().then((page) => page.content),
  });
}

export function useEventDetail(eventId: EntityId) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['events', isDemo ? 'demo' : 'backend', eventId],
    enabled: Boolean(eventId),
    queryFn: () => isDemo
      ? Promise.resolve(mockEvents.find((event) => String(event.id) === String(eventId)) ?? mockEvents[0])
      : eventsApi.detail(eventId),
    // Les 3 tentatives par defaut de React Query s'appliquaient aussi a un 403
    // `EVENT_PRIVATE` et a un 404, ou elles ne peuvent rien changer : elles ne
    // retardaient que l'affichage du bon message (cf. RAPPORT_15 D3).
    retry: (failureCount, error) => (error.status ?? 0) >= 500 && failureCount < 2,
  });
}

export function useEventRegistration(eventId: EntityId) {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: async (registered: boolean) => {
      if (isDemo) return;
      if (registered) await eventsApi.unregister(eventId);
      else await eventsApi.register(eventId);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['events'] });
    },
  });
}
