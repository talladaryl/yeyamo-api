/**
 * G1 R31 — une vidéo de plus de 60 secondes est refusée AVANT l'envoi, et le
 * refus se voit dans le journal.
 *
 * <p><strong>Ce que la relecture a établi.</strong> Le refus existait déjà et il
 * était au bon endroit : `(create)/event.tsx:63` appelle `rejectUnusableVideo`
 * juste après le choix du fichier, avant toute compression et tout envoi, et le
 * message est exactement celui de la consigne. Ce qui manquait, c'est la TRACE.</p>
 *
 * <p><strong>L'explication des « trois PICK vidéo d'affilée sans suite ».</strong>
 * `PICK` est tracé par `useYeyamoMediaPicker:70`, APRÈS une sélection réussie.
 * Ensuite, dans `event.tsx`, ni la branche du refus ni celle de l'acceptation
 * n'écrivaient quoi que ce soit : les deux se terminaient par un `return` muet.
 * Du journal seul, on ne pouvait donc pas distinguer « la garde des soixante
 * secondes a refusé la vidéo » de « la vidéo a été retenue comme couverture » —
 * et c'est précisément la question que posait la recette. Les deux branches
 * tracent maintenant.</p>
 *
 * Exécution :  node scripts/tests/_test_event_video_rejected_before_upload.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, registerStub } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('VideoOverSixtySecondsIsRejectedBeforeUploadTest');

/*
 * `video-limits.ts` passe par `media.utils.ts` et `video-compression.ts`, qui
 * parlent aux modules natifs. La REGLE, elle, est du JavaScript pur : c'est elle
 * qu'on eprouve ici, dans sa vraie version.
 */
registerStub('react-native', {
  __esModule: true,
  TurboModuleRegistry: { get: () => null, getEnforcing: () => null },
});
registerStub('expo-file-system', {
  __esModule: true,
  File: class { constructor() { this.size = null; } },
});
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: 'file:///x.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg' },
});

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

const { rejectUnusableVideo, MAX_VIDEO_SECONDS } =
  require(PROJECT_ROOT + '/src/features/media/video-limits.ts');
const { MAX_VIDEO_DURATION_SECONDS, VIDEO_TOO_LONG_MESSAGE, videoDurationSeconds } =
  require(PROJECT_ROOT + '/src/features/media/video-compression.ts');

/** Un média tel que `expo-image-picker` le rend : la durée est en MILLISECONDES. */
function videoAsset(seconds, fileSize) {
  return {
    uri: 'file:///video.mp4',
    type: 'video',
    mimeType: 'video/mp4',
    duration: seconds === null ? undefined : seconds * 1000,
    fileSize,
    width: 1080,
    height: 1920,
  };
}

scenario('Au-delà de 60 secondes, la sélection est refusée avec le message exact', (check) => {
  const refusal = rejectUnusableVideo([videoAsset(93)]);
  check('une vidéo de 93 s est refusée', typeof refusal === 'string', String(refusal));
  check('le message porte la règle de la consigne',
    String(refusal).startsWith('Les vidéos sont limitées à 60 secondes.'), String(refusal));
  // La règle d'abord, la durée mesurée ensuite : sans elle, on essaie au hasard.
  check('le message dit la durée mesurée', String(refusal).includes('93'), String(refusal));
});

scenario('La limite est inclusive : 60 passe, 61 non', (check) => {
  check('59 s passe', rejectUnusableVideo([videoAsset(59)]) === null);
  check('60 s passe, c’est la limite EXACTE', rejectUnusableVideo([videoAsset(60)]) === null);
  check('61 s est refusé', typeof rejectUnusableVideo([videoAsset(61)]) === 'string');
  check('la limite vaut bien 60', MAX_VIDEO_SECONDS === 60 && MAX_VIDEO_DURATION_SECONDS === 60);
});

scenario('Une durée absente n’est pas un refus', (check) => {
  /*
   * iOS ne donne pas toujours la durée d'une vidéo de la galerie. La refuser
   * dans ce cas rejetterait des vidéos parfaitement valides ; la compression
   * vérifie de toute façon le poids final, et le serveur tranche en dernier.
   */
  check('durée absente : la sélection passe', rejectUnusableVideo([videoAsset(null)]) === null);
  check('videoDurationSeconds rend null', videoDurationSeconds(videoAsset(null)) === null);
  check('une durée nulle ou négative vaut absente',
    videoDurationSeconds({ ...videoAsset(1), duration: 0 }) === null);
});

