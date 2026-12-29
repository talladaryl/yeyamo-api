import { useEffect, useState } from 'react';
import { Image as RNImage } from 'react-native';

/**
 * Les dimensions d'un média, mesurées par le CLIENT (F1.1).
 *
 * <p><strong>Pourquoi elle existe.</strong> `mediaFrame` pose le cadre à partir
 * des dimensions rendues par media-service. Quand elles manquent -- un média
 * téléversé avant que media-service ne les enregistre, ou une offre dont
 * booking-service ne les relaie pas -- le cadre retombait sur le repli 4:5 et y
 * restait : un panorama gardait un cadre portrait, avec de grandes bandes vides
 * en haut et en bas. C'est exactement la preuve P2 (« Visite Foumban »).</p>
 *
 * <p><strong>Ce qu'elle ne fait pas.</strong> Elle ne télécharge pas l'image :
 * `Image.getSize` lit l'en-tête du fichier, et rend immédiatement pour un média
 * déjà en cache. Elle n'est appelée que lorsque le serveur n'a rien transmis,
 * donc jamais sur le chemin courant.</p>
 *
 * <p><strong>Pas de saut vers le haut.</strong> Le repli 4:5 est aussi la borne
 * la plus haute de `mediaFrame` : la mesure ne peut donc qu'élargir le cadre --
 * le rendre plus court --, jamais l'allonger. La page ne remonte pas sous le
 * doigt pendant la lecture.</p>
 *
 * <p>Un échec de mesure n'est pas une erreur : le repli reste affiché, et rien
 * n'est journalisé -- l'adresse d'un média est une donnée de la personne.</p>
 *
 * @param uri l'adresse à mesurer, ou `null` pour ne rien faire
 * @param enabled faux quand le serveur a déjà donné les dimensions
 */
export function useMeasuredMediaSize(
  uri: string | null | undefined,
  enabled: boolean,
): { width: number; height: number } | null {
  const [size, setSize] = useState<{ width: number; height: number } | null>(null);

  useEffect(() => {
    if (!enabled || !uri) {
      // Le serveur sait : on oublie toute mesure precedente, sans quoi un media
      // recycle garderait les dimensions du precedent.
      setSize(null);
      return;
    }
    let cancelled = false;
    RNImage.getSize(
      uri,
      (width, height) => {
        if (cancelled) return;
        // Les memes garde-fous que `mediaFrame` : une valeur absurde ne vaut pas
        // mieux qu'une valeur absente.
        if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) return;
        setSize({ width, height });
      },
      () => {
        // Mesure impossible : le repli reste, et c'est un affichage valable.
        if (!cancelled) setSize(null);
      },
    );
    return () => {
      cancelled = true;
    };
  }, [uri, enabled]);

  return size;
}
