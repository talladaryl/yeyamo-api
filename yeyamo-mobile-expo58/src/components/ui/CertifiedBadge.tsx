import { View } from 'react-native';
import { Icon } from './Icon';

/**
 * CP 3.1. Le bleu plat du badge, demande par Daryl.
 *
 * <p>Une constante, et non `colors.primary` : le rouge de marque est reserve au
 * destructif, et le badge doit se lire pareil en clair comme en sombre. Aucun
 * degrade.</p>
 */
const CERTIFIED_BLUE = '#2563EB';

/**
 * Le badge « partenaire certifié » (C5 K2).
 *
 * <p>Un SEUL composant pour tous les endroits où un nom de partenaire s'affiche :
 * en-tête de profil, auteur d'une publication, organisateur d'une sortie, fiche
 * d'un lieu, résultats de recherche, conversations. Un badge dessiné à la main à
 * chaque endroit finirait par ne plus se ressembler.</p>
 *
 * <p>Distinct de {@link VerifiedBadge}, et ce n'est pas un doublon : celui-là
 * marque un compte vérifié (`is_verified`, coche bleue), celui-ci marque un
 * <strong>dossier partenaire approuvé</strong>. Un compte peut porter l'un, l'autre,
 * les deux, ou aucun.</p>
 *
 * <p>Cercle bleu plat (#2563EB), sans dégradé, icône Feather. La taille suit
 * celle du texte voisin : passez la taille de police, le cercle s'y adapte.</p>
 */
export function CertifiedBadge({ size = 15 }: { size?: number }) {
  // Le disque est un peu plus grand que l'icône, pour que la coche respire.
  const diameter = Math.round(size * 1.35);
  return (
    <View
      className="items-center justify-center"
      style={{
        width: diameter,
        height: diameter,
        borderRadius: diameter / 2,
        backgroundColor: CERTIFIED_BLUE,
      }}
      accessibilityRole="image"
      accessibilityLabel="Partenaire certifié"
    >
      <Icon library="feather" name="check" size={Math.round(size * 0.8)} color="#FFFFFF" />
    </View>
  );
}
