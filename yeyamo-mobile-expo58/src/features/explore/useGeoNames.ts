import { useCallback, useMemo } from 'react';
import { useRegions } from '@/features/explore/useExplore';
import { useCountries } from '@/features/country/country.hooks';

/**
 * Des NOMS lisibles pour un code de région et un code de pays (F1.5, preuve P4).
 *
 * <p><strong>Ce qu'on lisait à l'écran.</strong> La carte « Pour vous » affichait
 * « Yaoundé 1 · 02 · CM » : elle collait bout à bout la ville, le CODE de région
 * et le CODE de pays. « 02 » et « CM » ne veulent rien dire pour la personne qui
 * cherche où sortir.</p>
 *
 * <p><strong>D'où viennent les noms.</strong> Des deux listes que l'application
 * charge déjà : `useRegions` (`GET /regions`, avec `code` et `name`) et
 * `useCountries` (`GET /countries`, idem). Aucune requête nouvelle n'est
 * introduite ; ces deux listes sont partagées et gardées par react-query.</p>
 *
 * <p><strong>Un code n'est JAMAIS affiché en repli.</strong> Tant que la liste
 * n'est pas chargée, ou si le code est inconnu, la fonction rend `null` et
 * l'appelant omet simplement le segment. C'est la règle de F1.5 : jamais le
 * code. Mieux vaut « Yaoundé 1 » seul que « Yaoundé 1 · 02 ».</p>
 *
 * <p>La comparaison ignore la casse et les espaces : les codes arrivent écrits
 * de plusieurs façons selon le service qui les rend.</p>
 */
export function useGeoNames(): {
  regionName: (code?: string | null) => string | null;
  countryName: (code?: string | null) => string | null;
  /** « Yaoundé 1 · Centre · Cameroun », sans segment vide ni code. */
  locationLabel: (parts: { city?: string | null; regionCode?: string | null; countryCode?: string | null }) => string;
} {
  const regions = useRegions().data;
  const countries = useCountries().data;

  const regionsByCode = useMemo(() => {
    const index = new Map<string, string>();
    for (const region of regions ?? []) {
      if (region.code && region.name) index.set(normalize(region.code), region.name);
    }
    return index;
  }, [regions]);

  const countriesByCode = useMemo(() => {
    const index = new Map<string, string>();
    for (const country of countries ?? []) {
      if (country.code && country.name) index.set(normalize(country.code), country.name);
    }
    return index;
  }, [countries]);

  const regionName = useCallback(
    (code?: string | null) => (code ? regionsByCode.get(normalize(code)) ?? null : null),
    [regionsByCode],
  );
  const countryName = useCallback(
    (code?: string | null) => (code ? countriesByCode.get(normalize(code)) ?? null : null),
    [countriesByCode],
  );

  const locationLabel = useCallback(
    ({ city, regionCode, countryCode }: { city?: string | null; regionCode?: string | null; countryCode?: string | null }) =>
      [city, regionName(regionCode), countryName(countryCode)]
        .map((part) => part?.trim())
        .filter((part): part is string => Boolean(part))
        .join(' · '),
    [countryName, regionName],
  );

  return { regionName, countryName, locationLabel };
}

function normalize(code: string): string {
  return code.trim().toUpperCase();
}
