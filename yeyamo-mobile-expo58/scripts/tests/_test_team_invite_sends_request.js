/**
 * 3b.1 g — l'invitation par @identifiant doit PARTIR, et un défaut local ne doit
 * jamais accuser le serveur.
 *
 * <p><strong>Le constat.</strong> L'écran affichait « le problème est de notre
 * côté », mais AUCUNE requête `staff/by-handle` n'apparaît à la passerelle en huit
 * heures. L'échec se produit donc dans l'application, avant l'envoi.</p>
 *
 * <p><strong>Ce que je n'ai pas pu trancher.</strong> Entre `partnerId` absent et
 * `eventId` vide, le journal Expo fourni ne départage pas : il porte la session
 * d'un explorateur (auth 4), pas celle du partenaire. J'ai donc fermé la CLASSE
 * entière — les quatre appels refusent désormais de construire une URL avec un
 * identifiant manquant, et la trace nomme lequel manquait.</p>
 *
 * Execution :  node scripts/tests/_test_team_invite_sends_request.js
 */

'use strict';

const assert = require('assert');
const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

/** Le client HTTP, doublé : on regarde ce qui PART, et vers quelle URL. */
const sent = [];
registerStub('@/services/api/client', {
  apiGet: async (url) => { sent.push({ method: 'GET', url }); return []; },
  apiPost: async (url, body) => { sent.push({ method: 'POST', url, body }); return {}; },
  apiDelete: async (url) => { sent.push({ method: 'DELETE', url }); return undefined; },
});

require('sucrase/register/ts');
const { eventStaffApi, MissingIdentifierError } = require(
  PROJECT_ROOT + '/src/features/partner-events/staff.api.ts');
const { readTeamInvite } = require(PROJECT_ROOT + '/src/features/partner-events/team-invite.ts');

const { scenario, runAll } = createRunner('3b.1 g — invitation par @identifiant');

const PARTNER = 'd37633a9-3547-461a-9c93-b40b49f0649c';
const EVENT = '88266aca-0000-0000-0000-000000000000';

function reset() { sent.length = 0; }

// ---- la requête part, et avec la bonne URL -------------------------------

scenario('Une invitation par @identifiant part vraiment', async () => {
  reset();
  const target = readTeamInvite('@scanneur-officiel');
  await eventStaffApi.addByHandle(PARTNER, EVENT, target.value);

  assert.equal(sent.length, 1, 'une requête, et une seule');
  assert.equal(sent[0].method, 'POST');
  assert.equal(sent[0].url, `/partners/${PARTNER}/tickets/staff/by-handle`);
  assert.deepEqual(sent[0].body, { handle: 'scanneur-officiel', eventId: EVENT });
});

scenario('Le « @ » de tête ne part jamais au serveur', async () => {
  reset();
  await eventStaffApi.addByHandle(PARTNER, EVENT, '@scanneur-officiel');
  assert.equal(sent[0].body.handle, 'scanneur-officiel');

  reset();
  await eventStaffApi.addByHandle(PARTNER, EVENT, '  @Scanneur-Officiel  ');
  assert.equal(sent[0].body.handle, 'Scanneur-Officiel', 'seuls les espaces et le @ sont retirés');
});

// ---- aucune URL avec « undefined » ---------------------------------------

scenario('Un partnerId absent n’envoie RIEN, et le dit', async () => {
  for (const missing of [undefined, null, '', '   ', 'undefined']) {
    reset();
    let caught = null;
    try {
      await eventStaffApi.addByHandle(missing, EVENT, 'scanneur-officiel');
    } catch (error) {
      caught = error;
    }
    assert.ok(caught instanceof MissingIdentifierError, `partnerId=${JSON.stringify(missing)}`);
    assert.equal(caught.field, 'partnerId');
    assert.equal(sent.length, 0, 'aucune requête ne doit partir');
  }
});

scenario('Un eventId absent n’envoie rien non plus', async () => {
  reset();
  let caught = null;
  try {
    await eventStaffApi.addByHandle(PARTNER, '', 'scanneur-officiel');
  } catch (error) {
    caught = error;
  }
  assert.equal(caught.field, 'eventId');
  assert.equal(sent.length, 0);
});

scenario('Les QUATRE appels du module sont gardés', async () => {
  // C'est la classe de défauts qui est fermée, pas seulement le cas signalé.
  const calls = [
    () => eventStaffApi.list(undefined, EVENT),
    () => eventStaffApi.addByEmail(undefined, EVENT, 'a@exemple.test'),
    () => eventStaffApi.addByHandle(undefined, EVENT, 'scanneur'),
    () => eventStaffApi.remove(undefined, EVENT, 'assignment-1'),
  ];
  for (const call of calls) {
    reset();
    let caught = null;
    try { await call(); } catch (error) { caught = error; }
    assert.ok(caught instanceof MissingIdentifierError, 'chaque appel doit refuser');
    assert.equal(sent.length, 0);
  }
});

scenario('Plus aucune URL ne peut contenir « undefined »', () => {
  const source = fs.readFileSync(
    path.join(PROJECT_ROOT, 'src/features/partner-events/staff.api.ts'), 'utf8');
  // `partnerId!` est une assertion TypeScript : elle disparaît à l'exécution et
  // ne protège donc de rien. C'est elle qui laissait passer `undefined`.
  const code = source.split('\n').map((line) => line.replace(/^\s*\*.*$/, '')).join('\n');
  assert.ok(!/\$\{partnerId\}/.test(code), 'plus d’interpolation nue');
  assert.ok(!/partnerId!/.test(code), 'plus d’assertion non nulle');
  assert.equal((code.match(/required\(partnerId, 'partnerId'\)/g) ?? []).length, 4);
});

// ---- le message ne doit jamais accuser le serveur -------------------------

scenario('Un défaut local n’affiche pas « erreur serveur »', () => {
  const error = new MissingIdentifierError('partnerId');
  assert.equal(error.kind, 'client', 'jamais classé comme une panne serveur');
  assert.ok(!/serveur/i.test(error.message), `message : ${error.message}`);
  assert.ok(error.message.includes('espace partenaire'), 'il dit ce qui se passe');
  assert.ok(/[Rr]éessayez/.test(error.message), 'et ce qu’il faut faire');
  // Le champ manquant sert la trace, et n'est jamais affiché.
  assert.equal(error.field, 'partnerId');
  assert.ok(!error.message.includes('partnerId'));
});

runAll();
