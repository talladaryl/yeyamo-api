import { refreshAccessTokenNow } from '@/services/api/client';
import { secureStore } from '@/services/storage/secure-store';

import { refreshIfPartnerRoleStale, type PartnerRoleRefresh } from './partner-role';

/**
 * La forme câblée de {@link refreshIfPartnerRoleStale} (R2-022).
 *
 * <p>Séparée de la logique pour que `partner-role.ts` n'importe rien et reste testable
 * sous `node` seul : ce fichier-ci tire axios et le magasin sécurisé, qui ne s'exécutent
 * que dans l'application.</p>
 *
 * <p>`refreshAccessTokenNow` partage le **verrou existant** du client HTTP
 * (`getRefreshPromise`), celui du nouvel essai sur 401 : deux appels concurrents
 * n'émettent qu'une requête, et aucun second verrou n'est créé.</p>
 */
export async function syncPartnerRole(
  partnerStatus: string | null | undefined,
  onRefreshed?: (nextToken: string) => void | Promise<void>,
): Promise<PartnerRoleRefresh> {
  const token = await secureStore.get(secureStore.KEYS.AUTH_TOKEN);
  return refreshIfPartnerRoleStale({
    token,
    partnerStatus,
    refresh: refreshAccessTokenNow,
    onRefreshed,
  });
}
