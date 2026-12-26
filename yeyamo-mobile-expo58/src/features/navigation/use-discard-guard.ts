import { useCallback, useEffect, useRef } from 'react';
import { Alert, BackHandler, Platform } from 'react-native';

/**
 * Empêche le bouton RETOUR MATÉRIEL d'Android de jeter une saisie en cours.
 *
 * <p><strong>Ce que cela ferme.</strong> `BackHandler` n'était utilisé nulle part
 * dans le dépôt : sur Android, le bouton retour du téléphone — ou le geste de
 * balayage depuis le bord — quittait l'écran de création **sans un mot**, et tout
 * ce qui n'était pas encore enregistré disparaissait. Les flèches de retour des
 * écrans, elles, demandaient confirmation ; le bouton du système, non. Deux
 * comportements pour un même geste.</p>
 *
 * <p><strong>Ce que ce crochet ne fait pas.</strong> Il n'intercepte rien quand
 * il n'y a rien à perdre : si `hasUnsavedWork` est faux, le retour se comporte
 * exactement comme avant. Et il ne touche jamais iOS, qui n'a pas de bouton
 * matériel — `BackHandler` y est inerte, mais la garde est explicite pour que la
 * lecture ne laisse aucun doute.</p>
 *
 * <p><strong>Pourquoi une référence.</strong> L'abonnement est posé une seule
 * fois ; la décision, elle, est relue à chaque appui. Sans cela, un abonnement
 * serait retiré et reposé à chaque frappe — et c'est précisément ce genre de
 * remontage qui faisait sauter le clavier en 3.2.</p>
 */
export interface DiscardGuardOptions {
  /** Vrai quand quelque chose serait perdu en quittant l'écran. */
  hasUnsavedWork: boolean;
  /** Le titre de la demande de confirmation. */
  title?: string;
  /** La phrase qui dit ce qui sera perdu. */
  message?: string;
  /** Ce qu'on fait quand la personne confirme qu'elle abandonne. */
  onDiscard: () => void;
  /** Faux pour désactiver la garde, par exemple pendant un envoi. */
  enabled?: boolean;
}

export const DISCARD_TITLE = 'Abandonner cette saisie ?';
export const DISCARD_MESSAGE = 'Ce que vous avez saisi n’est pas encore enregistré et sera perdu.';

export function useDiscardGuard({
  hasUnsavedWork,
  title = DISCARD_TITLE,
  message = DISCARD_MESSAGE,
  onDiscard,
  enabled = true,
}: DiscardGuardOptions): () => boolean {
  const state = useRef({ hasUnsavedWork, title, message, onDiscard, enabled });
  state.current = { hasUnsavedWork, title, message, onDiscard, enabled };

  /**
   * Rend vrai quand la garde a pris la main — c'est le contrat de
   * `BackHandler` : vrai signifie « l'événement est traité, ne quitte pas ».
   *
   * <p>Exporté pour que la flèche de retour de l'écran puisse poser la MÊME
   * question que le bouton du système : un seul geste, une seule phrase.</p>
   */
  const guard = useCallback(() => {
    const current = state.current;
    if (!current.enabled || !current.hasUnsavedWork) return false;
    Alert.alert(current.title, current.message, [
      { text: 'Continuer la saisie', style: 'cancel' },
      { text: 'Abandonner', style: 'destructive', onPress: current.onDiscard },
    ]);
    return true;
  }, []);

  useEffect(() => {
    if (Platform.OS !== 'android') return undefined;
    const subscription = BackHandler.addEventListener('hardwareBackPress', guard);
    return () => subscription.remove();
  }, [guard]);

  return guard;
}
