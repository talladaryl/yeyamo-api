/**
 * La recherche dans une liste de lieux (F4.2).
 *
 * <p><strong>Le constat.</strong> Les listes de zones administratives, de villes
 * et de localités se parcourent à la main : le Cameroun compte dix régions, une
 * soixantaine de départements et des centaines d'arrondissements. Sans champ de
 * recherche, trouver « Yaoundé 1 » demande de faire défiler la liste entière.</p>
 *
 * <p><strong>Insensible aux accents et à la casse.</strong> Une personne tape
 * « yaounde » au clavier latin sans accent : cela doit trouver « Yaoundé 1 ».
 * Les accents sont remplacés par une table écrite en clair, et non par
 * {@code normalize('NFD')} : la décomposition Unicode n'est pas garantie sur
 * toutes les versions de Hermes, et le reste du projet évite déjà de dépendre
 * d'`Intl` pour la même raison.</p>
 */

/** Les lettres accentuées du français et des noms de lieux camerounais. */
const FOLDED: Record<string, string> = {
  à: 'a', á: 'a', â: 'a', ä: 'a', ã: 'a', å: 'a',
  è: 'e', é: 'e', ê: 'e', ë: 'e',
  ì: 'i', í: 'i', î: 'i', ï: 'i',
  ò: 'o', ó: 'o', ô: 'o', ö: 'o', õ: 'o', ø: 'o',
  ù: 'u', ú: 'u', û: 'u', ü: 'u',
  ý: 'y', ÿ: 'y',
  ç: 'c', ñ: 'n',
  æ: 'ae', œ: 'oe', ß: 'ss',
  // Les voyelles ouvertes de l'alphabet general des langues camerounaises.
  ɛ: 'e', ɔ: 'o', ə: 'e', ŋ: 'n',
};

/**
 * Le texte comparable : minuscules, sans accent, espaces resserrés.
 *
 * <p>Les apostrophes et traits d'union deviennent des espaces, pour que
 * « nkol-eton » trouve « Nkol Eton » et inversement.</p>
 */
export function normalizeForSearch(text: string | null | undefined): string {
  if (!text) return '';
  let folded = '';
  for (const character of String(text).toLowerCase()) {
    folded += FOLDED[character] ?? character;
  }
  return folded.replace(/[’'`\-_/.]+/g, ' ').replace(/\s+/g, ' ').trim();
}

/** Vrai quand la recherche est vide, ou contenue dans le libellé. */
export function matchesSearch(label: string | null | undefined, query: string | null | undefined): boolean {
  const needle = normalizeForSearch(query);
  if (!needle) return true;
  return normalizeForSearch(label).includes(needle);
}

/**
 * La liste filtrée, dans son ordre d'origine.
 *
 * <p>L'ordre n'est jamais recalculé : le service Pays rend les zones dans un
 * ordre qui a un sens (hiérarchique, puis alphabétique), et le réordonner par
 * pertinence ferait sauter les entrées sous le doigt pendant la frappe.</p>
 */
export function filterByLabel<T extends { label: string }>(items: readonly T[],
    query: string | null | undefined): T[] {
  const needle = normalizeForSearch(query);
  if (!needle) return [...items];
  return items.filter((item) => normalizeForSearch(item.label).includes(needle));
}

/**
 * Les RÉGIONS : les zones administratives de premier niveau (F4.2).
 *
 * <p>Une région n'a pas de parent. Le service rend aussi le niveau, mais tous
 * les pays ne le numérotent pas pareil : l'absence de parent est le seul signal
 * sûr. Les zones inactives sont écartées — elles ne sont plus proposables.</p>
 */
export function regionsOf<T extends { id: string; parentId: string | null; active: boolean }>(
    areas: readonly T[]): T[] {
  return areas.filter((area) => area.active && !area.parentId);
}

/**
 * Les ARRONDISSEMENTS d'une région : ses FEUILLES, et elles seules (F4 c).
 *
 * <p><strong>Ce que la première version faisait de travers.</strong> Elle rendait
 * tout ce qui descend de la région, donc les échelons intermédiaires avec : pour
 * le Centre, « Mfoundi » — un département — apparaissait dans la même liste que
 * « Yaoundé 1 », son propre arrondissement. Une liste qui mêle un département et
 * les arrondissements qu'il contient ne se lit pas, et choisir le département
 * n'est pas choisir un arrondissement.</p>
 *
 * <p>Une FEUILLE est une zone qui n'a aucun enfant dans le référentiel du pays :
 * c'est le niveau le plus fin que le service rend, donc l'arrondissement. Le
 * critère est structurel et ne dépend d'aucune numérotation de niveau, que tous
 * les pays n'emploient pas de la même façon.</p>
 *
 * <p>Les enfants INACTIFS ne font pas d'une zone un parent : une zone dont tous
 * les enfants ont été retirés redevient une feuille, et reste donc proposable.
 * Sans cela, elle disparaîtrait des deux listes à la fois.</p>
 *
 * <p>Sans région choisie, rien n'est proposé : la liste complète ferait
 * plusieurs centaines d'entrées, ce que F4.2 cherche justement à éviter.</p>
 */
export function districtsOf<T extends { id: string; parentId: string | null; active: boolean }>(
    areas: readonly T[], regionId: string | null | undefined): T[] {
  if (!regionId) return [];
  const parents = new Map(areas.map((area) => [area.id, area.parentId] as const));
  const withActiveChildren = new Set(
    areas.filter((area) => area.active && area.parentId).map((area) => area.parentId as string),
  );
  const descends = (areaId: string): boolean => {
    let current: string | null = parents.get(areaId) ?? null;
    while (current) {
      if (current === regionId) return true;
      current = parents.get(current) ?? null;
    }
    return false;
  };
  return areas.filter((area) => area.active && descends(area.id) && !withActiveChildren.has(area.id));
}
