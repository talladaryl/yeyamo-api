import { documentFor, useKycRequirements, usePartnerDocuments } from './usePartnerDossier';
import { currentKind, expectedSides } from './partner-documents.api';
import { usePartnerProfile } from './usePartnerDashboard';

/** Les etats dans lesquels le dossier attend encore une piece d'identite. */
const AWAITING_IDENTITY = new Set(['DRAFT', 'NEEDS_INFO', 'REQUIRES_CHANGES']);

/**
 * Le dossier partenaire attend-il encore une piece d'identite ?
 *
 * <p>C2 F1. Avant cette correction, un partenaire pouvait terminer son inscription
 * et utiliser l'espace partenaire sans avoir jamais envoye sa piece : la
 * redirection vers le dossier posee par `verify-code.tsx` etait ecrasee par le
 * garde de navigation de `_layout.tsx`, qui envoyait d'abord sur les centres
 * d'interet puis sur le fil. Ce verrou le ramene a l'etape 5 tant que les faces
 * exigees manquent.</p>
 *
 * <p>`required` ne vaut vrai que sur une reponse serveur complete : tant qu'une
 * requete est en vol, ou si elle echoue, rien n'est bloque. Un verrou qui se
 * declenche sur une absence de reponse enfermerait le partenaire hors de son
 * espace des la premiere coupure reseau -- exactement le defaut corrige en C1 S2.</p>
 *
 * <p>`enabled` evite d'interroger `/partners/me` pour un compte explorateur,
 * qui n'a pas de dossier : le menu du profil est ouvert par tout le monde.</p>
 */
export function usePartnerIdentityGate(enabled: boolean): { required: boolean; isResolved: boolean } {
  const profileQuery = usePartnerProfile(enabled);
  const profile = enabled ? profileQuery.data : undefined;
  const documentsQuery = usePartnerDocuments(enabled && Boolean(profile));
  const requirementsQuery = useKycRequirements(profile?.primaryCountryCode, profile?.businessType);

  const resolved = Boolean(profile) && documentsQuery.isSuccess && requirementsQuery.isSuccess;
  if (!resolved || !profile) return { required: false, isResolved: false };
  if (!AWAITING_IDENTITY.has(String(profile.status))) return { required: false, isResolved: true };

  const documents = documentsQuery.data ?? [];
  const kind = currentKind(documents);
  // Aucun type choisi : la piece n'a jamais ete commencee.
  if (!kind) return { required: true, isResolved: true };
  const sides = expectedSides(requirementsQuery.data, kind);
  const complete = sides.length > 0 && sides.every((side) => documentFor(documents, kind, side));
  return { required: !complete, isResolved: true };
}
