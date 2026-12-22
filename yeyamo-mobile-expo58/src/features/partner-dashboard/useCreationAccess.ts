import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerAccess } from './usePartnerAccess';
import { hasCreationGrant, rememberCreationGrant, sessionIdentity } from './creation-access';

/**
 * Le droit de CREER quoi que ce soit (C5 K1).
 *
 * <p><strong>Decision de Daryl.</strong> Un compte partenaire est un compte PRO :
 * tant que son dossier n'est pas `APPROVED`, il ne cree rien -- ni publication, ni
 * story, ni sortie, ni lieu, ni offre, ni evenement. Un explorateur, lui, cree
 * librement.</p>
 *
 * <p>Ce garde REMPLACE la decision de C3 M1.4, qui laissait un partenaire en
 * attente publier « comme un explorateur ». C'est ce qui produisait le defaut
 * mesure : depuis le profil, « Creer une publication » ouvrait le parcours de
 * creation alors que le bouton « + » affichait bien l'ecran d'attente. Deux
 * entrees, deux reponses differentes -- parce que chacune decidait pour
 * elle-meme. Il n'y a plus qu'une regle, et un seul endroit ou elle vit.</p>
 */
export interface CreationAccess {
  /** Vrai tant que le statut du dossier n'est pas connu. */
  isLoading: boolean;
  /** Vrai pour un explorateur, et pour un partenaire APPROVED portant le role. */
  canCreate: boolean;
  /** Pourquoi, quand c'est refuse. Sert a choisir le message affiche. */
  reason: 'ALLOWED' | 'PARTNER_PENDING' | 'PARTNER_INCOMPLETE'
        | 'PARTNER_REJECTED' | 'PARTNER_SUSPENDED';
}

/** Les statuts qui attendent encore quelque chose du partenaire. */
const INCOMPLETE = new Set(['DRAFT', 'NEEDS_INFO', 'REQUIRES_CHANGES']);

export function useCreationAccess(): CreationAccess {
  const isPartner = useAuthStore((state) => state.user?.user_type === 'partner');
  const authUserId = useAuthStore((state) => (state.user?.id ? String(state.user.id) : null));
  const sessionMode = useAuthStore((state) => state.sessionMode);
  // `enabled` : un explorateur ne declenche aucun `GET /partners/me`, qui ne
  // pourrait rendre que 404.
  const access = usePartnerAccess(isPartner);

  if (!isPartner) return { isLoading: false, canCreate: true, reason: 'ALLOWED' };

  const identity = sessionIdentity(authUserId, sessionMode);
  if (access.canUsePartnerFeatures) {
    rememberCreationGrant(identity);
    return { isLoading: false, canCreate: true, reason: 'ALLOWED' };
  }

  /**
   * CP 2.2. Un acces DEJA accorde pendant cette session ne se retire pas.
   *
   * <p>`canUsePartnerFeatures` exige le role `PARTNER` dans le jeton d'acces, et
   * ce jeton se renouvelle sur n'importe quel 401. Un renouvellement qui revient
   * sans le role -- l'approbation remonte par Kafka, elle peut etre en retard --
   * faisait repasser ce garde a faux, et `(create)/_layout` remplacait alors son
   * navigateur : tous les ecrans de creation montes etaient detruits, avec le
   * media choisi et le texte en cours. La revalidation continue, mais elle ne
   * demonte plus rien.</p>
   *
   * <p><strong>Deux conditions, et c'est volontaire.</strong> Le souvenir ne vaut
   * que tant que le dossier est TOUJOURS approuve, ou que son statut est en cours
   * de relecture. Un dossier devenu `REJECTED` ou `SUSPENDED` est refuse comme
   * avant, avec son ecran d'etat et son motif : ce cache couvre le role manquant
   * dans un jeton, pas un changement de decision de l'administration.</p>
   */
  if (hasCreationGrant(identity) && (access.isLoading || access.status === 'APPROVED')) {
    return { isLoading: false, canCreate: true, reason: 'ALLOWED' };
  }

  // Pendant le chargement : refuse, mais `isLoading` le dit, et l'appelant
  // affiche une attente plutot qu'un refus. Refuser par defaut est le bon sens
  // de l'erreur -- un ecran d'attente montre a tort une seconde est sans
  // consequence, l'inverse ouvre un parcours qui echouera en 403.
  if (access.isLoading) return { isLoading: true, canCreate: false, reason: 'PARTNER_PENDING' };

  return { isLoading: false, canCreate: false, reason: reasonFor(access.status) };
}

function reasonFor(status: string | null): CreationAccess['reason'] {
  if (status === 'REJECTED') return 'PARTNER_REJECTED';
  if (status === 'SUSPENDED') return 'PARTNER_SUSPENDED';
  if (status !== null && INCOMPLETE.has(status)) return 'PARTNER_INCOMPLETE';
  // `SUBMITTED`, `UNDER_REVIEW`, `APPROVED` sans le role, un statut inconnu, ou
  // aucune reponse du serveur : dans tous ces cas la personne attend quelque
  // chose qui ne depend pas d'elle.
  return 'PARTNER_PENDING';
}
