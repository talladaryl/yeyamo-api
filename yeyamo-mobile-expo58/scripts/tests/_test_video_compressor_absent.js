/**
 * C5 K7.3 — l'absence de NitroModules, sans erreur rouge.
 *
 * <p>Constat de Daryl : a chaque envoi de video dans Expo Go, le journal
 * affichait une ERREUR rouge « Failed to get NitroModules: The native
 * NitroModules Turbo/Native Module could not be found ». L'envoi reussissait
 * pourtant, et l'absence etait deja detectee. Le message n'etait pas leve par
 * notre code : il est ecrit par `react-native-compressor` AU CHARGEMENT, donc
 * avant que notre `try/catch` ne puisse rattraper quoi que ce soit.</p>
 *
 * <p>Ce harnais tourne contre le VRAI
 * `features/media/video-compression.ts` et verifie la seule correction qui
 * supprime le message : ne pas charger la bibliotheque du tout quand
 * NitroModules est absent.</p>
 *
 * Execution :  node scripts/tests/_test_video_compressor_absent.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner, traces, traced } = require('./_test_bootstrap');

const MODULE = PROJECT_ROOT + '/src/features/media/video-compression.ts';

// ─── Doublures ───────────────────────────────────────────────────────────────
let nitro = null;
let nitroThrows = false;
registerStub('react-native', {
  __esModule: true,
  TurboModuleRegistry: {
    get(name) {
      if (nitroThrows) throw new Error('registry unavailable');
      return name === 'NitroModules' ? nitro : null;
    },
  },
});
registerStub('expo-file-system', {
  __esModule: true,
  File: class { constructor() { this.size = 4 * 1024 * 1024; } },
});
// `media.utils.ts` tire la conversion d'image : inerte ici.
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: 'file:///stub.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
});

/** Compte les chargements de la bibliotheque : c'est eux qu'il faut eviter. */
let compressorLoads = 0;
let compressed = 0;
registerStub('react-native-compressor', {
  __esModule: true,
  Video: {
    async compress(uri) { compressed += 1; return `${uri}.compressed.mp4`; },
  },
  get __loaded() { return true; },
});
// Le stub est servi depuis le cache de require : on observe son chargement en
// interceptant la resolution du nom.
const Module = require('module');
const realResolve = Module._resolveFilename;
Module._resolveFilename = function countingResolve(request, ...rest) {
  if (request === 'react-native-compressor') compressorLoads += 1;
  return realResolve.call(this, request, ...rest);
};

/** Recharge le module pour repartir d'une session vierge. */
function freshModule() {
  delete require.cache[require.resolve(MODULE)];
  return require(MODULE);
}

const { scenario, runAll } = createRunner();

scenario('Sans NitroModules : null, aucune exception, une seule trace', (check) => {
  nitro = null;
  nitroThrows = false;
  compressorLoads = 0;
  traces.length = 0;
  const { loadVideoCompressor } = freshModule();

  let thrown = null;
  let results = [];
  try {
    results = [loadVideoCompressor(), loadVideoCompressor(), loadVideoCompressor()];
  } catch (error) { thrown = error; }

  check('aucune exception', thrown === null, String(thrown && thrown.message));
  check('null a chaque appel', results.length === 3 && results.every((value) => value === null),
    JSON.stringify(results));
  check('la bibliotheque n\'est JAMAIS chargee', compressorLoads === 0, `${compressorLoads} chargement(s)`);
  check('une seule trace pour trois appels', traced('MEDIA_VIDEO_COMPRESSOR_ABSENT').length === 1,
    JSON.stringify(traces));
  check('la trace nomme la cause',
    traced('nitro-modules-absent').length === 1, JSON.stringify(traces));
});

scenario('Un registre indisponible se lit comme une absence', (check) => {
  nitro = null;
  nitroThrows = true;
  compressorLoads = 0;
  traces.length = 0;
  const { loadVideoCompressor } = freshModule();

  let thrown = null;
  let result;
  try { result = loadVideoCompressor(); } catch (error) { thrown = error; }

  check('aucune exception', thrown === null, String(thrown && thrown.message));
  check('null', result === null);
  check('aucun chargement', compressorLoads === 0, `${compressorLoads} chargement(s)`);
  nitroThrows = false;
});

scenario('Avec NitroModules : le chemin d\'avant, inchange', async (check) => {
  nitro = {};
  nitroThrows = false;
  compressorLoads = 0;
  compressed = 0;
  traces.length = 0;
  const { loadVideoCompressor, compressVideoForUpload } = freshModule();

  const module = loadVideoCompressor();

  check('la bibliotheque est chargee', compressorLoads === 1, `${compressorLoads} chargement(s)`);
  check('le module est rendu', module !== null);
  check('aucune trace d\'absence', traced('MEDIA_VIDEO_COMPRESSOR_ABSENT').length === 0, JSON.stringify(traces));

  const video = {
    uri: 'file:///film.mov', type: 'video', mimeType: 'video/quicktime',
    fileName: 'film.mov', width: 1080, height: 1920, duration: 12_000, fileSize: 4 * 1024 * 1024,
  };
  const prepared = await compressVideoForUpload(video, { flow: 'story' });

  check('la compression a bien eu lieu', compressed === 1, String(compressed));
  check('le fichier envoye est le fichier compresse',
    prepared.uri === 'file:///film.mov.compressed.mp4', prepared.uri);
  check('la compression est tracee comme avant', traced('MEDIA_VIDEO_COMPRESSION_OK').length === 1,
    JSON.stringify(traces.filter((line) => line.includes('MEDIA_VIDEO'))));

  // Un second appel ne recharge pas : la detection est memorisee.
  loadVideoCompressor();
  check('un seul chargement par session', compressorLoads === 1, `${compressorLoads} chargement(s)`);
});

scenario('Sans module natif, la video part telle quelle et les limites tiennent', async (check) => {
  nitro = null;
  compressorLoads = 0;
  traces.length = 0;
  const { compressVideoForUpload, VideoLimitError } = freshModule();

  const video = {
    uri: 'file:///film.mov', type: 'video', mimeType: 'video/quicktime',
    fileName: 'film.mov', width: 1080, height: 1920, duration: 12_000, fileSize: 4 * 1024 * 1024,
  };
  const prepared = await compressVideoForUpload(video, { flow: 'story' });

  check('la video d\'origine part', prepared.uri === 'file:///film.mov', prepared.uri);
  check('l\'indisponibilite est tracee comme avant',
    traced('MEDIA_VIDEO_COMPRESSION_UNAVAILABLE').length === 1,
    JSON.stringify(traces.filter((line) => line.includes('MEDIA_VIDEO'))));
  check('aucun chargement de la bibliotheque', compressorLoads === 0, `${compressorLoads} chargement(s)`);

  // La limite de duree reste appliquee sans module natif.
  let refused = null;
  try {
    await compressVideoForUpload({ ...video, duration: 90_000 }, { flow: 'story' });
  } catch (error) { refused = error; }
  check('une video de 90 s est refusee', refused instanceof VideoLimitError, String(refused && refused.name));
  check('le message parle de 60 secondes',
    Boolean(refused) && refused.message.includes('60'), String(refused && refused.message));
});

runAll();
