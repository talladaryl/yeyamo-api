/**
 * C6b-2 S — le menu « ⋯ » de la visionneuse de story.
 *
 * <p>Tourne contre le VRAI `features/story/story.api.ts`. Les options du menu et
 * la mise en pause ne sont pas rendues ici (pas de moteur React dans ce dépôt) :
 * elles sont figées par lecture du code, ce qui suffit à empêcher qu'une option
 * apparaisse sans action, ou que la story continue de défiler sous un menu
 * ouvert.</p>
 *
 * Execution :  node scripts/tests/_test_story_actions.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: 'file:///stub.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
});
registerStub('expo-file-system', { __esModule: true, File: class { constructor() { this.size = 1024; } } });

const calls = [];
registerStub('@/services/api/client', {
  __esModule: true,
  async apiGet(url) { calls.push({ method: 'GET', url }); return {}; },
  async apiPost(url) { calls.push({ method: 'POST', url }); return undefined; },
  async apiDelete(url) { calls.push({ method: 'DELETE', url }); return undefined; },
  apiClient: { get: async () => ({ data: [] }), put: async () => ({}), delete: async () => ({}) },
});
registerStub('@/features/social/social.api', {
  __esModule: true,
  socialApi: { async resolveContentAuthorIdentities() { return []; } },
});

const { storyApi } = require(PROJECT_ROOT + '/src/features/story/story.api.ts');

const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
const viewer = read('app/(story)/[id].tsx');
const sheet = read('components/story/StoryActionsSheet.tsx');

const { scenario, runAll } = createRunner();

scenario('Supprimer une story appelle DELETE /stories/{id}', async (check) => {
  calls.length = 0;
  await storyApi.remove('11111111-1111-4111-8111-111111111111');

  check('une seule requête', calls.length === 1, String(calls.length));
  check('la méthode est DELETE', calls[0].method === 'DELETE', calls[0].method);
  check('la route est celle de la story',
    calls[0].url === '/stories/11111111-1111-4111-8111-111111111111', calls[0].url);
});

scenario('Sa propre story : supprimer, en rouge, avec confirmation', (check) => {
  check('l\'option existe', sheet.includes('Supprimer la story'));
  /*
   * MISE A JOUR AP 2.7 c. La couleur ne vient plus d'une constante de module
   * mais du jeton `themeColors.dark.danger` : le rouge de la marque ne donnait
   * que 3,8:1 sur la rangee de la feuille, sous les 4,5:1 de WCAG AA. Ce qui
   * compte reste « l'option destructrice se distingue des autres ».
   */
  check('elle est en rouge destructeur, pris au theme', /danger: themeColors\.dark\.danger/.test(sheet));
  check('et c\'est elle qui colore l\'option', /color=\{SHEET\.danger\}/.test(sheet));
  check('plus aucun rouge ecrit a la main', !/#EF4444/.test(sheet));
  check('elle n\'est proposée qu\'au propriétaire', /isOwnStory \? \(\s*<SheetAction/.test(sheet));
  check('la confirmation demande « Supprimer cette story ? »',
    viewer.includes("Alert.alert('Supprimer cette story ?'"), 'confirmation absente');
  check('les deux choix sont Supprimer et Annuler',
    /text: 'Supprimer'/.test(viewer) && /text: 'Annuler'/.test(viewer));
  check('après suppression, on passe à la suivante ou on ferme',
    /remaining\.length === 0.*router\.back\(\)/s.test(viewer));
});

scenario('La story d\'un autre : sourdine et signalement, jamais la suppression', (check) => {
  check('la sourdine est proposée', sheet.includes('Mettre en sourdine'));
  check('le signalement aussi', sheet.includes('Signaler la story'));
  check('la sourdine utilise le mécanisme existant', /socialApi\.muteUser\(/.test(viewer));
  check('le signalement utilise la feuille existante', /<FeedReportSheet/.test(viewer));
  check('la cible du signalement est la story', /type: 'STORY'/.test(viewer));
  // Les deux jeux d'options ne se croisent jamais : le propriétaire ne voit pas
  // « signaler », et un tiers ne voit pas « supprimer ».
  check('aucun mélange des deux jeux', /\) : \(\s*<>/.test(sheet));
});

scenario('Menu ouvert : la story est en pause, minuterie ET vidéo', (check) => {
  // CP 1.2 a ajoute `!screenActive` en tete des deux conditions : la garantie
  // d'origine est inchangee, la pause couvre en plus le focus et l'arriere-plan.
  check('la minuterie s\'arrête',
    /if \(!currentStoryId \|\| !screenActive \|\| isPaused \|\| viewersOpen \|\| menuOpen \|\| reportOpen\) return;/.test(viewer));
  check('la vidéo aussi',
    /paused=\{!screenActive \|\| isPaused \|\| viewersOpen \|\| menuOpen \|\| reportOpen\}/.test(viewer));
  check('changer de story referme le menu', /setMenuOpen\(false\);\s*\n\s*setReportOpen\(false\);/.test(viewer));
});

scenario('Une story mise en sourdine sort de l\'anneau', (check) => {
  const hook = read('features/story/useStory.ts');
  check('l\'anneau filtre les comptes en sourdine',
    /select: \(res\) => res\.data\.filter\(\(story\) => !muted\.has\(String\(story\.author\.id\)\)\)/.test(hook));
  check('la liste des sourdines vient du mécanisme existant', /socialApi\.getMutedUsers\(\)/.test(hook));
  check('une sourdine illisible ne vide pas l\'anneau', /return \[\] as string\[\];/.test(hook));
});

runAll();
