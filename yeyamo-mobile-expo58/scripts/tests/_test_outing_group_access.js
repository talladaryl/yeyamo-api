/**
 * C5 K5 — le bouton « Accéder au groupe ».
 *
 * <p>Daryl confirme que le comportement est correct : ce harnais le FIGE, il ne
 * le change pas. La regle gelee est celle que le serveur tranche : un
 * participant obtient le groupe, un non-participant obtient un refus -- il
 * reste donc ou il est, sur la sortie ou dans le fil, et aucune conversation ne
 * s'ouvre.</p>
 *
 * <p>Deuxieme chose gelee : la couleur. Les deux boutons prennent le jeton de
 * marque, plus un rouge ecrit en dur. Une couleur n'a pas de test unitaire
 * possible ; la seule garde utile est de verifier que le code source ne
 * reintroduit pas la valeur fixe.</p>
 *
 * <p>Tourne contre le VRAI `features/chat/chat.api.ts` et le VRAI
 * `constants/theme.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_outing_group_access.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner, traced, traces } = require('./_test_bootstrap');

const calls = [];
let answer = null;

registerStub('@/services/api/client', {
  __esModule: true,
  async apiGet(url, config) {
    calls.push({ url, config });
    if (answer instanceof Error) throw answer;
    return answer;
  },
  async apiPost() { return undefined; },
  async apiPut() { return undefined; },
  async apiDelete() { return undefined; },
  apiClient: { get: async () => ({ data: [] }) },
});

let identitiesFailure = null;
registerStub('@/features/social/social.api', {
  __esModule: true,
  socialApi: {
    async resolveMessagingIdentities(ids) {
      if (identitiesFailure) throw identitiesFailure;
      return ids.map((authUserId) => ({
        authUserId, profileId: `profile-${authUserId}`, displayName: `Nom ${authUserId}`,
        avatarUrl: null, isFollowing: false,
      }));
    },
    async resolveContentAuthorIdentities() { return []; },
  },
});

const { chatApi } = require(PROJECT_ROOT + '/src/features/chat/chat.api.ts');
const { colors: brand } = require(PROJECT_ROOT + '/src/constants/theme.ts');

const { scenario, runAll } = createRunner();

/** Un refus du serveur, de la forme que le mobile normalise deja. */
function refusal(status, code) {
  const error = new Error(`Request failed with status code ${status}`);
  error.status = status;
  error.code = code;
  return error;
}

const group = {
  id: 'conversation-77',
  type: 'GROUP',
  title: 'Sortie au Wouri',
  memberIds: ['viewer-1', 'member-2'],
  lastMessageAt: null,
  lastMessagePreview: null,
  unreadCount: 0,
};

scenario('Un participant obtient le groupe, et son identifiant sert a la navigation', async (check) => {
  calls.length = 0;
  traces.length = 0;
  answer = group;
  identitiesFailure = null;

  const { data } = await chatApi.getOutingGroup('outing-9', 'viewer-1');

  check('une seule requete', calls.length === 1, String(calls.length));
  check('la route est celle du groupe de la sortie',
    calls[0].url === '/messaging/outings/outing-9/group', calls[0].url);
  check('un identifiant de correlation accompagne la requete',
    Boolean(calls[0].config && calls[0].config.headers && calls[0].config.headers['X-Correlation-ID']));
  check('l\'identifiant du groupe est celui du serveur', String(data.id) === 'conversation-77', String(data.id));
  check('la resolution est tracee', traced('OUTING_GROUP_RESOLVE_RESPONSE').length === 1,
    JSON.stringify(traces.filter((line) => line.includes('OUTING_GROUP'))));
});

scenario('Un non-participant n\'obtient aucun groupe : il reste ou il est', async (check) => {
  calls.length = 0;
  answer = refusal(403, 'OUTING_GROUP_FORBIDDEN');

  let rejected = null;
  let opened = null;
  try { opened = await chatApi.getOutingGroup('outing-9', 'viewer-1'); } catch (error) { rejected = error; }

  check('aucune conversation n\'est rendue', opened === null);
  check('l\'appel echoue', rejected !== null);
  check('le statut 403 reste lisible par l\'appelant', rejected.status === 403, String(rejected && rejected.status));
  check('aucune nouvelle tentative', calls.length === 1, `${calls.length} requete(s)`);
});

scenario('Un groupe pas encore pret se distingue d\'un refus de droit', async (check) => {
  calls.length = 0;
  answer = refusal(404, 'CONVERSATION_NOT_FOUND');

  let rejected = null;
  try { await chatApi.getOutingGroup('outing-9', 'viewer-1'); } catch (error) { rejected = error; }

  check('l\'appel echoue', rejected !== null);
  check('le statut 404 est conserve', rejected.status === 404, String(rejected && rejected.status));
  // Les deux ecrans choisissent leur message sur ce statut : 403 « participez
  // d'abord », 404 « groupe en preparation ». Les confondre afficherait le
  // mauvais conseil.
  check('404 n\'est pas confondu avec 403', rejected.status !== 403);
});

scenario('Un echec du lot d\'identites n\'empeche pas d\'ouvrir le groupe', async (check) => {
  calls.length = 0;
  answer = group;
  identitiesFailure = new Error('identities down');

  const { data } = await chatApi.getOutingGroup('outing-9', 'viewer-1');

  check('le groupe s\'ouvre quand meme', String(data.id) === 'conversation-77');
  identitiesFailure = null;
});

scenario('Les deux boutons portent le rouge de marque, plus une valeur en dur', (check) => {
  check('le jeton de marque est le rouge YeYamo', brand.primary === '#EF4444', brand.primary);
  check('le jeton secondaire reste distinct', brand.yeyamo.secondary === '#DC2626', brand.yeyamo.secondary);

  const sources = [
    'src/app/(events)/[id].tsx',
    'src/components/feed/VerticalFeedItem.tsx',
  ];
  for (const relative of sources) {
    const source = fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
    // La ligne qui REND le bouton, et non la premiere qui cite son libelle : un
    // commentaire qui le mentionne (C6c L3 en ajoute un) n'est pas le bouton.
    const line = source.split('\n').find((candidate) =>
      candidate.includes('Accéder au groupe') && candidate.includes('onPress'));
    check(`${relative} : le bouton existe toujours`, Boolean(line));
    check(`${relative} : aucune couleur en dur sur ce bouton`,
      Boolean(line) && !line.includes('#DC2626') && !line.includes('bg-[#'), String(line && line.slice(0, 120)));
    check(`${relative} : la couleur vient d'un jeton`,
      Boolean(line) && (line.includes('colors.primary') || line.includes('brand.primary')));
  }
});

runAll();
