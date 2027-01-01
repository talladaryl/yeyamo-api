/**
 * H2 1.3 - Le parcours de création d'un événement, et ce qui l'arrêtait.
 *
 * <p><strong>Le constat.</strong> « Concert Tayc »
 * (`0ebeacc3-fe50-41cb-82b8-bcf195b87d6e`, propriétaire 57) est resté DRAFT. La
 * cause est une chaîne de trois défauts, et chacun suffit à bloquer :</p>
 * <ol>
 *   <li>un brouillon repris s'ouvre à l'étape des billets (3), donc l'étape
 *       « Date et lieu » n'est jamais revue — et sa validation, qui refuse un
 *       début passé, ne s'applique pas à la saisie reprise ;</li>
 *   <li>le serveur refuse alors de publier (`EVENT_START_IN_PAST`,
 *       `EventService:762`), mais ce code n'avait AUCUNE traduction française :
 *       le message brut partait tel quel, sans accents ;</li>
 *   <li>et `report()` n'ouvrait aucune étape sur ce code — contrairement au lieu
 *       et aux images —, donc l'organisateur n'avait nulle part où aller.</li>
 * </ol>
 *
 * Execution :  node scripts/tests/_test_event_creation_blockers.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const read = (root, relative) =>
  require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(root, relative), 'utf8')).replace(/\r\n/g, '\n');
const code = (relative) =>
  read(PROJECT_ROOT, relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

const { SERVER_ERROR_CODES } = require(PROJECT_ROOT + '/src/services/api/server-error-codes.ts');
const { getUserMessage } = require(PROJECT_ROOT + '/src/services/api/errors.ts');
const { doualaToIso, doualaDatePart, doualaTimePart } = require(
  PROJECT_ROOT + '/src/features/partner-shared/douala-time.ts');

const { scenario, runAll } = createRunner('H2 1.3 - création d’un événement');

/** Une erreur Axios telle que le client la reçoit. */
function serverRefusal(code, message, status = 400) {
  const error = new Error(message);
  error.isAxiosError = true;
  error.name = 'AxiosError';
  error.response = { status, data: { code, message }, headers: {} };
  error.config = { url: '/events/x/publish', method: 'post' };
  return error;
}

// ---- 1. tous les codes du serveur sont traduits ---------------------------

scenario('Les codes d’erreur du parcours sont tous traduits en français', () => {
  // La liste est le contrat de compilation : un code absent n'a pas de message,
  // donc le message BRUT du serveur s'affiche.
  for (const expected of ['EVENT_START_IN_PAST', 'EVENT_CLOSED', 'EVENT_NOT_PARTNER_OWNED']) {
    assert.ok(SERVER_ERROR_CODES.includes(expected), `${expected} doit figurer dans le contrat`);
  }
});

scenario('Une date passée est expliquée en français, avec ce qu’il faut faire', () => {
  const message = getUserMessage(serverRefusal('EVENT_START_IN_PAST',
    'La date de debut doit etre dans le futur'));

  assert.notEqual(message, 'La date de debut doit etre dans le futur',
    'le message brut du serveur ne doit pas être montré');
  assert.ok(message.includes('passée'), 'accentué');
  assert.ok(/[Mm]odifiez/.test(message), 'et il dit quoi faire');
});

scenario('Un code sans traduction donne « réessayez », ce qui est pire qu’un mauvais accent', () => {
  /*
   * Ce que l'organisateur voyait vraiment. Un code absent du contrat ne retombe
   * PAS sur le message du serveur : il retombe sur un message générique qui
   * invite à réessayer. Or réessayer ne pouvait jamais marcher — la date était le
   * problème. C'est ce qui laisse un brouillon en DRAFT indéfiniment, et c'est la
   * raison pour laquelle la traduction d'un code n'est pas un détail de forme.
   */
  const message = getUserMessage(serverRefusal('UN_CODE_QUE_PERSONNE_NE_CONNAIT', 'Message du serveur'));
  assert.ok(/[Rr]éessayez/.test(message), `message générique attendu, reçu : ${message}`);
  assert.ok(!message.includes('Message du serveur'));
});

// ---- 2. l'écran ouvre l'étape où la correction se fait --------------------

