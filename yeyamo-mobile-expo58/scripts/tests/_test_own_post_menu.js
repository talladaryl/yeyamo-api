/**
 * C6c P1 — les options du menu « ⋯ » de SA publication.
 *
 * <p>Ce que ce harnais fixe : les six options, leur ORDRE, les deux libellés qui
 * changent d'état, le masquage de « Partager en story » sans média, et le fait
 * que les deux options dont l'état n'est pas encore lu sont présentes mais
 * inactives — montrer « Épingler » sur une publication déjà épinglée ferait agir
 * la personne à l'envers.</p>
 *
 * <p>Tourne contre le VRAI `features/post/own-post-actions.ts`, partagé par la
 * carte du fil et la page de détail.</p>
 *
 * Execution :  node scripts/tests/_test_own_post_menu.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { ownPostActions } = require(PROJECT_ROOT + '/src/features/post/own-post-actions.ts');

const { scenario, runAll } = createRunner();

const keys = (state) => ownPostActions(state).map((action) => action.key).join(',');
const labelOf = (state, key) => (ownPostActions(state).find((action) => action.key === key) || {}).label;
const disabledOf = (state, key) => (ownPostActions(state).find((action) => action.key === key) || {}).disabled;

const KNOWN = { pinned: false, commentsEnabled: true, hasMedia: true, archived: false };

scenario('Les six options, dans l\'ordre demandé', (check) => {
  check('ordre exact',
    keys(KNOWN) === 'pin,edit-caption,comments,share-story,archive,delete', keys(KNOWN));
  check('« Supprimer » est la dernière',
    ownPostActions(KNOWN)[ownPostActions(KNOWN).length - 1].key === 'delete');
  check('et elle est rouge',
    ownPostActions(KNOWN)[ownPostActions(KNOWN).length - 1].tone === 'destructive');
  check('elle seule est destructrice',
    ownPostActions(KNOWN).filter((action) => action.tone === 'destructive').length === 1);
});

scenario('Les libellés suivent l\'état lu chez le serveur', (check) => {
  check('non épinglée', labelOf(KNOWN, 'pin') === 'Épingler sur mon profil', labelOf(KNOWN, 'pin'));
  check('épinglée',
    labelOf({ ...KNOWN, pinned: true }, 'pin') === 'Désépingler',
    labelOf({ ...KNOWN, pinned: true }, 'pin'));
  check('commentaires ouverts',
    labelOf(KNOWN, 'comments') === 'Désactiver les commentaires', labelOf(KNOWN, 'comments'));
  check('commentaires fermés',
    labelOf({ ...KNOWN, commentsEnabled: false }, 'comments') === 'Activer les commentaires',
    labelOf({ ...KNOWN, commentsEnabled: false }, 'comments'));
  check('le libellé de la description est celui du cahier des charges',
    labelOf(KNOWN, 'edit-caption') === 'Modifier la description', labelOf(KNOWN, 'edit-caption'));
  check('et celui de la suppression aussi',
    labelOf(KNOWN, 'delete') === 'Supprimer la publication', labelOf(KNOWN, 'delete'));
});

scenario('« Partager en story » est masquée sans média', (check) => {
  const withoutMedia = { ...KNOWN, hasMedia: false };
  check('absente', keys(withoutMedia).indexOf('share-story') === -1, keys(withoutMedia));
  check('les cinq autres restent',
    keys(withoutMedia) === 'pin,edit-caption,comments,archive,delete', keys(withoutMedia));
});

scenario('État pas encore lu : visible, mais inactif', (check) => {
  const unknown = { hasMedia: true };
  check('les six options sont là',
    keys(unknown) === 'pin,edit-caption,comments,share-story,archive,delete', keys(unknown));
  check('épingler est inactif', disabledOf(unknown, 'pin') === true);
  check('commentaires est inactif', disabledOf(unknown, 'comments') === true);
  // Le defaut qu'on evite : un libelle devine. Les deux gardent leur libelle
  // d'action par defaut, mais on ne peut pas les actionner.
  check('modifier reste actif', !disabledOf(unknown, 'edit-caption'));
  check('supprimer reste actif', !disabledOf(unknown, 'delete'));
  check('une fois l\'état lu, épingler s\'active', disabledOf(KNOWN, 'pin') === undefined || disabledOf(KNOWN, 'pin') === false);
});

scenario('Publication archivée : désarchiver, et pas d\'épingle', (check) => {
  const archived = { ...KNOWN, archived: true };
  check('« Désarchiver » remplace « Archiver »',
    labelOf(archived, 'archive') === 'Désarchiver', labelOf(archived, 'archive'));
  // Le serveur refuse d'epingler une publication archivee : l'option n'est pas
  // proposee plutot que proposee puis refusee.
  check('pas d\'option épingler', keys(archived).indexOf('pin') === -1, keys(archived));
  check('pas de partage en story non plus', keys(archived).indexOf('share-story') === -1, keys(archived));
  check('ordre restant',
    keys(archived) === 'edit-caption,comments,archive,delete', keys(archived));
});

runAll();
