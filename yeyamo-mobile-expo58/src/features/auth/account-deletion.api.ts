import { isAxiosError } from 'axios';
import { apiPost } from '@/services/api/client';
import type { AuthResponse } from './types';
import type { AppApiError } from '@/types/api.types';

/** Les cinq raisons que l'ecran propose. Facultatif, jamais bloquant. */
export type DeletionReason =
  | 'NOT_USEFUL'
  | 'PRIVACY'
  | 'TOO_MANY_NOTIFICATIONS'
  | 'OTHER_ACCOUNT'
  | 'OTHER';

export const DELETION_REASONS: { value: DeletionReason; label: string }[] = [
  { value: 'NOT_USEFUL', label: "L'application ne me sert pas" },
  { value: 'PRIVACY', label: 'Je ne souhaite plus y laisser mes données' },
  { value: 'TOO_MANY_NOTIFICATIONS', label: 'Trop de notifications' },
  { value: 'OTHER_ACCOUNT', label: "J'ai un autre compte" },
  { value: 'OTHER', label: 'Autre raison' },
];

/** `POST /auth/account/deletion/request` : 202 avec les deux echeances. */
export type DeletionCodeSent = {
  expiresAt: string;
  resendAvailableAt: string;
};

/** `POST /auth/account/deletion/confirm` : 200 avec la date d'effacement. */
export type DeletionConfirmed = {
  scheduledDeletionAt: string;
};

/**
 * Ce que le corps d'un 403 ACCOUNT_PENDING_DELETION porte en plus.
 *
 * <p>Le normaliseur generique ({@code src/services/api/errors.ts}) ramene
 * toute erreur a une forme fixe et laisse donc tomber ces deux champs. Plutot
 * que d'elargir cette forme pour un seul cas, {@link readPendingDeletion} les
 * lit directement sur la reponse.</p>
 */
export type PendingDeletionDetails = {
  scheduledDeletionAt: string | null;
  reactivationToken: string;
};

export const accountDeletionApi = {
  /** Envoie un code a six chiffres a l'adresse e-mail du compte. */
  requestCode: () => apiPost<DeletionCodeSent>('/auth/account/deletion/request'),

  /** Desactive le compte immediatement et programme l'effacement. */
  confirm: (code: string, reason: DeletionReason | null) =>
    apiPost<DeletionConfirmed>('/auth/account/deletion/confirm', {
      code,
      reason: reason ?? null,
    }),

  /**
   * Annule une suppression en cours et ouvre une session.
   *
   * <p>Route publique : la personne n'a plus de session a ce moment-la, et le
   * jeton a usage unique est la preuve qu'elle vient de prouver qu'elle
   * connait son mot de passe.</p>
   */
  reactivate: (reactivationToken: string) =>
    apiPost<AuthResponse>('/auth/account/reactivate', { reactivationToken }),
};

/**
 * Lit le jeton de reactivation sur un echec de connexion, s'il y en a un.
 *
 * <p>Accepte les deux formes : l'erreur normalisee par le client partage, qui
 * est ce que l'ecran de connexion recoit, et l'erreur Axios brute, pour un
 * appel qui contournerait le client. Rend {@code null} pour tout autre echec,
 * ce qui laisse l'ecran afficher son message habituel.</p>
 */
export function readPendingDeletion(error: unknown): PendingDeletionDetails | null {
  const normalized = (error as AppApiError | null | undefined)?.accountDeletion;
  if (normalized?.reactivationToken) return normalized;
  if (!isAxiosError(error)) return null;
  const body = error.response?.data as Record<string, unknown> | undefined;
  if (!body || body.code !== 'ACCOUNT_PENDING_DELETION') return null;
  const token = typeof body.reactivationToken === 'string' ? body.reactivationToken.trim() : '';
  if (!token) return null;
  const scheduled = typeof body.scheduledDeletionAt === 'string' ? body.scheduledDeletionAt : null;
  return { scheduledDeletionAt: scheduled, reactivationToken: token };
}

/**
 * Le nombre d'essais restants, lu sur un 400 DELETION_CODE_INVALID.
 *
 * <p>Meme raison que {@link readPendingDeletion} : ce champ supplementaire ne
 * survit pas a la normalisation generique, et l'ecran l'affiche sous les cases
 * de saisie.</p>
 */
export function readAttemptsLeft(error: unknown): number | null {
  const normalized = (error as AppApiError | null | undefined)?.deletionAttemptsLeft;
  if (typeof normalized === 'number') return normalized;
  if (!isAxiosError(error)) return null;
  const body = error.response?.data as Record<string, unknown> | undefined;
  if (!body || body.code !== 'DELETION_CODE_INVALID') return null;
  return typeof body.attemptsLeft === 'number' ? body.attemptsLeft : null;
}
