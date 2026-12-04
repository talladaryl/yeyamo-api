import { useAuthStore } from '@/features/auth/auth.store';
import { tokenHasPartnerRole } from '@/features/auth/partner-role';
import { usePartnerProfile } from './usePartnerDashboard';
import type { PartnerStatus } from './partner.api';

/**
 * Le garde unique de l'espace partenaire (C3 M1).
 *
 * <p>Decision de Daryl : un partenaire dont le dossier n'est pas `APPROVED` utilise
 * l'application comme un explorateur. L'espace partenaire ne lui montre qu'un ecran
 * d'etat, sans aucune action, jusqu'a l'approbation.</p>
 *
 * <p><strong>Deux conditions, pas une.</strong> Le statut vient du serveur
 * (`GET /api/v1/partners/me`, champ `status`), et le role `PARTNER` vient du jeton.
 * Les deux sont necessaires : apres une approbation, le statut passe a `APPROVED`
 * immediatement alors que le role n'entre dans le jeton qu'au rafraichissement
 * suivant -- jusqu'a trente minutes plus tard. Ouvrir l'espace sur le seul statut
 * donnerait des ecrans qui se remplissent de 403, ce que Daryl a mesure :
 * `GET /places/me` sept fois de suite.</p>
 *
 * <p><strong>Pourquoi `canUsePartnerFeatures` est faux pendant le chargement</strong> :
 * un ecran d'etat montre a tort pendant une seconde est sans consequence, alors que
 * l'inverse laisse partir des requetes reservees aux partenaires. En revanche il ne
 * se conclut jamais sur une panne : une erreur reseau laisse `isLoading` a faux et
 * `status` a `null`, et l'appelant affiche alors l'ecran d'etat avec « Reessayer »,
 * jamais une porte ouverte ni un ecran vide. C'est la regle de C1 S2.</p>
 */
export interface PartnerAccess {
  /** Le statut du dossier tel que le serveur le rend, ou `null` s'il est inconnu. */
  status: PartnerStatus | null;
  /** Vrai seulement si le dossier est `APPROVED` ET que le jeton porte `PARTNER`. */
  canUsePartnerFeatures: boolean;
  /** Vrai tant que la reponse du serveur n'est pas arrivee. */
  isLoading: boolean;
}

/**
 * @param enabled passer `false` pour un compte dont on sait deja qu'il n'est pas
 *   partenaire. Sans ce garde-la, chaque explorateur ouvrant le menu du profil
 *   declencherait un `GET /api/v1/partners/me` qui ne peut rendre que 404 -- le
 *   defaut corrige en C2. Desactive, le hook ne lit rien et refuse l'acces.
 */
export function usePartnerAccess(enabled = true): PartnerAccess {
  const token = useAuthStore((state) => state.token);
  // Le mode demonstration n'a pas de vrai jeton : son profil est deja `APPROVED`
  // et la verification du role le fermerait. C'est le seul cas ou le statut suffit.
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const profile = usePartnerProfile(enabled);

  if (!enabled) return { status: null, canUsePartnerFeatures: false, isLoading: false };
  const status = profile.data?.status ?? null;
  const approved = status === 'APPROVED';
  return {
    status,
    canUsePartnerFeatures: approved && (isDemo || tokenHasPartnerRole(token)),
    isLoading: profile.isPending,
  };
}
