/**
 * C5 K1 — le droit de créer.
 *
 * <p>Tourne contre le VRAI `features/partner-dashboard/useCreationAccess.ts`, le
 * VRAI `usePartnerAccess.ts` et le VRAI décodeur de rôle `partner-role.ts`.
 * Seuls le magasin d'authentification et la requête du profil sont des
 * doublures.</p>
 *
 * <p>Le défaut mesuré : le bouton « + » affichait l'écran d'attente, mais
 * « Créer une publication » du profil ouvrait le parcours de création. Deux
 * entrées, deux réponses — parce que chacune décidait pour elle-même. Ce
 * harnais fige la règle unique qui les remplace.</p>
 *
 * Exécution :  node scripts/tests/_test_creation_access.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// ─── Doublures ───────────────────────────────────────────────────────────────
const session = { token: null, sessionMode: 'backend', user: null };
const profileQuery = { data: undefined, isPending: false, error: null };

registerStub('@/features/auth/auth.store', {
  __esModule: true,
  useAuthStore: (selector) => selector(session),
});
registerStub('./usePartnerDashboard', {
  __esModule: true,
  usePartnerProfile: (enabled = true) => {
    profileQuery.lastEnabled = enabled;
    return profileQuery;
  },
});

const { useCreationAccess } = require(PROJECT_ROOT + '/src/features/partner-dashboard/useCreationAccess.ts');
const { forgetCreationGrant } = require(PROJECT_ROOT + '/src/features/partner-dashboard/creation-access.ts');

const { scenario, runAll } = createRunner();

/** Un jeton d'accès de forme réelle, avec les rôles demandés. */
function tokenWith(roles) {
  const payload = Buffer.from(JSON.stringify({ sub: 'u1', roles }), 'utf8')
    .toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `eyJhbGciOiJIUzI1NiJ9.${payload}.c2lnbmF0dXJl`;
}

/**
 * Evalue le droit de creer.
 *
 * <p>CP 2.2 a ajoute une memoire de SESSION : un acces une fois accorde n'est
 * plus retire, pour que `(create)/_layout` ne demonte plus ses ecrans. Chaque
 * appel represente donc par defaut une session NEUVE, et oublie ce souvenir.
 * `keepGrant: true` garde la session precedente, pour eprouver le cache
 * lui-meme.</p>
 */
function access({ type = 'partner', status, roles = [], mode = 'backend', pending = false, keepGrant = false, id = 1 }) {
  if (!keepGrant) forgetCreationGrant();
  session.user = { id, user_type: type };
  session.token = roles === null ? null : tokenWith(roles);
  session.sessionMode = mode;
  profileQuery.data = status ? { status } : undefined;
  profileQuery.isPending = pending;
  profileQuery.lastEnabled = undefined;
  return useCreationAccess();
}

/** Les neuf statuts du serveur : `PartnerStatus.java`. */
const ALL_STATUSES = [
  'DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'NEEDS_INFO',
  'REQUIRES_CHANGES', 'APPROVED', 'REJECTED', 'SUSPENDED', 'DELETED',
];

// ─── Scénarios ───────────────────────────────────────────────────────────────
scenario('1. un explorateur cree librement, et sans interroger le serveur', (check) => {
  const result = access({ type: 'user', status: null, roles: [] });

  check('autorise', result.canCreate === true);
  check('motif ALLOWED', result.reason === 'ALLOWED', result.reason);
  check('aucune attente', result.isLoading === false);
  check('et AUCUNE requete /partners/me n\'est activee', profileQuery.lastEnabled === false,
    String(profileQuery.lastEnabled));
});

scenario('2. un partenaire APPROVED avec le role : autorise, et lui seul', (check) => {
  for (const status of ALL_STATUSES) {
    const result = access({ status, roles: ['PARTNER'] });
    const expected = status === 'APPROVED';
    check(`${status} + role -> canCreate ${expected}`, result.canCreate === expected,
      `${result.canCreate} (${result.reason})`);
    if (expected) check(`${status} : motif ALLOWED`, result.reason === 'ALLOWED', result.reason);
  }
});

scenario('3. chaque statut refuse porte le motif qui lui correspond', (check) => {
  const expectations = {
    DRAFT: 'PARTNER_INCOMPLETE',
    NEEDS_INFO: 'PARTNER_INCOMPLETE',
    REQUIRES_CHANGES: 'PARTNER_INCOMPLETE',
    SUBMITTED: 'PARTNER_PENDING',
    UNDER_REVIEW: 'PARTNER_PENDING',
    REJECTED: 'PARTNER_REJECTED',
    SUSPENDED: 'PARTNER_SUSPENDED',
    DELETED: 'PARTNER_PENDING',
  };
  for (const [status, reason] of Object.entries(expectations)) {
    const result = access({ status, roles: ['PARTNER'] });
    check(`${status} -> ${reason}`, result.reason === reason, result.reason);
    check(`${status} : refuse`, result.canCreate === false);
  }
  // Un statut inconnu du mobile -- ajoute cote serveur -- refuse, sans planter.
  const unknown = access({ status: 'ARCHIVED', roles: ['PARTNER'] });
  check('un statut inconnu refuse', unknown.canCreate === false);
  check('et porte un motif d\'attente', unknown.reason === 'PARTNER_PENDING', unknown.reason);
});

