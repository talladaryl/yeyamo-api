/**
 * H2 3.x — le bouton RETOUR matériel d'Android, dans les parcours de création.
 *
 * <p><strong>Ce que cela ferme.</strong> `BackHandler` n'était utilisé nulle part
 * dans le dépôt : le bouton retour du téléphone — et le geste de balayage depuis
 * le bord — quittaient l'écran de création **sans un mot**. Les flèches de retour
 * des écrans, elles, demandaient confirmation. Un même geste, deux
 * comportements, et la saisie perdue dans un seul des deux cas.</p>
 *
 * <p>Ce harnais tourne contre la VRAIE règle, `use-discard-guard.ts`, avec un
 * `BackHandler` et un `Alert` doublés.</p>
 *
 * Execution :  node scripts/tests/_test_discard_guard.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const assert = require('assert');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

/** Ce que le crochet appelle de react-native, et rien de plus. */
const handlers = [];
const alerts = [];
let platform = 'android';
registerStub('react-native', {
  get Platform() { return { OS: platform }; },
  Alert: { alert: (title, message, buttons) => alerts.push({ title, message, buttons }) },
  BackHandler: {
    addEventListener: (event, handler) => {
      handlers.push({ event, handler });
      return { remove: () => { handlers.length = 0; } };
    },
  },
});

require('sucrase/register/ts');
const { useDiscardGuard, DISCARD_TITLE, DISCARD_MESSAGE } = require(
  PROJECT_ROOT + '/src/features/navigation/use-discard-guard.ts');

const { scenario, runAll } = createRunner('H2 3.x — garde du retour matériel');

/**
 * Le crochet, exécuté hors de React.
 *
 * <p>`useRef`, `useCallback` et `useEffect` sont remplacés par leur
 * comportement : la référence garde la dernière valeur, le rappel est rendu tel
 * quel, et l'effet s'exécute une fois. C'est exactement ce que fait React pour un
 * montage, et c'est ce que cette règle promet — un abonnement posé une fois, une
 * décision relue à chaque appui.</p>
 */
function mount(options) {
  const React = require('react');
  const refs = [];
  let index = 0;
  const original = { useRef: React.useRef, useCallback: React.useCallback, useEffect: React.useEffect };
  React.useRef = (initial) => {
    if (!refs[index]) refs[index] = { current: initial };
    return refs[index++];
  };
  React.useCallback = (fn) => fn;
  React.useEffect = (fn) => { fn(); };
  try {
    index = 0;
    return useDiscardGuard(options);
  } finally {
    Object.assign(React, original);
  }
}

function reset(os = 'android') {
  handlers.length = 0;
  alerts.length = 0;
  platform = os;
}

scenario('Sur Android, un retour avec saisie en cours demande confirmation', () => {
  reset();
  let discarded = false;
  mount({ hasUnsavedWork: true, onDiscard: () => { discarded = true; } });

  assert.equal(handlers.length, 1, 'un seul abonnement');
  assert.equal(handlers[0].event, 'hardwareBackPress');

  const handled = handlers[0].handler();
  assert.equal(handled, true, 'vrai = l’événement est traité, l’écran ne se ferme pas');
  assert.equal(alerts.length, 1);
  assert.equal(alerts[0].title, DISCARD_TITLE);
  assert.equal(alerts[0].message, DISCARD_MESSAGE);
  assert.equal(discarded, false, 'rien n’est jeté tant que la personne n’a pas répondu');

  // Elle confirme : c'est seulement là que l'écran se ferme.
  alerts[0].buttons.find((button) => button.style === 'destructive').onPress();
  assert.equal(discarded, true);
});

scenario('Sans rien à perdre, le retour se comporte comme avant', () => {
  reset();
  mount({ hasUnsavedWork: false, onDiscard: () => undefined });

  assert.equal(handlers[0].handler(), false, 'faux = le système reprend la main');
  assert.equal(alerts.length, 0, 'aucune question inutile');
});

scenario('Pendant un envoi, la garde se retire', () => {
  reset();
  mount({ hasUnsavedWork: true, enabled: false, onDiscard: () => undefined });

  assert.equal(handlers[0].handler(), false);
  assert.equal(alerts.length, 0);
});

scenario('Sur iOS, aucun abonnement n’est posé', () => {
  reset('ios');
  const guard = mount({ hasUnsavedWork: true, onDiscard: () => undefined });

  assert.equal(handlers.length, 0, 'iOS n’a pas de bouton matériel');
  // La règle reste appelable : la flèche de l'écran pose la même question.
  assert.equal(guard(), true);
  assert.equal(alerts.length, 1);
});

scenario('Le titre et la phrase peuvent être ceux de l’écran', () => {
  reset();
  mount({
    hasUnsavedWork: true,
    title: 'Quitter la création ?',
    message: 'Votre brouillon est enregistré.',
    onDiscard: () => undefined,
  });

  handlers[0].handler();
  assert.equal(alerts[0].title, 'Quitter la création ?');
  assert.equal(alerts[0].message, 'Votre brouillon est enregistré.');
});

// ---- les trois parcours sont bien gardés ---------------------------------

scenario('Les trois parcours de création posent la garde', () => {
  const code = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
  for (const relative of [
    'src/app/(partner-dashboard)/events/create.tsx',
    'src/app/(partner-dashboard)/offers/create.tsx',
    'src/app/(partner)/add-place-step1.tsx',
  ]) {
    const source = code(relative);
    assert.ok(source.includes('useDiscardGuard({'), `${relative} ne pose pas la garde`);
    assert.ok(source.includes("from '@/features/navigation/use-discard-guard'"), relative);
  }
});

scenario('Aucun écran ne s’abonne à BackHandler de son côté', () => {
  // Une seule règle, un seul abonnement : deux gardes sur un même écran
  // poseraient deux questions pour un seul appui.
  const offenders = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (/\.tsx?$/.test(entry.name) && relative !== 'src/features/navigation/use-discard-guard.ts') {
        if (fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').includes('BackHandler')) {
          offenders.push(relative);
        }
      }
    }
  };
  ['src/app', 'src/components', 'src/features'].forEach(walk);
  assert.deepEqual(offenders, [], `abonnements directs : ${offenders.join(', ')}`);
});

runAll();
