/**
 * 3b.1 a (décision D3) — une publication automatique d'événement porte
 * TOUJOURS « Voir l'événement ».
 *
 * <p><strong>Ce que la production a montré.</strong> La publication
 * `fca662e7` de « Concert Daryl » — un ÉVÉNEMENT — affichait « Accéder au
 * groupe » vers un groupe qui n'existe pas : un événement n'en a pas en V1
 * (décision T2-C). Côté content-service le post porte bien
 * `reference_subtype = EVENT` ; côté feed-service la colonne est NULL, parce que
 * les migrations V13 et V14 ont ajouté les colonnes sans recopier les valeurs des
 * publications existantes.</p>
 *
 * <p><strong>La règle est inversée, et c'est une décision de Daryl.</strong> En
 * phase 2 j'avais décidé qu'un sous-type absent valait « sortie » — une référence
 * `EVENT` d'avant T2-C ne pouvait être qu'une sortie. D3 renverse : seul un
 * `OUTING` EXPLICITE mène au groupe. Le pire cas devient « un clic de plus pour
 * rejoindre un groupe » au lieu de « un bouton qui ne mène nulle part », et la
 * page de détail sait déjà afficher le groupe d'une sortie.</p>
 *
 * Execution :  node scripts/tests/_test_event_auto_post_action.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

/**
 * Le même fichier, sans ses commentaires.
 *
 * <p>Ceux-ci CITENT l'ancien ternaire pour expliquer ce qui a été retiré : les
 * lire reviendrait à interdire d'expliquer la correction.</p>
 */
