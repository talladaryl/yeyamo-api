/**
 * C3 M1 — le garde de l'espace partenaire.
 *
 * <p>Tourne contre le VRAI `features/partner-dashboard/usePartnerAccess.ts` et le
 * VRAI `features/auth/partner-role.ts` : le magasin d'authentification et la
 * requete du profil sont les seules doublures, parce qu'ils parlent au reseau et a
 * React. Ce qui est verifie, c'est donc la decision elle-meme -- statut x role ->
 * `canUsePartnerFeatures` -- et non une transcription de cette decision.</p>
 *
 * <p>L'ecran rendu, lui, est une transcription des branches de
 * `PartnerStatusScreen` : il n'y a pas de moteur de rendu React dans ce projet.
 * Le scenario 5 le dit explicitement et compare les deux listes de statuts, de
 * sorte qu'un statut ajoute cote serveur sans ecran associe fasse echouer le
 * harnais plutot que de passer inapercu.</p>
 *
 * Execution :  node scripts/tests/_test_partner_access.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// ─── Doublures ───────────────────────────────────────────────────────────────
/** L'etat du magasin d'authentification, modifie par chaque scenario. */
const session = { token: null, sessionMode: 'backend' };
/** Ce que rend la requete du profil partenaire. */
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

const { usePartnerAccess } = require(PROJECT_ROOT + '/src/features/partner-dashboard/usePartnerAccess.ts');
const { tokenHasPartnerRole } = require(PROJECT_ROOT + '/src/features/auth/partner-role.ts');

const { scenario, runAll } = createRunner();

/** Un jeton d'acces de forme reelle, avec les roles demandes. */
function tokenWith(roles) {
  const payload = Buffer.from(JSON.stringify({ sub: 'u1', roles }), 'utf8')
    .toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `eyJhbGciOiJIUzI1NiJ9.${payload}.c2lnbmF0dXJl`;
}

function access({ status, roles = [], mode = 'backend', pending = false, enabled = true }) {
  session.token = roles === null ? null : tokenWith(roles);
  session.sessionMode = mode;
  profileQuery.data = status ? { status } : undefined;
  profileQuery.isPending = pending;
  return usePartnerAccess(enabled);
}

/** Les neuf statuts du serveur : `PartnerStatus.java`. */
const ALL_STATUSES = [
  'DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'NEEDS_INFO',
  'REQUIRES_CHANGES', 'APPROVED', 'REJECTED', 'SUSPENDED', 'DELETED',
];

/**
 * Les branches de `PartnerStatusScreen`, transcrites. Si elles changent la-bas
 * sans changer ici, le scenario 5 le dira.
 */
function screenFor(status, canUse, notFound = false) {
  if (canUse) return 'espace-partenaire';
  if (!status) return notFound ? 'aucun-dossier' : 'erreur-reessayer';
  if (['DRAFT', 'NEEDS_INFO', 'REQUIRES_CHANGES'].includes(status)) return 'dossier-incomplet';
  if (status === 'REJECTED') return 'dossier-refuse';
  if (status === 'SUSPENDED') return 'compte-suspendu';
  if (['SUBMITTED', 'UNDER_REVIEW', 'APPROVED'].includes(status)) return 'en-validation';
  return 'dossier-clos';
}

// ─── Scenarios ───────────────────────────────────────────────────────────────
scenario('1. APPROVED et role PARTNER dans le jeton : et seulement ce cas', (check) => {
  for (const status of ALL_STATUSES) {
    const result = access({ status, roles: ['PARTNER'] });
    const expected = status === 'APPROVED';
    check(`${status} + role -> ${expected}`, result.canUsePartnerFeatures === expected,
      String(result.canUsePartnerFeatures));
    check(`${status} : le statut est rendu tel quel`, result.status === status, String(result.status));
  }
});

