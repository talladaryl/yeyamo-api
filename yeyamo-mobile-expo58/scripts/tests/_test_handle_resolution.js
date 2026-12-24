/**
 * T2-D 1.2 — le « @identifiant » est resolu par le SERVEUR, alias compris.
 *
 * <p>Constat : l'ecran d'un profil public resolvait un « @identifiant » par la
 * RECHERCHE, en gardant la correspondance exacte sur un identifiant que
 * l'application avait elle-meme calcule a partir du nom affiche
 * (`auth.service.ts`, repli litteral « Explorateur »). Deux consequences :</p>
 * <ol>
 *   <li>un ALIAS -- l'ancien identifiant d'un partenaire renomme a son
 *       approbation -- n'est le nom d'affichage de personne : la recherche ne le
 *       trouvait pas, et un lien partage avant le renommage menait a
 *       « Profil introuvable » ;</li>
 *   <li>un lien de profil dependait d'un index de recherche.</li>
 * </ol>
 *
 * <p>Correction : `GET /users/handle/{handle}` lit l'identifiant courant puis
 * les alias. Ce harnais tourne contre le VRAI `social.api.ts`, avec un
 * transport qui enregistre le chemin demande.</p>
 *
 * Execution :  node scripts/tests/_test_handle_resolution.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const { createRunner, apiClient, ok, failure } = require('./_test_bootstrap');

const { socialApi } = require(PROJECT_ROOT + '/src/features/social/social.api.ts');

const { scenario, runAll } = createRunner();

const read = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

/** Le code sans ses commentaires : ils citent ce qu'ils remplacent. */
const code = (relative) =>
  read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

const serverCode = (relative) =>
  fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//'))
    .join('\n');

/** Les chemins demandes au transport, dans l'ordre. */
let requested = [];

function transport(responder) {
  requested = [];
  apiClient.defaults.adapter = async (config) => {
    requested.push(config.url);
    return responder(config);
  };
}

scenario('L\'identifiant courant mene au profil', async (check) => {
  transport((config) => ok(config, { id: 'b2f1c0de-0000-4000-8000-000000000001' }));

  const id = await socialApi.resolveProfileIdByHandle('chez-mama-ngo');

  check('la route du serveur est appelee', requested[0] === '/users/handle/chez-mama-ngo',
    String(requested[0]));
  check('et son id est rendu', id === 'b2f1c0de-0000-4000-8000-000000000001', String(id));
});

scenario('Un alias mene au meme profil : c\'est le serveur qui tranche', async (check) => {
  // L'ancien identifiant genere, garde en alias par `renameGenerated`.
  transport((config) => ok(config, { id: 'b2f1c0de-0000-4000-8000-000000000001' }));

  const id = await socialApi.resolveProfileIdByHandle('marie-nkoa');

  check('l\'alias est demande tel quel', requested[0] === '/users/handle/marie-nkoa',
    String(requested[0]));
  check('et mene au profil courant', id === 'b2f1c0de-0000-4000-8000-000000000001');
});

scenario('Un « @ » colle devant ne casse rien', async (check) => {
  transport((config) => ok(config, { id: 'b2f1c0de-0000-4000-8000-000000000002' }));

  await socialApi.resolveProfileIdByHandle('@chez-mama-ngo');

  check('l\'arobase n\'est pas envoyee au serveur',
    requested[0] === '/users/handle/chez-mama-ngo', String(requested[0]));
});

scenario('Un identifiant qui ne designe personne rend null, pas une erreur', async (check) => {
  transport((config) => failure(config, 404, { code: 'PROFILE_NOT_FOUND' }));

  const id = await socialApi.resolveProfileIdByHandle('personne-ici');

  check('null, pour que l\'ecran retombe sur son ancien chemin', id === null, String(id));
});

scenario('Un refus du serveur reste un refus', async (check) => {
  // 403 : profil efface, ou masque pendant le delai de suppression. L'ecran doit
  // l'afficher, pas chercher le nom ensuite.
  transport((config) => failure(config, 403, { code: 'PROFILE_NOT_ACCESSIBLE' }));

  let refused = false;
  try { await socialApi.resolveProfileIdByHandle('compte-efface'); }
  catch { refused = true; }

  check('l\'appel leve au lieu de rendre null', refused);
});

scenario('Un identifiant vide ne coute aucun appel', async (check) => {
  transport((config) => ok(config, { id: 'jamais' }));

  const id = await socialApi.resolveProfileIdByHandle('   ');

  check('aucune requete', requested.length === 0, requested.join(' '));
  check('et null', id === null);
});

scenario('L\'ecran passe par la resolution, et garde la recherche en dernier recours', (check) => {
  const screen = code('src/app/(profile)/[username].tsx');

  check('il resout l\'identifiant par le serveur',
    screen.includes('useProfileIdByHandle(routeIsProfileUuid ? undefined : username)'));
  check('le profil est lu par l\'id resolu',
    screen.includes('usePublicSocialProfile(resolvedProfileId)'));
  check('la recherche n\'est lancee que si la resolution n\'a designe personne',
    screen.includes("useUserSearch(handleResolvedNobody ? username : '')"));
  check('un refus du serveur n\'est pas remplace par une recherche',
    screen.includes('handleRefused ? handleResolution : search'));
  check('l\'ecran charge tant que l\'identifiant n\'est pas resolu',
    screen.includes('(!routeIsProfileUuid && handleResolution.isLoading) || profileQuery.isLoading'));
  check('le deblocage vise l\'id resolu, pas l\'identifiant public',
    screen.includes('unblock.mutate(resolvedProfileId ?? username'));
});

scenario('La route du serveur lit bien l\'identifiant courant PUIS les alias', (check) => {
  const controller = serverCode(
    'user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/UserProfileController.java');
  check('la route existe', controller.includes('@GetMapping("/handle/{handle}")'));
  check('elle delegue la resolution au service des identifiants',
    controller.includes('handles.resolve(handle)'));
  check('et rend 404 quand personne ne correspond',
    /handle[\s\S]{0,400}HttpStatus\.NOT_FOUND/.test(controller));

  const service = serverCode(
    'user-service/src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java');
  check('la resolution regarde les alias', service.includes('alias'));
});

runAll();
