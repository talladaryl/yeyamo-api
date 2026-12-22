/**
 * CP 1.2 — la garde d'ecran de la lecture.
 *
 * <p>A part de {@link ./usePlayback} parce qu'il importe expo-router : seuls les
 * ECRANS en ont besoin, et un composant d'affichage ne doit pas trainer tout le
 * routeur derriere lui.</p>
 */
import { useCallback, useEffect, useMemo, useState } from 'react';
import { useFocusEffect } from 'expo-router';
import { useAppIsActive } from '@/hooks/useAppIsActive';
import { videoPlayback, type PlaybackTarget } from './playback';

/**
 * Vrai tant que l'ecran courant peut faire jouer un media.
 *
 * <p>Deux conditions, et elles vont toujours ensemble : les onglets
 * d'expo-router restent MONTES quand on en change, donc sans garde de focus un
 * lecteur du fil continue de jouer depuis un autre onglet ; et une application
 * passee en arriere-plan ne perd pas le focus de navigation, donc `AppState`
 * est indispensable en plus.</p>
 *
 * <p>Les feuilles et modales ne changent pas d'ecran : `useFocusEffect` ne les
 * voit pas. L'appelant les ajoute lui-meme, via `isCovered`.</p>
 */
export type PlaybackGate = {
  /** L'ecran porte le focus de la navigation. */
  isScreenFocused: boolean;
  /** L'application est au premier plan. */
  appIsActive: boolean;
  /** Les deux a la fois : la forme courte, quand rien d'autre n'entre en jeu. */
  active: boolean;
};

export function usePlaybackGate(): PlaybackGate {
  const [isScreenFocused, setIsScreenFocused] = useState(true);
  useFocusEffect(useCallback(() => {
    setIsScreenFocused(true);
    return () => setIsScreenFocused(false);
  }, []));
  const appIsActive = useAppIsActive();
  return useMemo(
    () => ({ isScreenFocused, appIsActive, active: isScreenFocused && appIsActive }),
    [appIsActive, isScreenFocused],
  );
}


/**
 * Inscrit un lecteur que l'UTILISATEUR commande lui-meme.
 *
 * <p>Pour les apercus de creation et l'audio de prononciation : des commandes
 * natives les demarrent, le controleur ne les lance donc jamais. Il les arrete
 * en revanche a la perte de focus, au passage en arriere-plan, au demontage, et
 * des qu'un autre lecteur reclame la lecture.</p>
 */
export function usePausableMediaPlayback(key: string, player: PlaybackTarget | null | undefined): void {
  const { active: screenActive } = usePlaybackGate();

  useEffect(() => {
    if (!player) return undefined;
    videoPlayback.register(key, player);
    return () => videoPlayback.unregister(key);
  }, [key, player]);

  useEffect(() => {
    if (!player || screenActive) return;
    videoPlayback.release(key);
  }, [key, player, screenActive]);
}
