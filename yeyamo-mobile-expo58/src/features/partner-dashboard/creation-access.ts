/**
 * CP 2.2 — la memoire de session du droit de creer.
 *
 * <p>Constat : avec un compte partenaire APPROUVE, l'ecran de creation d'une
 * publication perdait le media choisi et refermait le clavier des qu'on touchait
 * la legende.</p>
 *
 * <p>Cause : `(create)/_layout.tsx` rend `<Stack>` <strong>ou</strong> un autre
 * arbre, selon `canCreate`. Or `canCreate` depend de `tokenHasPartnerRole(token)`,
 * et le jeton d'acces se renouvelle sur n'importe quel 401 -- il vit trente
 * minutes. Un jeton renouvele qui revient SANS le role `PARTNER` -- le cas d'un
 * partenaire tout juste approuve, dont le role remonte par Kafka -- faisait
 * repasser `canCreate` a faux, et le layout remplacait son navigateur. Tous les
 * ecrans de creation montes etaient alors detruits, avec leur etat.</p>
 *
 * <p>Correction : le droit est evalue une fois par session. Une fois ACCORDE, il
 * le reste jusqu'a la fin de la session ; la revalidation continue en arriere-plan
 * et ne demonte plus rien.</p>
 *
 * <p><strong>Ce que ce cache ne fait pas.</strong> Il ne memorise jamais un refus,
 * et ne transforme donc jamais un refus en acces : un partenaire non approuve est
 * refuse exactement comme avant. Il ne cree aucun droit non plus -- le serveur
 * reste seul juge, `PartnerCreationGuard` repond toujours 403 a qui n'y a pas
 * droit. Il empeche seulement qu'un acces deja accorde soit retire sous les pieds
 * de quelqu'un en train d'ecrire.</p>
 *
 * <p>Aucune dependance : ce fichier s'execute sous `node` seul, donc le harnais
 * le verifie directement.</p>
 */

/** La session a laquelle un acces accorde appartient. */
let grantedFor: string | null = null;

/**
 * L'identite de session, telle que le garde doit la lire.
 *
 * <p>Le mode est compris : une session de demonstration et une session reelle du
 * meme compte ne partagent pas leur droit.</p>
 */
export function sessionIdentity(
  authUserId: string | null | undefined,
  sessionMode: string | null | undefined,
): string | null {
  if (!authUserId) return null;
  return `${sessionMode ?? 'unknown'}:${authUserId}`;
}

/** Retient que cette session a le droit de creer. */
export function rememberCreationGrant(identity: string | null): void {
  if (!identity) return;
  grantedFor = identity;
}

/** Vrai si CETTE session s'est deja vu accorder le droit de creer. */
export function hasCreationGrant(identity: string | null): boolean {
  return identity !== null && grantedFor === identity;
}

/**
 * Oublie l'acces accorde. A appeler a la deconnexion.
 *
 * <p>Un changement de compte est deja couvert par l'identite de session : le
 * nouveau compte ne retrouve pas le droit de l'ancien, meme sans cet appel.</p>
 */
export function forgetCreationGrant(): void {
  grantedFor = null;
}
