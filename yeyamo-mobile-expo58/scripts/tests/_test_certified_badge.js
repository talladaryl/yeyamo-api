/**
 * C5 K2 — la décision d'afficher le badge « partenaire certifié ».
 *
 * <p>Tourne contre le VRAI `features/feed/feed.api.ts` (`mapAuthor`, exporté
 * pour ce harnais) et le VRAI `features/social/social.api.ts`. Ce qui est
 * vérifié, c'est la décision portée par les données : un compte supprimé ou
 * indisponible ne porte jamais de badge, et seul `certified` du serveur
 * l'accorde.</p>
 *
 * <p>Le composant lui-même n'est pas rendu : il n'y a pas de moteur de rendu
 * React dans ce projet.</p>
 *
 * Exécution :  node scripts/tests/_test_certified_badge.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// `feed.api.ts` tire la chaine des medias, donc des modules natifs d'Expo qui
// n'existent pas sous Node. Des doublures inertes : ce harnais ne touche ni a
// une image ni a une video.
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: 'file:///stub.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
});
registerStub('expo-file-system', {
  __esModule: true,
  File: class { constructor() { this.size = 1024; } },
});

const { mapAuthorForTests } = require(PROJECT_ROOT + '/src/features/feed/feed.api.ts');

const { scenario, runAll } = createRunner();

function identity(overrides) {
  return {
    profileId: 'p-1',
    authUserId: 'a-1',
    displayName: 'La Falaise Resort',
    avatarUrl: 'https://media.yeyamo.com/originals/x.jpg',
    isFollowing: false,
    ...overrides,
  };
}

// ─── Scénarios ───────────────────────────────────────────────────────────────
scenario('1. seul `certified` du serveur accorde le badge', (check) => {
  check('certified vrai -> badge',
    mapAuthorForTests('a-1', identity({ certified: true })).certified === true);
  check('certified faux -> pas de badge',
    mapAuthorForTests('a-1', identity({ certified: false })).certified === false);
  check('absent -> pas de badge',
    mapAuthorForTests('a-1', identity({})).certified === false);
  // Rien d'autre que le booléen ne doit l'accorder : pas une chaîne, pas un 1.
  for (const value of ['true', 1, {}, [], 'APPROVED']) {
    check(`valeur non booleenne refusee : ${JSON.stringify(value)}`,
      mapAuthorForTests('a-1', identity({ certified: value })).certified === false);
  }
});

scenario('2. un compte supprime ou indisponible ne porte JAMAIS de badge', (check) => {
  // Le serveur rend déjà `certified: false` dans ces cas ; le mobile ne dépend
  // pas de lui pour cela, comme il ne dépend pas de lui pour l'avatar.
  check('DELETED, meme avec certified vrai',
    mapAuthorForTests('a-1', identity({ certified: true, accountState: 'DELETED' })).certified === false);
  check('UNAVAILABLE, meme avec certified vrai',
    mapAuthorForTests('a-1', identity({ certified: true, accountState: 'UNAVAILABLE' })).certified === false);
  check('ACTIVE explicite : le badge passe',
    mapAuthorForTests('a-1', identity({ certified: true, accountState: 'ACTIVE' })).certified === true);
  check('accountState absent vaut ACTIVE : le badge passe',
    mapAuthorForTests('a-1', identity({ certified: true })).certified === true);
});

scenario('3. aucune identite resolue : aucun badge, et aucune exception', (check) => {
  const unresolved = mapAuthorForTests('a-1', undefined);
  check('pas de badge', unresolved.certified !== true, String(unresolved.certified));
  check('et le repli habituel est conserve', unresolved.account_state === 'UNAVAILABLE',
    unresolved.account_state);
  /*
   * T2-A 1.4. Le repli a change, et c'est voulu.
   *
   * <p>« Profil indisponible » annonce un refus. Un compte sans profil social
   * n'est pas refuse : il n'a simplement pas de profil -- un compte de console,
   * ou un compte dont l'evenement d'identite s'est perdu. Le libelle est
   * desormais « Compte YeYamo », et il n'expose toujours aucun identifiant.</p>
   */
  check('le nom de repli est celui d\'un compte sans profil', unresolved.display_name === 'Compte YeYamo',
    unresolved.display_name);
});

scenario('4. le badge est independant de `is_verified`', (check) => {
  // Deux marques distinctes : `is_verified` est un compte verifie (coche bleue),
  // `certified` est un dossier PARTENAIRE approuve. Un compte peut porter l'un,
  // l'autre, les deux, ou aucun.
  const author = mapAuthorForTests('a-1', identity({ certified: true }));
  check('certified vrai', author.certified === true);
  check('et is_verified reste ce qu\'il etait', author.is_verified === false,
    String(author.is_verified));
});

runAll();
