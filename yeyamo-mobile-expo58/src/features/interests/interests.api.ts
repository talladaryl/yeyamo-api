import { apiGet, apiPost, apiPut } from '@/services/api/client';

export type InterestProfile = {
  interestCodes: string[];
  interestsOnboardingCompleted: boolean;
};

/**
 * L'anti-rebond de l'appel d'activité (T2-A 7.3).
 *
 * <p>Le même que le plancher du serveur, qui n'écrit pas plus d'une fois par
 * minute (`yeyamo.user.activity-throttle-seconds`, plancher 60 s). Envoyer plus
 * souvent ne change rien à la donnée et ne fait que du bruit.</p>
 */
const ACTIVITY_INTERVAL_MS = 60_000;

/** Quand le dernier appel d'activité est réellement parti. */
let lastActivitySentAt = 0;

/**
 * Remet le compteur à zéro. Appelé au changement de compte, et par le harnais.
 *
 * <p>Sans cela, se connecter avec un second compte dans la minute qui suit
 * n'enverrait aucune activité pour lui.</p>
 */
export function resetActivityThrottle(): void {
  lastActivitySentAt = 0;
}

export const interestsApi = {
  get: () => apiGet<InterestProfile>('/users/me'),
  save: (categoryCodes: string[], completeOnboarding: boolean) => apiPut<InterestProfile>('/users/me/interests', { categoryCodes, completeOnboarding }),
  /**
   * Note l'activité du compte (T2-A 7.3).
   *
   * <p><strong>Deux appels partaient à quelques millisecondes d'intervalle</strong> :
   * l'effet de montage de `src/app/_layout.tsx` en envoyait un, et l'écouteur
   * `AppState` qu'il installe juste après en envoyait un second dès le premier
   * `active`. Côté serveur, les deux arrivaient dans la même transaction
   * concurrente et le second échouait en
   * `ObjectOptimisticLockingFailureException`, rendu en 500. La cause a été
   * corrigée là-bas — l'écriture est désormais un `UPDATE` ciblé qui ne peut
   * plus entrer en conflit — et le doublon est regroupé ici, parce qu'il n'avait
   * aucune raison d'exister.</p>
   *
   * <p>Une CONNEXION part toujours : elle est rare, elle fixe `last_login_at`, et
   * la rater fausserait le rappel de réengagement.</p>
   */
  activity: async (login = false): Promise<void> => {
    const now = Date.now();
    if (!login && now - lastActivitySentAt < ACTIVITY_INTERVAL_MS) return;
    // La date est posée AVANT l'appel : deux appels simultanés ne doivent pas
    // partir tous les deux en attendant la réponse du premier.
    if (!login) lastActivitySentAt = now;
    await apiPost<void>(`/users/me/activity?login=${login}`);
  },
};
