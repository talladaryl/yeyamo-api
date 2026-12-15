/**
 * C7 E7 — l'échelle de reconnexion de la messagerie.
 *
 * <p>Constat serveur : « security_request_rejected code=ORIGIN_NOT_ALLOWED
 * path=/ws/messaging » toutes les 30 secondes, pour un même client. Le client,
 * c'est le mobile (`services/socket/reverb.client.ts`) : son échelle plafonnait
 * à 30 s, et le refus d'origine ne change pas d'une tentative à l'autre.</p>
 *
 * <p>La liste des origines autorisées n'est PAS touchée. Seule l'échelle change :
 * 5 s, 15 s, 60 s, puis 5 minutes.</p>
 *
 * Execution :  node scripts/tests/_test_ws_reconnect.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

registerStub('@/features/auth/auth.store', { __esModule: true, isDemoSession: () => false });

const { reverbClient } = require(PROJECT_ROOT + '/src/services/socket/reverb.client.ts');

const { scenario, runAll } = createRunner();

scenario('L\'échelle est 5 s, 15 s, 60 s, puis 5 minutes', (check) => {
  const delays = reverbClient.constructor.reconnectDelaysForTests();

  check('quatre marches', delays.length === 4, String(delays.length));
  check('la première est à 5 s', delays[0] === 5_000, String(delays[0]));
  check('puis 15 s', delays[1] === 15_000, String(delays[1]));
  check('puis 60 s', delays[2] === 60_000, String(delays[2]));
  check('et au plus 5 minutes', delays[3] === 300_000, String(delays[3]));
  check('l\'échelle est croissante',
    delays.every((value, index) => index === 0 || value > delays[index - 1]), JSON.stringify(delays));
  // Le défaut mesuré : une tentative toutes les 30 s, indéfiniment.
  check('plus aucune marche à 30 s', !delays.includes(30_000), JSON.stringify(delays));
});

runAll();
