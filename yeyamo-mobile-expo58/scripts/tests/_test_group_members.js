/**
 * C6c G1 et G2 — quitter un groupe, et les actions sur un membre.
 *
 * <p>Constat de départ, lu dans le code : « Quitter le groupe » ouvrait une
 * confirmation générique dont le gestionnaire était `undefined`
 * (`src/app/(chat)/info/[id].tsx`, avant cette phase) — confirmer ne faisait
 * RIEN, alors que `POST /messaging/conversations/{id}/leave` existait depuis le
 * début. Ce harnais fixe l'appel réellement envoyé, les options du menu d'un
 * membre selon le rôle, et le remplacement du jeton `{member}` des messages
 * système.</p>
 *
 * <p>Tourne contre le VRAI `features/chat/chat.api.ts` et le VRAI
 * `features/chat/group-member-actions.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_group_members.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

const calls = [];
let getAnswer = [];

registerStub('@/services/api/client', {
  __esModule: true,
  async apiGet(url) { calls.push({ method: 'GET', url }); return getAnswer; },
  async apiPost(url, body, config) { calls.push({ method: 'POST', url, body, config }); return undefined; },
  async apiPut(url) { calls.push({ method: 'PUT', url }); return undefined; },
  async apiDelete(url) { calls.push({ method: 'DELETE', url }); return undefined; },
  apiClient: { get: async () => ({ data: [] }) },
});

registerStub('@/features/social/social.api', {
  __esModule: true,
  socialApi: {
    async resolveMessagingIdentities(ids) {
      return ids.map((authUserId) => ({
        authUserId, profileId: `profile-${authUserId}`, displayName: `Nom ${authUserId}`,
        avatarUrl: null, isFollowing: false,
      }));
    },
    async resolveContentAuthorIdentities() { return []; },
  },
});

const { chatApi, mapBackendMessage } = require(PROJECT_ROOT + '/src/features/chat/chat.api.ts');
const { groupMemberActions } = require(PROJECT_ROOT + '/src/features/chat/group-member-actions.ts');

const { scenario, runAll } = createRunner();

const keys = (state) => groupMemberActions(state).map((action) => action.key).join(',');

scenario('Quitter appelle vraiment le serveur', async (check) => {
  calls.length = 0;

  await chatApi.leaveConversation('conversation-7');

  check('une requête part', calls.length === 1, String(calls.length));
  check('en POST', calls[0].method === 'POST', calls[0].method);
  check('sur la route de départ',
    calls[0].url === '/messaging/conversations/conversation-7/leave', calls[0].url);
  // Le defaut qu'on evite : une confirmation sans gestionnaire, donc zero appel.
  check('aucun corps inutile', calls[0].body === undefined);
});

scenario('Retirer, bloquer et débloquer visent les bonnes routes', async (check) => {
  calls.length = 0;

  await chatApi.removeMember('c-1', 'membre-9');
  await chatApi.blockMember('c-1', 'membre-9');
  await chatApi.unblockMember('c-1', 'membre-9');

  check('retrait en DELETE sur le membre',
    calls[0].method === 'DELETE' && calls[0].url === '/messaging/conversations/c-1/members/membre-9',
    `${calls[0].method} ${calls[0].url}`);
  check('blocage en PUT, idempotent',
    calls[1].method === 'PUT' && calls[1].url === '/messaging/conversations/c-1/members/membre-9/block',
    `${calls[1].method} ${calls[1].url}`);
  check('déblocage en DELETE',
    calls[2].method === 'DELETE' && calls[2].url === '/messaging/conversations/c-1/members/membre-9/block',
    `${calls[2].method} ${calls[2].url}`);
});

scenario('Un identifiant exotique est encodé, jamais concaténé tel quel', async (check) => {
  calls.length = 0;

  await chatApi.removeMember('c-1', 'a/b?c');

  check('échappé', calls[0].url === '/messaging/conversations/c-1/members/a%2Fb%3Fc', calls[0].url);
});

scenario('Les membres bloqués arrivent avec leur identité résolue', async (check) => {
  calls.length = 0;
  getAnswer = [{ userId: 'membre-9', blockedBy: 'owner-1', blockedAt: '2026-12-16T09:00:00Z' }];

  const blocked = await chatApi.blockedMembers('c-1');

  check('la route des blocages', calls[0].url === '/messaging/conversations/c-1/blocks', calls[0].url);
  check('un compte', blocked.length === 1, String(blocked.length));
  check('son identifiant d\'authentification est conservé', blocked[0].auth_user_id === 'membre-9');
  check('son nom est résolu', blocked[0].user.display_name === 'Nom membre-9', blocked[0].user.display_name);
  getAnswer = [];
});

scenario('Le menu d\'un membre : ce que chacun voit', (check) => {
  const base = { canAdminister: true, isOwner: false, isSelf: false, canOpenProfile: true };

  check('un administrateur voit les trois options',
    keys(base) === 'profile,remove,block', keys(base));
  check('un membre ordinaire ne voit que le profil',
    keys({ ...base, canAdminister: false }) === 'profile', keys({ ...base, canAdminister: false }));
  check('personne ne retire le créateur',
    keys({ ...base, isOwner: true }) === 'profile', keys({ ...base, isOwner: true }));
  check('ni soi-même',
    keys({ ...base, isSelf: true }) === 'profile', keys({ ...base, isSelf: true }));
  check('sans profil joignable, aucune option de profil',
    keys({ ...base, canOpenProfile: false }) === 'remove,block', keys({ ...base, canOpenProfile: false }));
  check('un membre ordinaire sur un compte supprimé : menu vide',
    keys({ canAdminister: false, isOwner: false, isSelf: false, canOpenProfile: false }) === '',
    keys({ canAdminister: false, isOwner: false, isSelf: false, canOpenProfile: false }));
  // Les deux actions destructrices sont en rouge, et elles seules.
  const tones = groupMemberActions(base).filter((action) => action.tone === 'destructive').map((action) => action.key);
  check('retirer et bloquer sont destructrices', tones.join(',') === 'remove,block', tones.join(','));
});

scenario('Les messages système disent un nom, jamais un jeton', (check) => {
  const identities = new Map([['membre-9', {
    authUserId: 'membre-9', profileId: 'profile-9', displayName: 'Awa Mbarga', avatarUrl: null, isFollowing: false,
  }]]);
  const system = (body, senderId = 'membre-9', map = identities) => mapBackendMessage({
    id: 'm-1', conversationId: 'c-1', senderId, clientMessageId: 'system-1', type: 'SYSTEM',
    body, attachmentIds: [], replyToMessageId: null, replyTo: null,
    sentAt: '2026-12-16T09:00:00Z', editedAt: null, deletedAt: null,
  }, map);

  check('le nom remplace le jeton',
    system('{member} a quitté le groupe').body === 'Awa Mbarga a quitté le groupe',
    system('{member} a quitté le groupe').body);
  check('le type reste système', system('{member} a quitté le groupe').message_type === 'system');
  check('retrait', system('{member} a été retiré du groupe').body === 'Awa Mbarga a été retiré du groupe');
  check('blocage', system('{member} a été bloqué dans ce groupe').body === 'Awa Mbarga a été bloqué dans ce groupe');
  // Identite non resolue : une phrase lisible, jamais « {member} » ni un identifiant.
  const unresolved = system('{member} a quitté le groupe', 'inconnu-1', new Map());
  check('sans identité, « Un membre »', unresolved.body === 'Un membre a quitté le groupe', unresolved.body);
  check('jamais le jeton brut', !unresolved.body.includes('{member}'), unresolved.body);
  check('jamais l\'identifiant technique', !unresolved.body.includes('inconnu-1'), unresolved.body);
});

runAll();