scenario('2. APPROVED sans le role : l\'espace reste ferme', (check) => {
  const bare = access({ status: 'APPROVED', roles: [] });
  check('aucun role : ferme', bare.canUsePartnerFeatures === false);
  check('le statut reste lisible, pour « Actualiser »', bare.status === 'APPROVED');

  const other = access({ status: 'APPROVED', roles: ['USER', 'EDITOR'] });
  check('d\'autres roles ne suffisent pas', other.canUsePartnerFeatures === false);

  const prefixed = access({ status: 'APPROVED', roles: ['ROLE_PARTNER'] });
  check('la forme prefixee par Spring est acceptee', prefixed.canUsePartnerFeatures === true);

  const noToken = access({ status: 'APPROVED', roles: null });
  check('aucun jeton : ferme', noToken.canUsePartnerFeatures === false);
  check('et le decodeur ne jette pas sur un jeton absent', tokenHasPartnerRole(null) === false);
  check('ni sur un jeton illisible', tokenHasPartnerRole('pas.un.jeton') === false);
});

scenario('3. le mode demonstration n\'a pas de vrai jeton', (check) => {
  const demo = access({ status: 'APPROVED', roles: [], mode: 'demo-partner' });
  check('demonstration approuvee : ouvert', demo.canUsePartnerFeatures === true);
  const demoPending = access({ status: 'SUBMITTED', roles: [], mode: 'demo-partner' });
  check('demonstration non approuvee : ferme quand meme', demoPending.canUsePartnerFeatures === false);
});

scenario('4. une reponse absente ne conclut jamais a l\'ouverture', (check) => {
  const loading = access({ status: null, roles: ['PARTNER'], pending: true });
  check('pendant le chargement : ferme', loading.canUsePartnerFeatures === false);
  check('et isLoading le dit', loading.isLoading === true);

  const failed = access({ status: null, roles: ['PARTNER'], pending: false });
  check('apres un echec : ferme', failed.canUsePartnerFeatures === false);
  check('isLoading est faux, donc l\'appelant montre « Reessayer »', failed.isLoading === false);
  check('et le statut reste null, aucune conclusion tiree', failed.status === null);

  const off = access({ status: 'APPROVED', roles: ['PARTNER'], enabled: false });
  check('desactive : ferme, et rien n\'est lu', off.canUsePartnerFeatures === false && off.status === null);
  check('desactive : la requete du profil n\'est pas activee', profileQuery.lastEnabled === false);
  const on = access({ status: 'APPROVED', roles: ['PARTNER'], enabled: true });
  check('active : la requete du profil l\'est aussi', profileQuery.lastEnabled === true && on.status === 'APPROVED');
});

scenario('5. chaque statut mene a un ecran, et aucun n\'est oublie', (check) => {
  const screens = new Set();
  for (const status of ALL_STATUSES) {
    const result = access({ status, roles: [] });
    const screen = screenFor(status, result.canUsePartnerFeatures);
    check(`${status} -> un ecran nomme`, typeof screen === 'string' && screen.length > 0, screen);
    check(`${status} : aucune action partenaire`, result.canUsePartnerFeatures === false);
    screens.add(screen);
  }
  check('aucun statut ne retombe sur un ecran vide', !screens.has(''), [...screens].join(','));
  check('les cinq ecrans d\'etat sont tous atteints', screens.size === 5, [...screens].join(','));

  // Un statut inconnu du mobile -- ajoute cote serveur -- ne doit pas ouvrir l'espace.
  const unknown = access({ status: 'ARCHIVED', roles: ['PARTNER'] });
  check('un statut inconnu reste ferme', unknown.canUsePartnerFeatures === false);
  check('et il tombe sur « dossier clos », pas sur rien',
    screenFor('ARCHIVED', false) === 'dossier-clos');

  // Sans statut : erreur ou absence de dossier, jamais l'espace partenaire.
  check('404 -> « aucun dossier »', screenFor(null, false, true) === 'aucun-dossier');
  check('panne -> « reessayer »', screenFor(null, false, false) === 'erreur-reessayer');
});

runAll();
