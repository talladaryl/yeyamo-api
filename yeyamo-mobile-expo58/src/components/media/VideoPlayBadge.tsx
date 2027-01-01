import { View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { themeColors } from '@/constants/theme';
import { useTypedT as useT } from '@/features/language/useT';

/**
 * Partie 5 — le repère « ceci est une vidéo » posé sur une miniature.
 *
 * <p><strong>Pourquoi il faut un repère.</strong> La miniature d'une vidéo est une
 * image fixe, extraite vers la première seconde. Rien ne la distingue d'une photo :
 * personne ne sait qu'il y a quelque chose à regarder, et une couverture vidéo
 * soignée passe pour une photo ratée.</p>
 *
 * <p><strong>Les couleurs sont figées, pas prises au thème courant.</strong> Ce
 * badge se pose sur une IMAGE, dont on ne sait rien : elle peut être noire comme
 * blanche. Un jeton clair en thème clair disparaîtrait sur une photo de ciel. Le
 * voile sombre et l'icône claire sont donc ceux du thème sombre, quels que soient
 * les réglages — c'est la même règle que les pastilles de la visionneuse de
 * story.</p>
 *
 * <p><strong>Contraste.</strong> `themeColors.dark.overlay` est un noir à 62 %.
 * Sur une image entièrement blanche, le fond composé atteint une luminance de
 * 0,176 et l'icône claire donne <strong>5,83:1</strong> — au-dessus de 4,5:1 dans
 * le pire des cas. Sur une image sombre, le rapport ne peut que s'améliorer.</p>
 *
 * <p>Plat, sans dégradé, sans ombre portée. Le rayon est total parce que c'est un
 * disque : la règle du rayon minimal de 12 vise les rectangles.</p>
 *
 * <p><strong>L'icône vient du composant partagé, pas de Lucide.</strong> La charte
 * dit « icônes Lucide (ou celles déjà utilisées par le composant partagé) », et
 * `lucide-react-native` n'est pas installé dans l'application mobile — seul
 * `yeyamo-admin` a `lucide-react`, pour le web. L'ajouter serait une dépendance
 * nouvelle, ce qui est interdit. `Icon` sert déjà Ionicons partout ici.</p>
 */
export function VideoPlayBadge({ size = 44 }: { size?: number }) {
  const t = useT();
  return (
    <View
      pointerEvents="none"
      style={{
        position: 'absolute',
        top: '50%',
        left: '50%',
        width: size,
        height: size,
        marginTop: -size / 2,
        marginLeft: -size / 2,
        borderRadius: size / 2,
        backgroundColor: themeColors.dark.overlay,
        alignItems: 'center',
        justifyContent: 'center',
      }}
      accessible
      accessibilityRole="image"
      accessibilityLabel={t('media.video')}
    >
      {/* `play` est plein, pas `play-outline` : sur une image chargée, un
          contour se lit mal. Ionicons le centre déjà correctement dans son
          cadre, il n'y a pas de décalage optique à corriger. */}
      <Icon name="play" size={Math.round(size * 0.5)} color={themeColors.dark.text} />
    </View>
  );
}
