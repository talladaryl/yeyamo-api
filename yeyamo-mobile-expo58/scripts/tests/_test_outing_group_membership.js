/**
 * AP 2.3 — OutingGroupButtonMatchesMembershipTest.
 *
 * <p><strong>Le défaut corrigé.</strong> Le fil affichait « Accéder au groupe »
 * sur TOUTE publication de sortie, sans aucun contrôle d'appartenance
 * (`VerticalFeedItem.tsx` : `{isOuting ? <PostActionButton …`), alors que la page
 * de l'événement le conditionne depuis T2-C à `event.is_participating`. Un
 * non-membre appuyait dessus et recevait
 * `403 "User is not an active conversation member"` de messaging-service —
 * exactement ce que le journal Expo montre sur la sortie 685c627f.</p>
 *
 * <p><strong>Pourquoi un non-membre va à la PAGE.</strong> La projection du fil ne
 * porte pas l'appartenance : elle n'a ni colonne ni événement pour cela. Plutôt
 * que de l'inventer, l'action le reconnaît — un `isParticipating` absent vaut « on
 * ne sait pas », donc « Rejoindre la sortie », et la page sait déjà afficher le bon
 * état : rejoindre, complet, ou terminée. C'est le même arbitrage que la décision
 * D3 : un clic de plus pour un membre vaut mieux qu'un bouton qui ne mène nulle
 * part.</p>
 *
 * Exécution :  node scripts/tests/_test_outing_group_membership.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const { activityActionFor, feedActionLabel } =
  require(PROJECT_ROOT + '/src/features/events/activity-action.ts');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));

scenario('Un membre confirmé ouvre le groupe', (check) => {
  const action = activityActionFor('OUTING', true);
  check('le libellé mène au groupe', action.label === feedActionLabel('OUTING'));
  check('et l\'action l\'ouvre vraiment', action.opensGroup === true);
  check('le type reste une sortie', action.kind === 'OUTING');
});

scenario('Un non-membre voit « Rejoindre la sortie »', (check) => {
  const action = activityActionFor('OUTING', false);
  check('le libellé invite à rejoindre', action.label === 'Rejoindre la sortie');
  check('et n\'ouvre AUCUN groupe', action.opensGroup === false);
  check('le type reste une sortie', action.kind === 'OUTING');
});

scenario('Une appartenance inconnue est traitée comme un refus', (check) => {
  [undefined, null].forEach((unknown) => {
    const action = activityActionFor('OUTING', unknown);
    check(`${String(unknown)} ne doit pas ouvrir le groupe`, action.opensGroup === false);
    check(`${String(unknown)} invite à rejoindre`, action.label === 'Rejoindre la sortie');
  });
  // Et jamais l'inverse : une valeur vraie seule ouvre.
  check('seul `true` ouvre le groupe', activityActionFor('OUTING', true).opensGroup === true);
});

scenario('Un événement n\'a jamais de groupe, quelle que soit l\'appartenance', (check) => {
  [true, false, undefined].forEach((membership) => {
    const action = activityActionFor('EVENT', membership);
    check(`EVENT (${String(membership)}) n'ouvre pas de groupe`, action.opensGroup === false);
    check(`EVENT (${String(membership)}) mène à la page`, action.label === feedActionLabel('EVENT'));
  });
  // La règle D3 tient : un sous-type absent ou inconnu n'est pas une sortie.
  check('un sous-type nul reste un événement', activityActionFor(null, true).kind === 'EVENT');
  check('un sous-type inconnu aussi', activityActionFor('AUTRE_CHOSE', true).kind === 'EVENT');
});

scenario('Le fil n\'ouvre plus un groupe qu\'il ne connaît pas', (check) => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('le fil déclare ne pas connaître l\'appartenance',
    /activityActionFor\(post\.reference_subtype, undefined, language\)/.test(item));
  check('le bouton de groupe suit l\'action', /const isOuting = isActivity && activityAction\.opensGroup;/.test(item));
  check('et tout le reste mène à une page',
    /const opensActivityPage = isActivity && !activityAction\.opensGroup;/.test(item));
  check('l\'ancien nom trompeur a disparu', !/isPartnerEvent/.test(item));
});

scenario('La page de l\'événement, elle, connaît l\'appartenance', (check) => {
  const screen = read('src/app/(events)/[id].tsx');
  check('le bouton de groupe y est conditionné',
    /activityKind === 'OUTING' && event\.is_participating/.test(screen));
  check('un 403 y dit la vraie raison', require('./_i18n_phrase').emploieLaPhrase(screen, 'events.joinToOpenGroup'));
  check('une sortie terminée garde son bouton, désactivé', /disabled=\{closed\}/.test(screen));
});

runAll();
