import type { themeColors } from '@/constants/theme';
import type { AppLanguage } from '@/features/language/language.mapping';
import { translateIn } from '@/features/language/translate';
import { useLanguageStore } from '@/features/language/language.store';

/*
 * `place-cover.ts` est appele depuis des composants ET depuis des fonctions
 * pures. La langue reste un PARAMETRE -- c'est elle que le composant passe --
 * et la lecture du store n'est qu'un repli, pour les appels qui n'en passent
 * pas encore. Meme raison que pour `errors.ts` : aucun crochet ici.
 */
function currentAppLanguage(): AppLanguage {
  return useLanguageStore.getState().language;
}

/**
 * Ce qu'on montre d'un lieu quand il n'a pas d'image (3b.2 c, décision D2).
 *
 * <p><strong>Pourquoi un repli par CATÉGORIE.</strong> Les cinq lieux publiés en
 * production n'ont aucune image, et la carte d'Explorer affichait pour tous la
 * même épingle grise : rien ne distinguait un hôtel d'un restaurant. Un repli qui
 * porte l'icône de la catégorie dit au moins de quoi il s'agit, et il est
 * immédiat — aucune image à charger.</p>
 *
 * <p><strong>Les six catégories sont celles du serveur</strong>, telles que
 * `place-service/V9__seed_core_place_categories.sql` les sème : `hotel`,
 * `restaurant`, `culture`, `loisir`, `commerce`, `nature`. Leur icône est celle
 * que la migration leur donne, pour que le repli et le sélecteur de catégorie
 * parlent de la même chose. Une catégorie inconnue — ou absente — retombe sur
 * l'épingle, qui reste juste pour un lieu.</p>
 *
 * <p><strong>Design.</strong> Un fond PLAT, pris dans les jetons du thème : ni
 * dégradé, ni image de remplacement téléchargée, ni emoji. La teinte vient de
 * `elevated`, la même que les autres surfaces vides de l'application.</p>
 */

type ThemeColors = typeof themeColors.light | typeof themeColors.dark;

export interface PlaceCoverFallback {
  /** Le nom de l'icône, dans la famille Ionicons déjà utilisée par les cartes. */
  icon: string;
  /** La couleur de fond, prise dans les jetons du thème. */
  backgroundColor: string;
  /** La couleur de l'icône. */
  iconColor: string;
  /** Ce qu'un lecteur d'écran annonce à la place de l'image. */
  accessibilityLabel: string;
}

/**
 * L'icône de chaque catégorie, reprise de la migration V9 de place-service.
 *
 * <p><strong>T2b.1.</strong> Le LIBELLÉ a quitté cette carte : il vivait ici en
 * français, donc il ne pouvait pas changer de langue. Il est désormais au
 * dictionnaire, sous `places.categories.<slug>`, et c'est le SLUG qui sert de
 * clé — jamais le nom français, qui n'est qu'un affichage parmi deux.</p>
 */
const CATEGORY_ICONS: Record<string, { icon: string }> = {
  hotel: { icon: 'bed' },
  restaurant: { icon: 'restaurant' },
  culture: { icon: 'color-palette' },
  loisir: { icon: 'sparkles' },
  commerce: { icon: 'storefront' },
  nature: { icon: 'leaf' },
};

/**
 * Ce qu'une catégorie peut être à l'appel : un code nu, ou l'objet du serveur.
 *
 * <p>Les deux existent dans le code : la carte d'un lieu ne connaît que
 * `place.category`, une chaîne ; le rail de l'Explorer reçoit l'objet complet,
 * avec son nom. L'objet est préférable, parce qu'il porte le REPLI -- le nom du
 * serveur, à afficher quand le code est inconnu du mobile.</p>
 */
export type CategoryLike =
  | string
  | { slug?: string | null; code?: string | null; id?: string | number | null; name?: string | null; label?: string | null }
  | null
  | undefined;

/** Le code stable d'une catégorie, quelle que soit la forme reçue. */
function categoryCodeOf(category: CategoryLike): string {
  if (typeof category === 'string') return category.trim().toLowerCase();
  if (!category) return '';
  const brut = category.slug ?? category.code ?? (typeof category.id === 'string' ? category.id : '');
  return typeof brut === 'string' ? brut.trim().toLowerCase() : '';
}

/** Le nom que le serveur donne, s'il en donne un. */
function serverName(category: CategoryLike): string {
  if (typeof category === 'string' || !category) return '';
  return (category.name ?? category.label ?? '').trim();
}

/** Ce qu'on affiche faute d'image : jamais rien, jamais un cadre vide. */
export function placeCoverFallback(
  categoryCode: CategoryLike,
  colors: ThemeColors,
  language?: AppLanguage,
): PlaceCoverFallback {
  const l = language ?? currentAppLanguage();
  const key = categoryCodeOf(categoryCode);
  const match = CATEGORY_ICONS[key];
  return {
    icon: match?.icon ?? 'location-outline',
    backgroundColor: colors.elevated,
    iconColor: colors.textMuted,
    accessibilityLabel: match
      ? translateIn(l, 'places.withoutPhoto', { category: categoryLabel(categoryCode, l) })
      : translateIn(l, 'places.placeWithoutPhoto'),
  };
}

/**
 * Le nom lisible d'une catégorie, dans la langue de l'interface (D2, T2b.1).
 *
 * <p>La carte affiche « Hôtel · Yaoundé » et « Hotel · Yaoundé », jamais
 * « hotel » : le code vient de la base, il n'est pas écrit pour être lu.</p>
 *
 * <p><strong>La traduction part du CODE, jamais du libellé français.</strong>
 * Comparer « Hôtel » pour décider d'afficher « Hotel » serait doublement
 * fragile : le nom du serveur peut être corrigé par un administrateur, et il
 * change déjà de casse et d'accent selon la saisie. Le slug, lui, est unique en
 * base et ne bouge pas.</p>
 *
 * <p><strong>Le repli est le nom du SERVEUR</strong>, pour un code que le mobile
 * ne connaît pas encore : une catégorie ajoutée en base s'affichera telle que le
 * serveur la nomme, et non pas vide. Faute de nom -- un code nu --, la chaîne
 * reste vide : mieux vaut la seule localité qu'un code technique affiché.</p>
 */
export function categoryLabel(category: CategoryLike, language?: AppLanguage): string {
  const code = categoryCodeOf(category);
  if (code && code in CATEGORY_ICONS) {
    return translateIn(language ?? currentAppLanguage(), `places.categories.${code}`);
  }
  return serverName(category);
}

/** Les catégories qui ont leur propre visuel : sert au harnais et au sélecteur. */
export const COVERED_CATEGORIES = Object.keys(CATEGORY_ICONS);