const code = (relative) => read(relative)
  .replace(/\/\*[\s\S]*?\*\//g, '')
  .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
  .split('\n')
  .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
  .join('\n');

const { activityActionFor, feedActionLabel } = require(
  PROJECT_ROOT + '/src/features/events/activity-action.ts');
const { postReferenceCard } = require(PROJECT_ROOT + '/src/features/post/post-reference.ts');

const { scenario, runAll } = createRunner('3b.1 a (D3) — action d’une activité');

// ---- les trois cas que D3 nomme -------------------------------------------

scenario('EVENT : « Voir l’événement », jamais le groupe', () => {
  const action = activityActionFor('EVENT');
  assert.equal(action.label, "Voir l'événement");
  assert.equal(action.opensGroup, false);
  assert.equal(action.kind, 'EVENT');
});

scenario('NULL : « Voir l’événement » aussi — c’est l’inversion de D3', () => {
  // C'est exactement le cas de production : feed_posts.reference_subtype NULL.
  for (const absent of [null, undefined, '', '   ']) {
    const action = activityActionFor(absent);
    assert.equal(action.label, "Voir l'événement", `sous-type ${JSON.stringify(absent)}`);
    assert.equal(action.opensGroup, false);
  }
  // Et une valeur inconnue se comporte pareil : on ne devine pas un groupe.
  assert.equal(activityActionFor('PARTY').opensGroup, false);
});

scenario('OUTING explicite ET membre : « Accéder au groupe », et lui seul', () => {
  /*
   * MISE A JOUR AP 2.3. Le sous-type ne suffit plus : messaging-service refuse
   * en 403 « User is not an active conversation member » quand on n'a pas
   * rejoint. L'appartenance est donc le SECOND argument, et le groupe ne
   * s'ouvre que pour `true`.
   */
  const action = activityActionFor('OUTING', true);
  assert.equal(action.label, 'Accéder au groupe');
  assert.equal(action.opensGroup, true);
  // La casse et les espaces ne décident pas d'un bouton.
  assert.equal(activityActionFor(' outing ', true).opensGroup, true);
  assert.equal(activityActionFor('Outing', true).opensGroup, true);
  // Et sans appartenance connue, la même sortie mène à sa PAGE.
  for (const unknown of [undefined, null, false]) {
    const guest = activityActionFor('OUTING', unknown);
    assert.equal(guest.kind, 'OUTING', `appartenance ${JSON.stringify(unknown)}`);
    assert.equal(guest.label, 'Rejoindre la sortie');
    assert.equal(guest.opensGroup, false);
  }
});

scenario('Les deux libellés restent ceux de T2-C', () => {
  assert.equal(feedActionLabel('OUTING'), 'Accéder au groupe');
  assert.equal(feedActionLabel('EVENT'), "Voir l'événement");
});

// ---- une seule règle, trois surfaces ---------------------------------------

scenario('Le fil, le détail et le profil lisent la MÊME règle', () => {
  const feed = code('src/components/feed/VerticalFeedItem.tsx');
  assert.ok(feed.includes('activityActionFor(post.reference_subtype,'));
  // Plus aucun ternaire local : c'est lui qui avait divergé.
  assert.ok(!feed.includes("post.reference_subtype === 'EVENT' ? 'EVENT' : 'OUTING'"));

  const reference = code('src/features/post/post-reference.ts');
  assert.ok(reference.includes("activity.kind === 'OUTING' ? activity.label"),
    'le détail appliquait déjà la bonne règle, mais la réécrivait pour son compte');
  // AP 2.3 : plus aucun libellé de groupe écrit à la main hors de la règle.
  assert.ok(!reference.includes("? 'Accéder au groupe'"), 'le libellé vient de la règle partagée');
});

scenario('La carte d’association suit la même décision', () => {
  // `postReferenceCard` sert le détail d'une publication ET la grille du profil.
  const asEvent = postReferenceCard({
    referenceType: 'EVENT', referenceId: '88266aca', referenceTitle: 'Concert Daryl', activityKind: 'EVENT',
  });
  assert.equal(asEvent.action, 'Voir l’événement');

  const asOuting = postReferenceCard({
    referenceType: 'EVENT', referenceId: '685c627f', referenceTitle: 'Sortie', activityKind: 'OUTING',
  });
  /*
   * MISE A JOUR AP 2.3. La carte n'a JAMAIS ouvert le groupe : sa destination
   * est la page de l'activité. Elle en portait pourtant le libellé, et la carte
   * ne connaît pas l'appartenance — elle dit donc « Rejoindre la sortie ».
   */
  assert.equal(asOuting.action, 'Rejoindre la sortie');

  // Sous-type absent : la page de l'activité, comme D3 le demande.
  const unknown = postReferenceCard({
    referenceType: 'EVENT', referenceId: '88266aca', referenceTitle: 'Concert Daryl', activityKind: null,
  });
  assert.equal(unknown.action, 'Voir l’événement');
});

scenario('Un événement ouvre sa page, une sortie rejoint sa conversation', () => {
  const feed = read('src/components/feed/VerticalFeedItem.tsx');
  const eventButton = feed.slice(feed.indexOf('{opensActivityPage ?'));
  const block = eventButton.slice(0, eventButton.indexOf('/> : null}'));
  assert.ok(block.includes('openDetail(`/(events)/${post.reference_id}`'));
  assert.ok(!block.includes('onOpenOutingGroup'), 'un événement n’a pas de groupe en V1');

  const outingButton = feed.slice(feed.indexOf('{isOuting ?'));
  assert.ok(outingButton.slice(0, outingButton.indexOf('/> : null}')).includes('onOpenOutingGroup(postId)'));
});

// ---- le rattrapage serveur, qui rend la règle inutile à terme -------------

scenario('Le rattrapage remplit les sous-types restés nuls', () => {
  const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
  const backfill = fs.readFileSync(path.join(SERVER_ROOT,
    'feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/infrastructure/backfill/ReferenceBackfill.java'),
    'utf8');
  // Il ne remplit QUE les nuls : une valeur présente vient d'un événement plus
  // récent que ce que la route interne rend.
  assert.ok(backfill.includes('if (post.getReferenceSubtype() == null && reference.subtype() != null)'));
  assert.ok(backfill.includes('if (post.getReferenceState() == null && reference.state() != null)'));
  // Et il ne bloque jamais le démarrage.
  assert.ok(backfill.includes('catch (RuntimeException failure)'));
  assert.ok(backfill.includes('FEED_REFERENCE_BACKFILL_POSTPONED'));
});

runAll();
