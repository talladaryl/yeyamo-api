/**
 * CP 1.2 — les branchements React de la regle de lecture.
 *
 * <p>La decision elle-meme est dans {@link ./playback} ; ici on ne fait que la
 * relier au cycle de vie d'un composant. Ce fichier n'importe volontairement
 * PAS expo-router : il est tire par des composants d'affichage comme le
 * carrousel, et la garde d'ecran vit a part, dans {@link ./usePlaybackGate}.</p>
 */
import { useEffect } from 'react';
import { videoPlayback, type PlaybackTarget } from './playback';

/**
 * Inscrit un lecteur au controleur et lui applique la decision.
 *
 * <p>Le demontage met en pause puis desinscrit : aucun lecteur orphelin ne
 * continue a jouer. L'etat muet/non muet n'est jamais touche ici — il appartient
 * a l'utilisateur et survit donc a toute pause.</p>
 *
 * @param key identifiant stable de cet emplacement de lecture
 * @param player le lecteur, ou null quand il n'y en a pas encore
 * @param play la decision rendue par {@link shouldVideoPlay}
 */
export function useExclusiveVideoPlayback(
  key: string,
  player: PlaybackTarget | null | undefined,
  play: boolean,
): void {
  // L'inscription d'abord : l'effet de decision, declare ensuite, s'execute
  // apres celui-ci, donc le lecteur est toujours connu quand on le reclame.
  useEffect(() => {
    if (!player) return undefined;
    videoPlayback.register(key, player);
    return () => videoPlayback.unregister(key);
  }, [key, player]);

  useEffect(() => {
    if (!player) return;
    if (play) videoPlayback.claim(key);
    else videoPlayback.release(key);
  }, [key, play, player]);
}
