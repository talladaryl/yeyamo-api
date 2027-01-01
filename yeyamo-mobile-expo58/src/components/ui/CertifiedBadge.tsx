import { View } from 'react-native';
import Svg, { Path } from 'react-native-svg';
import { useTypedT as useT } from '@/features/language/useT';

/**
 * Le bleu plat du badge, demandé par Daryl (CP 3.1, confirmé T2-D D1).
 *
 * <p>Une constante, et non `colors.primary` : le rouge de marque est réservé au
 * destructif, et le badge doit se lire pareil en clair comme en sombre. Aucun
 * dégradé, aucune ombre.</p>
 */
const CERTIFIED_BLUE = '#2563EB';

/**
 * Les trois tailles nommées (T2-D D1).
 *
 * <p>Avant, chaque appelant passait un nombre libre — 11, 13, 14, 15, 17, 18 —
 * et le disque valait `taille × 1.35`, soit 23 px à 17. D'où « trop grand ». Le
 * badge est désormais **légèrement plus petit** et ne prend plus qu'une de ces
 * trois valeurs, pour qu'il se ressemble partout.</p>
 */
export const CERTIFIED_BADGE_SIZES = { sm: 14, md: 16, lg: 18 } as const;

export type CertifiedBadgeSize = keyof typeof CERTIFIED_BADGE_SIZES;

/**
 * Le tracé du sceau à bords festonnés, dans un carré de 24 × 24.
 *
 * <p>Douze lobes réguliers : un cercle dont le rayon alterne entre 11 et 9,5 à
 * chaque pointe, relié par des arcs. C'est la silhouette d'une rosette — la
 * forme traditionnelle d'un sceau de certification — et non la reprise du
 * contour d'une marque : le nombre de lobes, leur profondeur et le rapport du
 * rayon intérieur sont les nôtres.</p>
 *
 * <p>Calculé une seule fois, au chargement du module : le tracé ne dépend pas de
 * la taille affichée, c'est `viewBox` qui met à l'échelle. Rien n'est recalculé
 * à chaque rendu.</p>
 */
const SEAL_PATH = (() => {
  const lobes = 12;
  const outer = 11;
  const inner = 9.4;
  const center = 12;
  const points: string[] = [];
  for (let index = 0; index < lobes * 2; index += 1) {
    const angle = (Math.PI * index) / lobes - Math.PI / 2;
    const radius = index % 2 === 0 ? outer : inner;
    const x = center + radius * Math.cos(angle);
    const y = center + radius * Math.sin(angle);
    points.push(`${index === 0 ? 'M' : 'L'}${x.toFixed(2)} ${y.toFixed(2)}`);
  }
  return `${points.join(' ')} Z`;
})();

/** La coche, centrée dans le sceau, aux mêmes 24 × 24. */
const CHECK_PATH = 'M7.6 12.2 L10.6 15.2 L16.6 9.2';

/**
 * Le badge « compte partenaire certifié » (C5 K2, redessiné en T2-D D1).
 *
 * <p>Un SEUL composant pour tous les endroits où un nom de partenaire s'affiche.
 * Un badge dessiné à la main à chaque endroit finirait par ne plus se
 * ressembler — c'est exactement ce qui s'était produit : six tailles
 * différentes, et un placement avant le nom sur l'écran de son propre profil.</p>
 *
 * <p>Distinct de {@link VerifiedBadge}, et ce n'est pas un doublon : celui-là
 * marque un compte vérifié (`is_verified`), celui-ci marque un <strong>dossier
 * partenaire approuvé</strong>. Un compte peut porter l'un, l'autre, les deux,
 * ou aucun.</p>
 *
 * <p>Sceau à bords festonnés bleu plat (#2563EB), coche blanche, sans dégradé,
 * sans ombre, sans contour. Net à 14, 16 et 18 px : le tracé est en nombres
 * entiers ou demi-entiers sur une grille de 24, donc il reste franc après mise
 * à l'échelle.</p>
 *
 * <p><strong>Placement : toujours APRÈS le nom.</strong> Ne l'appelez pas
 * directement dans un écran — utilisez `NameWithBadge`, qui garantit l'ordre.</p>
 */
export function CertifiedBadge({ size = 'md' }: { size?: CertifiedBadgeSize | number }) {
  // Une taille numérique reste acceptée le temps que les derniers appels
  // migrent ; elle est bornée aux trois valeurs nommées pour que le badge ne
  // reprenne pas six apparences.
  const t = useT();
  const pixels = typeof size === 'number' ? nearestNamedSize(size) : CERTIFIED_BADGE_SIZES[size];
  return (
    <View accessibilityRole="image" accessibilityLabel={t('ui.certifiedPartner')}>
      <Svg width={pixels} height={pixels} viewBox="0 0 24 24">
        <Path d={SEAL_PATH} fill={CERTIFIED_BLUE} />
        <Path
          d={CHECK_PATH}
          stroke="#FFFFFF"
          strokeWidth={2.4}
          strokeLinecap="round"
          strokeLinejoin="round"
          fill="none"
        />
      </Svg>
    </View>
  );
}

/** La taille nommée la plus proche d'une valeur libre. */
function nearestNamedSize(value: number): number {
  const sizes = Object.values(CERTIFIED_BADGE_SIZES);
  return sizes.reduce((closest, size) =>
    Math.abs(size - value) < Math.abs(closest - value) ? size : closest);
}