scenario('4. APPROVED sans le role dans le jeton : refuse', (check) => {
  // C'est le creux entre l'approbation et le rafraichissement du jeton, qui dure
  // jusqu'a trente minutes. Ouvrir la creation pendant ce creux donnerait un 403
  // du serveur apres que la personne a rempli le formulaire.
  const bare = access({ status: 'APPROVED', roles: [] });
  check('aucun role : refuse', bare.canCreate === false);
  check('motif d\'attente', bare.reason === 'PARTNER_PENDING', bare.reason);

  const other = access({ status: 'APPROVED', roles: ['USER', 'EDITOR'] });
  check('d\'autres roles ne suffisent pas', other.canCreate === false);

  const prefixed = access({ status: 'APPROVED', roles: ['ROLE_PARTNER'] });
  check('la forme prefixee par Spring est acceptee', prefixed.canCreate === true, prefixed.reason);

  const noToken = access({ status: 'APPROVED', roles: null });
  check('aucun jeton : refuse', noToken.canCreate === false);
});

scenario('5. pendant le chargement : refuse, mais l\'appelant le sait', (check) => {
  const loading = access({ status: null, roles: ['PARTNER'], pending: true });

  check('refuse', loading.canCreate === false);
  check('isLoading le dit', loading.isLoading === true);
  // L'appelant affiche alors une attente, pas un refus : c'est la difference
  // entre « nous verifions » et « c'est non ».
  check('motif d\'attente', loading.reason === 'PARTNER_PENDING', loading.reason);

  // Apres un echec reseau : refuse, et isLoading faux -- l'ecran d'etat propose
  // alors « Reessayer », jamais une porte ouverte.
  const failed = access({ status: null, roles: ['PARTNER'], pending: false });
  check('apres un echec : refuse', failed.canCreate === false);
  check('et isLoading faux', failed.isLoading === false);
});

scenario('7. CP 2.2 — un acces accorde ne se retire plus en pleine session', (check) => {
  // Le defaut : le jeton se renouvelle sur un 401 et peut revenir SANS le role
  // `PARTNER` -- l'approbation remonte par Kafka. Le garde repassait alors a
  // faux, et `(create)/_layout` remplacait son navigateur : l'ecran de creation
  // et tout son brouillon etaient detruits.
  const granted = access({ status: 'APPROVED', roles: ['PARTNER'] });
  check('le partenaire approuve est autorise', granted.canCreate === true);

  const tokenLostTheRole = access({ status: 'APPROVED', roles: [], keepGrant: true });
  check('un jeton renouvele sans le role ne retire pas l\'acces',
    tokenLostTheRole.canCreate === true, tokenLostTheRole.reason);
  check('et n\'affiche aucune attente, donc aucun demontage',
    tokenLostTheRole.isLoading === false);

  const revalidating = access({ status: undefined, roles: [], pending: true, keepGrant: true });
  check('une revalidation en cours n\'affiche pas d\'ecran d\'attente non plus',
    revalidating.canCreate === true && revalidating.isLoading === false, revalidating.reason);

  // La limite, et elle est voulue : le cache couvre un role manquant dans un
  // jeton, jamais un changement de decision de l'administration.
  const suspended = access({ status: 'SUSPENDED', roles: [], keepGrant: true });
  check('un dossier SUSPENDED redevient un refus', suspended.canCreate === false);
  check('avec son motif', suspended.reason === 'PARTNER_SUSPENDED', suspended.reason);

  const rejected = access({ status: 'REJECTED', roles: [], keepGrant: true });
  check('un dossier REJECTED aussi',
    rejected.canCreate === false && rejected.reason === 'PARTNER_REJECTED', rejected.reason);

  // Un autre compte n'herite jamais du droit du precedent : meme statut
  // APPROVED, meme absence de role, et pourtant refuse -- le souvenir est porte
  // par l'identite de session, pas par l'application.
  access({ status: 'APPROVED', roles: ['PARTNER'], id: 1 });
  const otherAccount = access({ status: 'APPROVED', roles: [], keepGrant: true, id: 2 });
  check('un AUTRE compte n\'herite pas de l\'acces accorde',
    otherAccount.canCreate === false, otherAccount.reason);
  // Et le compte d'origine, lui, l'a toujours.
  const sameAccount = access({ status: 'APPROVED', roles: [], keepGrant: true, id: 1 });
  check('le compte qui l\'avait obtenu le garde', sameAccount.canCreate === true);
});

scenario('6. le mode demonstration garde son parcours', (check) => {
  const demo = access({ status: 'APPROVED', roles: [], mode: 'demo-partner' });
  check('demonstration approuvee : autorisee', demo.canCreate === true, demo.reason);
  const demoPending = access({ status: 'SUBMITTED', roles: [], mode: 'demo-partner' });
  check('demonstration non approuvee : refusee', demoPending.canCreate === false);
});

runAll();
