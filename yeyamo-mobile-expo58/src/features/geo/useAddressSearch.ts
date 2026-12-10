import { useEffect, useMemo, useRef, useState } from 'react';
import {
  createAddressSearch,
  type AddressSearch,
  type AddressSearchDeps,
  type AddressSearchState,
} from './addressSearch';

/**
 * L'enveloppe React de {@link createAddressSearch}. Toute la logique est dans le
 * moteur ; ce hook ne fait que redessiner l'écran quand l'état change.
 */
export function useAddressSearch(deps: AddressSearchDeps = {}): AddressSearchState & AddressSearch {
  const position = deps.position;
  const positionRef = useRef(position);
  positionRef.current = position;
  const search = useMemo<AddressSearch>(
    () => createAddressSearch({ ...deps, position: () => positionRef.current?.() ?? null }),
    // Un seul moteur par écran : le recréer perdrait le jeton de session en cours.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [],
  );
  const [state, setState] = useState<AddressSearchState>(() => search.getState());

  useEffect(() => {
    const unsubscribe = search.subscribe(setState);
    return () => {
      unsubscribe();
      search.dispose();
    };
  }, [search]);

  return { ...state, ...search };
}