scenario('Un refus pour date passée ouvre l’étape « Date et lieu »', () => {
  const screen = code('src/app/(partner-dashboard)/events/create.tsx');
  const report = screen.slice(screen.indexOf('const report = (error: unknown)'));
  const body = report.slice(0, report.indexOf('\n  };'));

  assert.ok(body.includes("'EVENT_START_IN_PAST'"), 'le code doit être traité');
  // Dans la même branche que le lieu, qui se corrige à la même étape.
  const placeBranch = body.slice(body.indexOf("'EVENT_PLACE_INVALID'"));
  assert.ok(placeBranch.includes("'EVENT_START_IN_PAST'") && placeBranch.includes('setStep(2)'));
});

scenario('Un brouillon dont la date est passée s’ouvre sur ses dates', () => {
  const screen = code('src/app/(partner-dashboard)/events/create.tsx');
  assert.ok(screen.includes('const startsInThePast = new Date(event.startAt).getTime() <= Date.now();'));
  const guard = screen.slice(screen.indexOf('const startsInThePast'));
  const block = guard.slice(0, guard.indexOf('setStep(3);'));
  assert.ok(block.includes('setStep(2);'), 'il s’ouvre à l’étape des dates, pas à celle des billets');
  assert.ok(block.includes('setFailure('), 'et il dit pourquoi');
});

scenario('Le tableau de bord mène à la correction de la date', () => {
  const screen = code('src/app/(partner-dashboard)/events/[id]/index.tsx');
  const branch = screen.slice(screen.indexOf("normalized.code === 'EVENT_START_IN_PAST'"));
  assert.ok(branch.includes("text: 'Modifier la date'"));
  assert.ok(branch.includes('/edit'), 'vers l’écran de modification, où la date se change');
});

// ---- 3. les heures : Douala à l'écran, UTC en base ------------------------

scenario('Une heure de Douala part en UTC, et revient identique', () => {
  // 19 h 00 à Douala = 18 h 00 UTC, toute l'année (UTC+1, sans heure d'été).
  const iso = doualaToIso('2027-01-15', '19:00');
  assert.equal(iso, '2027-01-15T18:00:00.000Z');
  // Et l'aller-retour ne décale rien : c'est ce que lit un brouillon repris.
  assert.equal(doualaDatePart(iso), '2027-01-15');
  assert.equal(doualaTimePart(iso), '19:00');
});

scenario('Une saisie incomplète ne produit aucune date', () => {
  // Le bouton « Continuer » reste inactif plutôt que d'envoyer une date fausse.
  assert.equal(doualaToIso('2027-01-15', ''), null);
  assert.equal(doualaToIso('', '19:00'), null);
  assert.equal(doualaToIso('15/01/2027', '19:00'), null);
});

// ---- 4. ce qui était déjà juste, et doit le rester ------------------------

scenario('Deux appuis sur « Continuer » ne créent qu’un seul événement', () => {
  const hook = code('src/features/partner-events/usePartnerEvents.ts');
  // La clé est tenue par une référence : tous les essais d'une même création la
  // partagent, et elle n'est remise à zéro qu'au succès (C3 M2.6).
  assert.ok(hook.includes('const attemptKey = useRef<string | null>(null);'));
  assert.ok(hook.includes('if (!attemptKey.current) attemptKey.current = createIdempotencyKey();'));
  assert.ok(hook.includes('attemptKey.current = null;'));
});

scenario('Publier deux fois ne publie qu’une fois', () => {
  const service = read(SERVER_ROOT,
    'event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java');
  const publish = service.slice(service.indexOf('public EventResponse publish('));
  const body = publish.slice(0, publish.indexOf('\n    /** Retour en brouillon'));
  assert.ok(body.includes('if (event.getStatus() == EventStatus.PUBLISHED) {'),
    'un événement déjà publié est rendu tel quel, sans second événement social');
  assert.ok(body.includes('requestSocialDistributionOnce(event)'));
});

scenario('Une saisie non enregistrée n’est pas perdue sans un mot', () => {
  const screen = code('src/app/(partner-dashboard)/events/create.tsx');
  const quit = screen.slice(screen.indexOf('const quit = () => {'));
  const body = quit.slice(0, quit.indexOf('\n  };'));
  assert.ok(body.includes("if (title.trim() || description.trim())"),
    'à l’étape 1, rien n’est encore enregistré côté serveur');
  assert.ok(body.includes("'Abandonner cette création ?'"));
});

runAll();
