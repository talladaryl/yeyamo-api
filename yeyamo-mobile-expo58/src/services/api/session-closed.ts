/**
 * Le code porté par une requête authentifiée refusée après une déconnexion.
 *
 * <p>F6.4 b. Il vit dans un module à lui, qui n'importe rien, pour que
 * {@code services/query/query-client.ts} puisse le lire sans tirer tout le
 * client HTTP — et donc sans créer le cycle d'importation que ce client et le
 * service d'authentification formeraient autrement.</p>
 */
export const SESSION_CLOSED_CODE = 'SESSION_CLOSED';
