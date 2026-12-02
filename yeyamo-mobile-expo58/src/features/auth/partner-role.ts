/**
 * Le rôle `PARTNER` n'entre dans le jeton d'accès qu'au **rafraîchissement** (R2-022).
 *
 * <p>auth-service ajoute le rôle en consommant `partner.approved`, et `AuthService.refresh`
 * relit les rôles en base avant de signer le nouveau jeton. Une reconnexion n'est donc pas
 * nécessaire — mais le mobile ne rafraîchissait que sur une réponse 401, et le jeton d'accès
 * vit **trente minutes** (`jwt.access-token-expiration=1800000`).</p>
 *
 * <p>Conséquence avant cette correction : un partenaire approuvé pendant qu'il utilisait
 * l'application recevait la notification « dossier approuvé », ouvrait son espace partenaire,
 * et se faisait refuser — jusqu'à une demi-heure.</p>
 *
 * <p><strong>Ce fichier n'importe rien.</strong> Ni client HTTP, ni magasin sécurisé, ni
 * React. C'est délibéré : son test (`partner-role.test.mts`) s'exécute alors sous `node`
 * seul, sans axios ni module natif. Le câblage vit dans `partner-role.sync.ts`.</p>
 */

/** Le rôle que l'approbation accorde. Même valeur que `Roles.PARTNER` d'auth-service. */
const PARTNER_ROLE = 'PARTNER';

/** Les statuts pour lesquels le rôle `PARTNER` doit être présent dans le jeton. */
const ROLE_EXPECTED_FOR = new Set(['APPROVED', 'SUSPENDED']);

/** Ce qu'une tentative de rafraîchissement a produit. */
export type PartnerRoleRefresh = 'refreshed' | 'not-needed' | 'failed';

/**
 * Lit la revendication `roles` d'un jeton d'accès.
 *
 * <p>Même décodage que `isAccessTokenExpired` dans le client HTTP : découpe sur les points,
 * base64url vers base64, `atob`. Aucune dépendance nouvelle, et aucune vérification de
 * signature — c'est inutile ici, le jeton vient de notre propre stockage sécurisé et n'est
 * lu que pour décider s'il faut le renouveler.</p>
 *
 * <p>Un jeton illisible rend un tableau vide, donc « pas de rôle » : la conséquence est un
 * rafraîchissement de trop, jamais un refus de trop.</p>
 */
export function rolesFromToken(token: string | null | undefined): string[] {
  const payload = token?.split('.')[1];
  if (!payload) return [];
  try {
    const normalized = payload
      .replace(/-/g, '+')
      .replace(/_/g, '/')
      .padEnd(Math.ceil(payload.length / 4) * 4, '=');
    const claims = JSON.parse(globalThis.atob(normalized)) as { roles?: unknown };
    if (!Array.isArray(claims.roles)) return [];
    return claims.roles.filter((role): role is string => typeof role === 'string');
  } catch {
    return [];
  }
}

/** Vrai si le jeton porte déjà le rôle `PARTNER`. */
export function tokenHasPartnerRole(token: string | null | undefined): boolean {
  // `ROLE_PARTNER` autant que `PARTNER` : auth-service pose `PARTNER` dans la
  // revendication, Spring Security prefixe a la lecture. Accepter les deux evite
  // qu'un changement de convention cote serveur declenche un rafraichissement sans
  // fin.
  return rolesFromToken(token).some((role) => role === PARTNER_ROLE || role === 'ROLE_' + PARTNER_ROLE);
}

/**
 * Rafraîchit le jeton si, et seulement si, le rôle `PARTNER` y manque alors que le statut
 * du dossier l'exige.
 *
 * <p>Fonction **pure de ses effets de bord injectés** : le jeton, le statut, le
 * rafraîchissement et l'invalidation du cache sont tous passés en paramètres. C'est ce qui
 * la rend testable sans monter de client HTTP ni de magasin sécurisé.</p>
 *
 * <p>Aucune boucle : un seul appel par déclencheur. Si le rafraîchissement rend encore un
 * jeton sans `PARTNER` — l'approbation n'est pas encore traversée par Kafka — rien n'est
 * réessayé avant le prochain déclencheur.</p>
 *
 * @param token le jeton d'accès courant
 * @param partnerStatus le statut du dossier, tel que le serveur le rend
 * @param refresh renvoie le nouveau jeton ; doit partager le verrou du client HTTP
 * @param onRefreshed appelé une seule fois après un rafraîchissement réussi
 */
export async function refreshIfPartnerRoleStale({
  token,
  partnerStatus,
  refresh,
  onRefreshed,
}: {
  token: string | null | undefined;
  partnerStatus: string | null | undefined;
  refresh: () => Promise<string>;
  onRefreshed?: (nextToken: string) => void | Promise<void>;
}): Promise<PartnerRoleRefresh> {
  if (!token) return 'not-needed';
  if (!partnerStatus || !ROLE_EXPECTED_FOR.has(partnerStatus)) return 'not-needed';
  if (tokenHasPartnerRole(token)) return 'not-needed';

  try {
    const next = await refresh();
    await onRefreshed?.(next);
    return 'refreshed';
  } catch {
    // Un echec n'est pas montre a la personne : elle n'a rien demande. Le
    // prochain declencheur -- retour au premier plan, notification, ouverture de
    // l'espace partenaire -- retentera.
    return 'failed';
  }
}
