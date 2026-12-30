import { useAuthStore } from './auth.store';

/**
 * F6.4 b. La seule condition sous laquelle une requête de compte a le droit de
 * partir.
 *
 * <p><strong>La cause racine du journal du 29/12.</strong> La porte posée par
 * C3 M6 fait bien son travail : `REQUEST_BLOCKED_AFTER_LOGOUT` est tracé, et
 * aucune requête authentifiée n'atteint le réseau. Mais bloquer n'est pas
 * arrêter. Les requêtes de l'écran de profil — `/posts/me`,
 * `/users/social/stats`, `/interactions/me/likes-received` — ne portaient
 * AUCUNE condition `enabled`. Après une déconnexion il se passe ceci, dans cet
 * ordre :</p>
 *
 * <ol>
 *   <li>`clearAuth()` met `user` à nul ;</li>
 *   <li>la clé de chaque requête, qui contient `String(userId ?? 'anonymous')`,
 *       CHANGE — c'est donc une requête neuve, sans données en cache ;</li>
 *   <li>l'écran de profil est encore monté, donc elle part aussitôt ;</li>
 *   <li>la porte la refuse, l'erreur remonte, et les deux tentatives par défaut
 *       la relancent — d'où une requête toutes les 1 à 3 secondes.</li>
 * </ol>
 *
 * <p>Vider le cache ne pouvait rien y faire : il n'y avait rien à vider. Et
 * annuler ce qui était en vol non plus, puisque ce qui part est postérieur à
 * l'annulation. Il fallait DÉSACTIVER ces requêtes, et c'est ce que cette garde
 * fait, en un seul endroit pour qu'aucune ne soit oubliée.</p>
 *
 * <p>Le mode démonstration reste autorisé : ses réponses sont locales et ne
 * touchent jamais le réseau. `isHydrated` évite le creux du premier rendu, où
 * la session existe mais n'est pas encore relue du magasin sécurisé — sans lui,
 * chaque démarrage désactiverait puis réactiverait toutes les requêtes.</p>
 */
export function useAccountQueriesEnabled(): boolean {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
  return isDemo || (isHydrated && isAuthenticated);
}
