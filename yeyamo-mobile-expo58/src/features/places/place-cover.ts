import type { themeColors } from '@/constants/theme';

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

/** L'icône de chaque catégorie, reprise de la migration V9 de place-service. */
const CATEGORY_ICONS: Record<string, { icon: string; label: string }> = {
  hotel: { icon: 'bed', label: 'Hôtel' },
  restaurant: { icon: 'restaurant', label: 'Restaurant' },
  culture: { icon: 'color-palette', label: 'Lieu culturel' },
  loisir: { icon: 'sparkles', label: 'Lieu de loisir' },
  commerce: { icon: 'storefront', label: 'Commerce' },
  nature: { icon: 'leaf', label: 'Site naturel' },
};

/** Ce qu'on affiche faute d'image : jamais rien, jamais un cadre vide. */
export function placeCoverFallback(
  categoryCode: string | null | undefined,
  colors: ThemeColors,
): PlaceCoverFallback {
  const key = typeof categoryCode === 'string' ? categoryCode.trim().toLowerCase() : '';
  const match = CATEGORY_ICONS[key];
  return {
    icon: match?.icon ?? 'location-outline',
    backgroundColor: colors.elevated,
    iconColor: colors.textMuted,
    accessibilityLabel: match ? `${match.label}, sans photo` : 'Lieu, sans photo',
  };
}

/**
 * Le nom lisible d'une catégorie (D2).
 *
 * <p>La carte affiche « Hôtel · Yaoundé », et non « hotel » : le code vient de la
 * base, il n'est pas écrit pour être lu. Une catégorie inconnue ne rend rien —
 * mieux vaut la seule localité qu'un code technique affiché à l'utilisateur.</p>
 */
export function categoryLabel(categoryCode: string | null | undefined): string {
  const key = typeof categoryCode === 'string' ? categoryCode.trim().toLowerCase() : '';
  return CATEGORY_ICONS[key]?.label ?? '';
}

/** Les catégories qui ont leur propre visuel : sert au harnais et au sélecteur. */
export const COVERED_CATEGORIES = Object.keys(CATEGORY_ICONS);
