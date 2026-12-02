import { useCallback, useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';

import { useAppIsActive } from '@/hooks/useAppIsActive';
import { useAuthStore } from '@/features/auth/auth.store';
import { syncPartnerRole } from '@/features/auth/partner-role.sync';

/**
 * Déclenche le rafraîchissement du rôle `PARTNER` quand il le faut (R2-022).
 *
 * <p>Trois déclencheurs, une seule fonction :</p>
 * <ol>
 *   <li><strong>à l'ouverture de l'espace partenaire</strong> — le hook est monté par
 *       l'écran, donc son premier effet suffit ;</li>
 *   <li><strong>au retour au premier plan</strong>, par `useAppIsActive` — c'est le cas le
 *       plus fréquent : l'approbation arrive pendant que l'application est en arrière-plan ;</li>
 *   <li><strong>à la réception d'une notification</strong> de décision, en appelant la
 *       fonction rendue par ce hook.</li>
 * </ol>
 *
 * <p>Après un rafraîchissement, les requêtes du profil partenaire et de son statut sont
 * invalidées : l'écran affiche le nouveau statut <strong>sans geste de l'utilisateur</strong>.</p>
 *
 * <p>Aucune boucle. Le verrou partagé du client HTTP empêche deux rafraîchissements
 * simultanés, et `attempted` empêche qu'un même déclencheur reparte en boucle si le rôle
 * n'est toujours pas là — l'approbation peut encore être en route dans Kafka.</p>
 */
export function usePartnerRoleSync(partnerStatus: string | null | undefined) {
  const client = useQueryClient();
  const appIsActive = useAppIsActive();
  const isBackendSession = useAuthStore((state) => state.sessionMode === 'backend');

  /**
   * Les statuts déjà tentés, pour ne pas reprendre au prochain rendu.
   *
   * <p>Une référence et non un état : la changer ne doit pas provoquer de rendu, et sa
   * valeur ne décide d'aucun affichage.</p>
   */
  const attempted = useRef<Set<string>>(new Set());

  const sync = useCallback(async () => {
    // En mode démonstration, il n'y a ni jeton réel ni rafraîchissement possible.
    if (!isBackendSession || !partnerStatus) return;
    const key = `${partnerStatus}:${appIsActive}`;
    if (attempted.current.has(key)) return;
    attempted.current.add(key);

    const outcome = await syncPartnerRole(partnerStatus);
    if (outcome !== 'refreshed') return;

    // Mise à jour ciblée : le profil partenaire et son statut, rien d'autre. Le Feed
    // et les listes n'ont aucune raison d'être rechargés parce qu'un rôle a changé.
    await Promise.all([
      client.invalidateQueries({ queryKey: ['partner', 'backend', 'profile'] }),
      client.invalidateQueries({ queryKey: ['partner', 'backend', 'status'] }),
    ]);
  }, [appIsActive, client, isBackendSession, partnerStatus]);

  // Déclencheurs 1 et 2 : le montage de l'écran, et chaque retour au premier plan.
  useEffect(() => {
    if (!appIsActive) return;
    void sync();
  }, [appIsActive, sync]);

  /**
   * Déclencheur 3 : à appeler quand une notification de décision arrive, au premier plan
   * comme à l'ouverture depuis la notification.
   *
   * <p>Oublie les tentatives précédentes : une notification est une information neuve du
   * serveur, elle mérite un nouvel essai même si le statut n'a pas changé de valeur.</p>
   */
  const syncAfterPartnerDecision = useCallback(() => {
    attempted.current.clear();
    void sync();
  }, [sync]);

  return { syncAfterPartnerDecision };
}
