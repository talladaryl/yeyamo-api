import { getUserMessage } from '@/services/api/errors';
import {
  createAddressSessionToken,
  describePosition,
  resolveAddress,
  searchAddresses,
  MIN_ADDRESS_QUERY_LENGTH,
  type AddressSuggestion,
  type ResolvedAddress,
} from './geo.api';

/**
 * Le moteur de la recherche d'adresse, sans React : c'est lui que les tests
 * exercent, et le hook ne fait que l'afficher.
 *
 * <p>Trois règles tiennent le coût de la facture : rien en dessous de trois
 * caractères, une seule requête par pause de frappe (300 ms), et un jeton de
 * session unique pour toute la recherche, renouvelé seulement après un choix.</p>
 */

export const ADDRESS_SEARCH_DEBOUNCE_MS = 300;

export interface AddressSearchState {
  input: string;
  suggestions: AddressSuggestion[];
  isSearching: boolean;
  isResolving: boolean;
  /** Message prêt à afficher, déjà traduit par le catalogue d'erreurs. */
  error: string | null;
  address: ResolvedAddress | null;
  /**
   * C7 3.5. La position retenue quand l'adresse inverse a échoué.
   *
   * <p>Sans elle, un refus du fournisseur de cartes faisait perdre la position
   * que la personne venait d'autoriser : il fallait recommencer, et la sortie
   * ne pouvait pas être publiée. La position est conservée ; l'écran demande
   * alors un nom de lieu, et cela suffit à publier.</p>
   */
  manualPosition: { latitude: number; longitude: number } | null;
}

export interface AddressSearchDeps {
  search?: typeof searchAddresses;
  resolve?: typeof resolveAddress;
  describe?: typeof describePosition;
  newSession?: () => string;
  schedule?: (callback: () => void, delayMs: number) => unknown;
  cancel?: (handle: unknown) => void;
  describeError?: (error: unknown) => string;
  /** Position connue de l'utilisateur, pour orienter les résultats. */
  position?: () => { latitude: number; longitude: number } | null;
}

export interface AddressSearch {
  getState(): AddressSearchState;
  subscribe(listener: (state: AddressSearchState) => void): () => void;
  setInput(value: string): void;
  select(suggestion: AddressSuggestion): Promise<void>;
  /** « Ma position actuelle » : la position vient de l'appelant, pas d'ici. */
  useCurrentPosition(position: { latitude: number; longitude: number }): Promise<void>;
  /** « Changer » : on repart d'une recherche vierge, nouvelle session. */
  clear(): void;
  dispose(): void;
}

const EMPTY: AddressSearchState = {
  input: '',
  suggestions: [],
  isSearching: false,
  isResolving: false,
  error: null,
  address: null,
  manualPosition: null,
};

export function createAddressSearch(deps: AddressSearchDeps = {}): AddressSearch {
  const search = deps.search ?? searchAddresses;
  const resolve = deps.resolve ?? resolveAddress;
  const describe = deps.describe ?? describePosition;
  const newSession = deps.newSession ?? createAddressSessionToken;
  const schedule = deps.schedule ?? ((callback, delayMs) => setTimeout(callback, delayMs));
  const cancel = deps.cancel ?? ((handle) => clearTimeout(handle as ReturnType<typeof setTimeout>));
  const describeError = deps.describeError ?? getUserMessage;
  const position = deps.position ?? (() => null);

  let state: AddressSearchState = { ...EMPTY };
  let listeners: ((state: AddressSearchState) => void)[] = [];
  let sessionToken = newSession();
  let pending: unknown = null;
  /** Numéro de la dernière requête lancée : une réponse en retard est ignorée. */
  let requestId = 0;
  let disposed = false;

  function emit(patch: Partial<AddressSearchState>): void {
    state = { ...state, ...patch };
    listeners.forEach((listener) => listener(state));
  }

  function stopPending(): void {
    if (pending !== null) {
      cancel(pending);
      pending = null;
    }
  }

  async function run(input: string, id: number): Promise<void> {
    try {
      const suggestions = await search(input, sessionToken, position());
      if (disposed || id !== requestId) return;
      emit({ suggestions, isSearching: false, error: null });
    } catch (error) {
      if (disposed || id !== requestId) return;
      emit({ suggestions: [], isSearching: false, error: describeError(error) });
    }
  }

  return {
    getState: () => state,
    subscribe(listener) {
      listeners.push(listener);
      return () => {
        listeners = listeners.filter((entry) => entry !== listener);
      };
    },
    setInput(value) {
      stopPending();
      const trimmed = value.trim();
      if (trimmed.length < MIN_ADDRESS_QUERY_LENGTH) {
        // Une saisie trop courte ne déclenche rien et efface la liste précédente.
        requestId += 1;
        emit({ input: value, suggestions: [], isSearching: false, error: null });
        return;
      }
      emit({ input: value, isSearching: true, error: null });
      pending = schedule(() => {
        pending = null;
        requestId += 1;
        void run(trimmed, requestId);
      }, ADDRESS_SEARCH_DEBOUNCE_MS);
    },
    async select(suggestion) {
      stopPending();
      requestId += 1;
      emit({ isResolving: true, isSearching: false, error: null });
      try {
        const address = await resolve(suggestion.placeId, sessionToken);
        if (disposed) return;
        // La session est close par cette résolution : la suivante en ouvre une autre.
        sessionToken = newSession();
        emit({ address, suggestions: [], input: '', isResolving: false, error: null });
      } catch (error) {
        if (disposed) return;
        emit({ isResolving: false, error: describeError(error) });
      }
    },
    async useCurrentPosition(current) {
      stopPending();
      requestId += 1;
      emit({ isResolving: true, isSearching: false, error: null, manualPosition: null });
      try {
        const address = await describe(current.latitude, current.longitude);
        if (disposed) return;
        emit({ address, suggestions: [], input: '', isResolving: false, error: null, manualPosition: null });
      } catch (error) {
        if (disposed) return;
        // C7 3.5. L'adresse manque, pas la position : on la garde, et l'écran
        // demande un nom de lieu plutôt que de tout faire recommencer.
        emit({ isResolving: false, error: describeError(error), suggestions: [], input: '',
          manualPosition: { latitude: current.latitude, longitude: current.longitude } });
      }
    },
    clear() {
      stopPending();
      requestId += 1;
      sessionToken = newSession();
      emit({ ...EMPTY });
    },
    dispose() {
      disposed = true;
      stopPending();
      listeners = [];
    },
  };
}
