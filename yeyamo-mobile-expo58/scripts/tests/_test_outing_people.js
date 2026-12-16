/**
 * C6c X1 — ouvrir le profil d'une personne depuis une sortie.
 *
 * <p>La page d'une sortie ne montrait personne : `EventResponse.ownerUserId`
 * était reçu par le mobile et jamais transmis. Ce harnais fixe la règle de
 * navigation que `PersonRow` applique pour l'organisateur comme pour tout
 * participant : sa propre fiche mène à l'onglet profil, celle d'un autre à son
 * profil public, et un compte supprimé ou non résolu n'est pas cliquable.</p>
 *
 * <p>Tourne contre le VRAI `features/feed/feed.identity.ts` — le seul endroit du
 * produit qui tranche la propriété et la destination — et contre le VRAI
 * `utils/profile-route.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_outing_people.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { resolveFeedAuthorNavigation } = require(PROJECT_ROOT + '/src/features/feed/feed.identity.ts');
const { profileHref } = require(PROJECT_ROOT + '/src/utils/profile-route.ts');

const { scenario, runAll } = createRunner();

const VIEWER = { authUserId: '42', profileId: '11111111-1111-4111-8111-111111111111' };
const OTHER_PROFILE = '22222222-2222-4222-8222-222222222222';

/** Ce que PersonRow décide : cliquable ou non, et vers où. */
function personRowTarget(viewer, person) {
  const navigation = resolveFeedAuthorNavigation(viewer, person);
  const reachable = person.deleted !== true && navigation.destination !== 'UNRESOLVED_AUTHOR';
  if (!reachable) return { pressable: false, href: null };
  if (navigation.destination === 'OWN_PROFILE_TAB') return { pressable: true, href: '/(tabs)/profile' };
  return { pressable: true, href: profileHref({ id: navigation.profileId, username: String(navigation.profileId) }) };
}

scenario('L\'organisateur d\'un autre compte ouvre son profil public', (check) => {
  const target = personRowTarget(VIEWER, { authUserId: '57', profileId: OTHER_PROFILE });
  check('cliquable', target.pressable === true);
  check('vers le profil public', String(target.href).includes(OTHER_PROFILE), String(target.href));
  check('pas vers l\'onglet profil', target.href !== '/(tabs)/profile');
});

scenario('Sa propre fiche mène à l\'onglet profil', (check) => {
  // Par l'identifiant d'authentification...
  const byAuth = personRowTarget(VIEWER, { authUserId: '42', profileId: null });
  check('même compte d\'authentification', byAuth.href === '/(tabs)/profile', String(byAuth.href));
  // ...ou par l'identifiant de profil, les deux espaces de nommage étant distincts.
  const byProfile = personRowTarget(VIEWER, { authUserId: null, profileId: VIEWER.profileId });
  check('même profil social', byProfile.href === '/(tabs)/profile', String(byProfile.href));
});

scenario('Un compte supprimé n\'est pas cliquable', (check) => {
  const deleted = personRowTarget(VIEWER, { authUserId: '57', profileId: OTHER_PROFILE, deleted: true });
  check('aucune action', deleted.pressable === false);
  check('aucune destination', deleted.href === null, String(deleted.href));
});

scenario('Un profil non résolu non plus, et sans planter', (check) => {
  const unresolved = personRowTarget(VIEWER, { authUserId: '57', profileId: null });
  check('aucune action', unresolved.pressable === false);
  check('aucune destination', unresolved.href === null, String(unresolved.href));
  // Le cas d'une resolution d'identite encore en vol : la ligne s'affiche, elle
  // n'est simplement pas cliquable tant que le profil n'est pas connu.
  const pending = personRowTarget(VIEWER, { authUserId: '57', profileId: undefined });
  check('résolution en cours : pas de plantage', pending.pressable === false);
});

scenario('Un spectateur anonyme ne confond personne avec lui-même', (check) => {
  const anonymous = { authUserId: null, profileId: null };
  const target = personRowTarget(anonymous, { authUserId: '57', profileId: OTHER_PROFILE });
  check('profil public', String(target.href).includes(OTHER_PROFILE), String(target.href));
  check('jamais l\'onglet profil', target.href !== '/(tabs)/profile');
});

runAll();