scenario('Une vidéo trop lourde est refusée, avec son poids', (check) => {
  const refusal = rejectUnusableVideo([videoAsset(30, 140 * 1024 * 1024)]);
  check('140 Mo est refusé', typeof refusal === 'string', String(refusal));
  check('le message dit le poids mesuré', String(refusal).includes('140'), String(refusal));
  check('et la limite', String(refusal).includes('100'), String(refusal));
});

scenario('Une image n’est jamais concernée par la règle de durée', (check) => {
  const image = { uri: 'file:///a.jpg', type: 'image', mimeType: 'image/jpeg', width: 10, height: 10 };
  check('une image passe', rejectUnusableVideo([image]) === null);
  // Même avec une durée aberrante : ce n'est pas une vidéo.
  check('une image avec une durée passe',
    rejectUnusableVideo([{ ...image, duration: 999_000 }]) === null);
});

scenario('Le refus arrive AVANT toute compression et tout envoi', (check) => {
  const screen = code('src/app/(create)/event.tsx');
  const refusalAt = screen.indexOf('rejectUnusableVideo');
  const acceptAt = screen.indexOf('acceptVideoCover(asset)');
  check('rejectUnusableVideo est appelé', refusalAt > 0);
  check('il précède l’acceptation de la couverture', refusalAt < acceptAt,
    `${refusalAt} / ${acceptAt}`);
  // Cet ecran ne compresse ni n'envoie : les deux se font a la publication.
  check('cet écran ne compresse pas', !/compressVideoForUpload/.test(screen));
  check('cet écran n’envoie rien', !/uploadMedia/.test(screen));

  // La seconde barriere, a l'envoi : `compressVideoForUpload` revalide la duree.
  const compression = code('src/features/media/video-compression.ts');
  check('la compression revérifie la durée en premier',
    /compressVideoForUpload[\s\S]{0,400}?assertVideoDuration\(asset, flow\);/.test(compression));
});

scenario('Les trois écrans qui choisissent une vidéo appliquent la MÊME règle', (check) => {
  const callers = [
    ['src/app/(create)/event.tsx', 'la couverture d’une sortie'],
    ['src/app/(create)/publication.tsx', 'une publication'],
    ['src/features/partner-shared/media-photos.ts', 'les médias d’un partenaire'],
  ];
  for (const [relative, quoi] of callers) {
    const source = code(relative);
    check(`${quoi} : rejectUnusableVideo`, /rejectUnusableVideo\(/.test(source), relative);
    check(`${quoi} : videoMaxDuration posé au sélecteur`,
      /videoMaxDuration: MAX_VIDEO_SECONDS/.test(source), relative);
  }
  // Une regle recopiee est une regle qui diverge : une seule constante.
  const limits = code('src/features/media/video-limits.ts');
  check('la limite vient de video-compression, elle n’est pas redéfinie',
    /MAX_VIDEO_SECONDS = MAX_VIDEO_DURATION_SECONDS/.test(limits));
});

scenario('Le refus ET l’acceptation sont tracés : le journal peut enfin répondre', (check) => {
  const screen = code('src/app/(create)/event.tsx');
  check('le refus est tracé', /EVENT_COVER_VIDEO_REJECTED/.test(screen));
  check('l’acceptation aussi', /EVENT_COVER_VIDEO_ACCEPTED/.test(screen));
  check('la trace porte la durée mesurée',
    /EVENT_COVER_VIDEO_REJECTED[\s\S]{0,300}?seconds:/.test(screen));
  check('et la limite, pour qu’on sache contre quoi elle a été comparée',
    /EVENT_COVER_VIDEO_REJECTED[\s\S]{0,300}?limit: MAX_VIDEO_SECONDS/.test(screen));

  /*
   * Aucune donnee personnelle : ni le nom du fichier, ni son chemin local, qui
   * porte l'identifiant de l'appareil sur iOS.
   */
  const traced = screen.slice(screen.indexOf('EVENT_COVER_VIDEO_REJECTED'),
    screen.indexOf('EVENT_COVER_VIDEO_REJECTED') + 400);
  check('la trace ne porte ni le nom ni le chemin du fichier',
    !/fileName|asset\.uri/.test(traced), traced.slice(0, 120));
});

scenario('Le code du serveur reste traduit, jamais « erreur inattendue »', (check) => {
  const table = require('./_i18n_phrase').FR.errors.server;
  for (const serverCode of ['EVENT_VIDEO_TOO_LONG', 'EVENT_VIDEO_CODEC_UNSUPPORTED']) {
    check(`${serverCode} est traduit`, Boolean(table[serverCode]));
  }
  check('la traduction nomme la limite', /60 secondes|60 s\b/.test(table.EVENT_VIDEO_TOO_LONG));
});

runAll();
