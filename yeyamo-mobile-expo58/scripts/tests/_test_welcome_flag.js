/**
 * C1 S5 — le message d'accueil ne se montre qu'une fois, par compte et par appareil.
 *
 * L'invariant qui compte : le drapeau survit a une deconnexion. Il est stocke hors
 * de `secureStore.KEYS`, donc ni `clearAuthSession()` ni `clearAll()` ne le
 * parcourent. Si un jour quelqu'un ajoute la cle a cette table, le scenario 4
 * tombe.
 *
 * Execution :  node _test_welcome_flag.js
 */

'use strict';

const path = require('path');
/** La racine du projet : ce fichier vit dans `scripts/tests/` (C2 F5). */
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { memory, secureStore, createRunner } = require('./_test_bootstrap');

const {
  hasSeenWelcome, markWelcomeSeen, firstNameOf,
} = require(PROJECT_ROOT + '/src/features/onboarding/welcome.storage.ts');

const { scenario, runAll } = createRunner();

scenario('1. le prenom est le premier mot du nom d\'affichage', async (check) => {
  check('deux mots', firstNameOf('Daryl Talla') === 'Daryl', String(firstNameOf('Daryl Talla')));
  check('un seul mot', firstNameOf('Daryl') === 'Daryl', String(firstNameOf('Daryl')));
  check('espaces en trop', firstNameOf('   Daryl   Talla ') === 'Daryl', String(firstNameOf('   Daryl   Talla ')));
  check('vide : aucun prenom', firstNameOf('') === null, String(firstNameOf('')));
  check('espaces seuls : aucun prenom', firstNameOf('   ') === null, String(firstNameOf('   ')));
  check('absent : aucun prenom', firstNameOf(null) === null && firstNameOf(undefined) === null);
  check('une adresse e-mail n\'est JAMAIS un prenom',
    firstNameOf('quelqu.un@exemple.com') === null, String(firstNameOf('quelqu.un@exemple.com')));
});

scenario('2. montre une fois, puis plus jamais', async (check) => {
  memory.clear();
  check('jamais vu au depart', (await hasSeenWelcome('42')) === false);
  await markWelcomeSeen('42');
  check('vu apres fermeture', (await hasSeenWelcome('42')) === true);
  check('la cle attendue est posee', memory.has('yeyamo.welcome.shown.42'),
    JSON.stringify([...memory.keys()]));
});

scenario('3. deux comptes sur le meme appareil sont independants', async (check) => {
  memory.clear();
  await markWelcomeSeen('42');
  check('le premier compte a vu le message', (await hasSeenWelcome('42')) === true);
  check('le second ne l\'a pas vu', (await hasSeenWelcome('77')) === false);
});

scenario('4. le drapeau survit a une deconnexion ET a un vidage complet', async (check) => {
  memory.clear();
  memory.set(secureStore.KEYS.AUTH_TOKEN, 'a0');
  await markWelcomeSeen('42');

  await secureStore.clearAuthSession();
  check('la deconnexion efface bien le jeton', !memory.has(secureStore.KEYS.AUTH_TOKEN));
  check('le drapeau reste apres deconnexion', (await hasSeenWelcome('42')) === true);

  await secureStore.clearAll();
  check('le drapeau reste apres un vidage complet', (await hasSeenWelcome('42')) === true);

  check('la cle n\'est pas dans secureStore.KEYS',
    !Object.values(secureStore.KEYS).some((key) => String(key).includes('welcome')),
    JSON.stringify(Object.values(secureStore.KEYS)));
});

scenario('5. sans identifiant, rien n\'est montre et rien n\'est ecrit', async (check) => {
  memory.clear();
  check('aucun message sans identifiant', (await hasSeenWelcome('')) === true);
  await markWelcomeSeen('');
  check('aucune cle ecrite', memory.size === 0, JSON.stringify([...memory.keys()]));
});

runAll();
