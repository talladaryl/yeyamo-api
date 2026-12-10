/**
 * C5 K4 — la liste des vues d'une story.
 *
 * <p>Tourne contre le VRAI `features/story/story.api.ts`. Le serveur ne renvoie
 * que des identifiants et des instants : tout le reste -- nom, photo, badge --
 * vient du lot d'identites. Ce harnais fige la regle qui compte : une identite
 * manquante ou un compte supprime ne doit pas faire DISPARAITRE la vue, car
 * l'auteur verrait alors un total qui ne correspond pas a sa liste.</p>
 *
 * Execution :  node scripts/tests/_test_story_viewers.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// La chaine des medias tire des modules natifs d'Expo, absents sous Node.
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: 'file:///stub.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
});
registerStub('expo-file-system', { __esModule: true, File: class { constructor() { this.size = 1024; } } });

const calls = [];
let page = { viewers: [], nextCursor: null, totalCount: 0 };

registerStub('@/services/api/client', {
  __esModule: true,
  async apiGet(url, config) {
    calls.push({ url, params: config && config.params });
    return page;
  },
  async apiPost() { return undefined; },
  apiClient: { get: async () => ({ data: [] }) },
});

let identities = [];
let identityFailure = null;
registerStub('@/features/social/social.api', {
  __esModule: true,
  socialApi: {
    async resolveContentAuthorIdentities(ids) {
      if (identityFailure) throw identityFailure;
      return identities.filter((identity) => ids.includes(identity.authUserId));
    },
  },
});

const { storyApi } = require(PROJECT_ROOT + '/src/features/story/story.api.ts');

const { scenario, runAll } = createRunner();

const identity = (authUserId, overrides = {}) => ({
  authUserId,
  profileId: `profile-${authUserId}`,
  displayName: `Nom ${authUserId}`,
  avatarUrl: `https://media.yeyamo.com/${authUserId}.jpg`,
  isFollowing: false,
  ...overrides,
});

scenario('Chaque vue porte le nom, la photo et l\'instant', async (check) => {
  calls.length = 0;
  page = {
    viewers: [
      { viewerId: 'u1', viewedAt: '2026-12-10T09:00:00Z' },
      { viewerId: 'u2', viewedAt: '2026-12-10T08:00:00Z' },
    ],
    nextCursor: 'curseur-2',
    totalCount: 7,
  };
  identities = [identity('u1'), identity('u2', { certified: true })];
  identityFailure = null;

  const result = await storyApi.getViewers('story-1');

  check('la route est celle de la story', calls[0].url === '/stories/story-1/viewers', calls[0].url);
  check('aucun curseur sur la premiere page', calls[0].params === undefined, JSON.stringify(calls[0].params));
  check('deux vues', result.viewers.length === 2, String(result.viewers.length));
  check('le nom vient du lot d\'identites', result.viewers[0].displayName === 'Nom u1');
  check('la photo aussi', result.viewers[0].avatarUrl.endsWith('u1.jpg'));
  check('l\'instant est conserve tel quel', result.viewers[0].viewedAt === '2026-12-10T09:00:00Z');
  check('le badge vient du serveur', result.viewers[1].certified === true);
  check('sans badge par defaut', result.viewers[0].certified === false);
  check('le total est celui du serveur', result.totalCount === 7, String(result.totalCount));
  check('le curseur suivant est rendu', result.nextCursor === 'curseur-2');
});

scenario('Une identite manquante ne fait pas disparaitre la vue', async (check) => {
  calls.length = 0;
  page = { viewers: [{ viewerId: 'u9', viewedAt: '2026-12-10T09:00:00Z' }], nextCursor: null, totalCount: 1 };
  identities = [];
  identityFailure = null;

  const result = await storyApi.getViewers('story-1');

  check('la vue est la', result.viewers.length === 1, String(result.viewers.length));
  check('un libelle de repli est pose', result.viewers[0].displayName.length > 0, result.viewers[0].displayName);
  check('aucun profil a ouvrir', result.viewers[0].profileId === null);
  check('le total reste coherent', result.totalCount === 1);
});

scenario('Un compte supprime est nomme comme tel, sans photo ni badge', async (check) => {
  page = { viewers: [{ viewerId: 'u3', viewedAt: '2026-12-10T09:00:00Z' }], nextCursor: null, totalCount: 1 };
  identities = [identity('u3', { accountState: 'DELETED', certified: true })];
  identityFailure = null;

  const [viewer] = (await storyApi.getViewers('story-1')).viewers;

  check('le libelle est explicite', viewer.displayName === 'Compte supprimé', viewer.displayName);
  check('aucune photo', viewer.avatarUrl === null);
  check('aucun badge', viewer.certified === false);
  check('aucun profil a ouvrir', viewer.profileId === null);
});

scenario('Un echec du lot d\'identites laisse la liste utilisable', async (check) => {
  page = {
    viewers: [{ viewerId: 'u1', viewedAt: '2026-12-10T09:00:00Z' }, { viewerId: 'u2', viewedAt: '2026-12-10T08:00:00Z' }],
    nextCursor: null,
    totalCount: 2,
  };
  identities = [];
  identityFailure = new Error('identities down');

  const result = await storyApi.getViewers('story-1');

  check('les deux vues restent', result.viewers.length === 2, String(result.viewers.length));
  check('chacune porte un libelle', result.viewers.every((viewer) => viewer.displayName.length > 0));
  identityFailure = null;
});

scenario('La page suivante envoie le curseur', async (check) => {
  calls.length = 0;
  page = { viewers: [], nextCursor: null, totalCount: 0 };
  identities = [];

  const result = await storyApi.getViewers('story-1', 'curseur-2');

  check('le curseur part en parametre', calls[0].params && calls[0].params.cursor === 'curseur-2',
    JSON.stringify(calls[0].params));
  check('une liste vide reste une liste', Array.isArray(result.viewers) && result.viewers.length === 0);
  check('plus de curseur', result.nextCursor === null);
});

scenario('Une reponse incomplete du serveur ne casse pas la feuille', async (check) => {
  page = {};
  identities = [];

  const result = await storyApi.getViewers('story-1');

  check('la liste est vide, pas indefinie', Array.isArray(result.viewers) && result.viewers.length === 0);
  check('le total retombe a zero', result.totalCount === 0, String(result.totalCount));
  check('aucun curseur', result.nextCursor === null);
});

runAll();
