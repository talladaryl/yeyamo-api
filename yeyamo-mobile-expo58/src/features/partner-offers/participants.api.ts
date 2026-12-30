import { apiGet, apiPost } from '@/services/api/client';
import { createIdempotencyKey } from '@/services/api/contracts';
import type { CheckInResult, SlotParticipant } from './partner-offers.types';

/**
 * Les participants d'un créneau, et leur présence.
 *
 * <p>Le serveur résout les **noms affichés** chez user-service avec le jeton de
 * l'appelant et ne rend jamais l'identifiant du compte ; quand il ne peut pas, il rend
 * « Client » suivi des quatre derniers caractères de la référence. L'application
 * n'a donc rien à résoudre ni à masquer elle-même.</p>
 */
export const participantsApi = {
  list: (slotId: string) =>
    apiGet<SlotParticipant[]>(`/booking-management/slots/${slotId}/participants`),

  /**
   * « Présent » ou « Absent ».
   *
   * <p>`PRESENT` à partir de deux heures avant le début, `NO_SHOW` seulement après la
   * tolérance de retard — c'est `noShowAllowed` du serveur qui décide de l'affichage
   * du bouton, jamais un calcul local.</p>
   */
  markAttendance: (bookingId: string, status: 'PRESENT' | 'NO_SHOW') =>
    apiPost<SlotParticipant>(`/bookings/${bookingId}/attendance`, { status }),

  /**
   * Contrôle à l'entrée, par le partenaire propriétaire de l'offre.
   *
   * <p>**La clé de tentative est obligatoire** (F3.2) : la route l'exige en
   * en-tête, et le service la redemande. Sans elle, deux lectures du même QR —
   * ce que fait une caméra qui relit le code pendant que la réponse arrive —
   * comptaient deux entrées. Une clé par geste, pas par QR : le même groupe peut
   * donc entrer en deux fois, volontairement.</p>
   *
   * @param people combien de personnes entrent maintenant ; `null` fait entrer
   *     tout ce qui reste, comme avant
   */
  checkIn: (token: string, slotId: string | null, people: number | null = null,
      idempotencyKey = createIdempotencyKey()) =>
    apiPost<CheckInResult>('/bookings/check-in', { token, slotId, people }, {
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
};
