/**
 * Partie 5 — la vidéo d'un événement : codec, limites, annulation, badge.
 *
 * <p><strong>Le défaut central.</strong> Les iPhone filment en HEVC (H.265) par
 * défaut depuis iOS 11, et de nombreux téléphones Android ne savent pas le
 * décoder. Une vidéo HEVC s'affichait donc, chez une partie des gens, comme un
 * rectangle noir — sans erreur, sans message, rien à signaler au support. Le
 * sélecteur demande maintenant un export en H.264, et le serveur refuse ce qui
 * passerait quand même (`EVENT_VIDEO_CODEC_UNSUPPORTED`).</p>
 *
 * Exécution :  node scripts/tests/_test_event_video_codec_and_limits.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('Partie 5 — vidéo des événements');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8');
}

scenario('Le sélecteur demande un export H.264, partout', (check) => {
  const picker = read('components/media/useYeyamoMediaPicker.ts');

  check('le préréglage est déclaré une seule fois',
    (picker.match(/const H264_EXPORT = /g) ?? []).length === 1);
  check('il vise H.264 en 1080p',
    /VideoExportPreset\.H264_1920x1080/.test(picker));
  check('la galerie le reçoit', /launchImageLibraryAsync\(\{\s*\n\s*videoExportPreset: H264_EXPORT,/.test(picker));
  check('la caméra aussi', /launchCameraAsync\(\{[\s\S]{0,400}videoExportPreset: H264_EXPORT,/.test(picker));

  // Posé AVANT `...options` : un appelant peut encore le surcharger, et aucun
  // appelant n'a besoin de le répéter.
  check('il précède la diffusion des options',
    picker.indexOf('videoExportPreset: H264_EXPORT') < picker.indexOf('...options'));

  // Aucun écran ne doit le reposer : une règle recopiée est une règle qui diverge.
  for (const screen of ['app/(create)/event.tsx', 'app/(create)/publication.tsx']) {
    check(`${screen} ne repose pas le préréglage`,
      !/videoExportPreset/.test(read(screen)));
  }
});

scenario('Les limites disent la même chose des deux côtés', (check) => {
  const utils = read('features/media/media.utils.ts');
  check('le mobile annonce 100 Mo',
    /MAX_VIDEO_UPLOAD_BYTES = 100 \* 1024 \* 1024/.test(utils));
  check('et 60 secondes',
    /MAX_VIDEO_DURATION_SECONDS = 60/.test(read('features/media/video-compression.ts')));

  const conf = readServer('cloud-conf-yeyamo/media-service.properties');
  check('le serveur accepte 100 Mo', /max-video-bytes=\$\{MEDIA_MAX_VIDEO_BYTES:104857600\}/.test(conf));
  check('et 60 secondes', /max-video-duration-seconds=\$\{[A-Z_]+:60\}/.test(conf));

  // Le VRAI plafond : Tomcat refuse avant que la politique ne soit consultée.
  check('la limite multipart suit, sinon la règle est inatteignable',
    /multipart\.max-file-size=\$\{[A-Z_]+:100MB\}/.test(conf));
  check('et la limite de requête lui laisse de la marge',
    /multipart\.max-request-size=\$\{[A-Z_]+:101MB\}/.test(conf));
});

scenario('Le serveur contrôle le codec, et dit quoi faire', (check) => {
  const policy = readServer('media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/video/EventVideoPolicy.java');

  check('le code d\'erreur est celui du contrat',
    /EVENT_VIDEO_CODEC_UNSUPPORTED/.test(policy));
  check('seul H.264 passe', /ACCEPTED_VIDEO_CODEC = "h264"/.test(policy));
  check('une vidéo muette est acceptée',
    /audioCodec != null && !audioCodec\.isBlank\(\)/.test(policy));
  check('le message nomme le réglage iPhone', /Plus compatible/.test(policy));
  check('aucun réencodage n\'est tenté',
    !/libx264/.test(policy) && !/transcode/i.test(policy));

  // ffprobe doit réellement demander le codec, sinon la politique est aveugle.
  const probe = readServer('media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/VideoProbe.java');
  check('ffprobe est interrogé sur le codec', /codec_name/.test(probe));
  check('le flux audio est sondé à part', /audioCommand/.test(probe));
});

scenario('Les métadonnées partent par remuxage, sans réencodage', (check) => {
  const scrubber = readServer('media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/video/VideoMetadataScrubber.java');

  check('toutes les métadonnées sont jetées', /"-map_metadata", "-1"/.test(scrubber));
  check('les chapitres aussi', /"-map_chapters", "-1"/.test(scrubber));
  check('les flux sont recopiés, pas réencodés', /"-c", "copy"/.test(scrubber));
  check('toutes les pistes sont gardées', /"-map", "0"/.test(scrubber));
  check('aucun encodeur n\'est nommé', !/libx264|-crf/.test(scrubber));
  // L'atome de position d'un MOV est nommé dans la documentation : c'est lui
  // qu'on vise, et quelqu'un doit pouvoir le retrouver.
  check('l\'atome de position est documenté', /udta/.test(scrubber) && /xyz/.test(scrubber));

  // Et la vignette subit le même retrait.
  const thumb = readServer('media-service/src/main/java/com/yeyamo_mobile/api/media_service/application/thumbnail/VideoThumbnailStrategy.java');
  check('la vignette est nettoyée elle aussi', /"-map_metadata","-1"/.test(thumb));
  check('la vignette est extraite vers 1 s', /00:00:01/.test(thumb));
  check('la proportion réelle est conservée', /scale=480:-2/.test(thumb));
});

scenario('Le téléversement peut être annulé', (check) => {
  const api = read('features/media/media.api.ts');

  check('la fonction accepte un signal d\'annulation', /signal\?: AbortSignal/.test(api));
  check('le signal est transmis à la requête', /^\s+signal,$/m.test(api));
  check('la progression existe toujours', /onUploadProgress/.test(api));
  check('une annulation est reconnue', /export function uploadWasCancelled/.test(api));
  check('elle couvre les trois formes d\'erreur',
    /ERR_CANCELED/.test(api) && /CanceledError/.test(api) && /AbortError/.test(api));

  // Ce qui n'existe PAS, et qu'il ne faut pas laisser croire : la reprise.
  check('l\'absence de reprise après échec est dite',
    /[Pp]as de reprise après échec/.test(api));
});

scenario('Le badge de lecture ne ment pas', (check) => {
  const badge = read('components/media/VideoPlayBadge.tsx');

  // L'icône vient du composant partagé. Je ne vérifie PAS l'absence du nom du
  // paquet : le commentaire du badge explique justement pourquoi il n'est pas
  // employé, et le citer est légitime. Ce qui compte est qu'il ne soit pas
  // IMPORTÉ, et c'est cela qu'on mesure.
  check('il vient du composant partagé',
    /import \{ Icon \} from '@\/components\/ui\/Icon'/.test(badge));
  check('aucun import d\'une dépendance nouvelle',
    !/^import .* from 'lucide/m.test(badge));
  check('les couleurs viennent des jetons', /themeColors\.dark\.overlay/.test(badge));
  check('aucune couleur en dur', !/#[0-9a-fA-F]{6}/.test(badge));
  check('il ne capte pas les gestes', /pointerEvents="none"/.test(badge));
  check('il est annoncé aux lecteurs d\'écran', /accessibilityLabel="Vidéo"/.test(badge));

  // Il ne s'affiche que lorsque la lecture est arrêtée : pendant la lecture il
  // masquerait l'image en plein milieu.
  const page = read('app/(events)/[id].tsx');
  /*
   * F1.2 a ajoute une condition, sans en retirer : le badge n'apparait que si le
   * premier media est VRAIMENT une video ET que la lecture est arretee. Avant, il
   * suffisait que la lecture soit arretee -- or la couverture peut maintenant
   * etre une image parmi plusieurs, et un badge de lecture pose sur une photo
   * serait un mensonge.
   */
  /*
   * F2.2 a ajoute une SOURCE, sans en retirer : la nature de la couverture vient
   * d'abord du champ `cover_media_type` que le serveur rend avec l'evenement, et
   * de la requete a media-service seulement en repli. Avant, le badge attendait
   * cette requete -- donc il apparaissait avec un temps de retard sur une
   * couverture video.
   */
  check('il n\'apparaît que la lecture arrêtée',
    /\{isVideoCover && !isActive \? <VideoPlayBadge \/> : null\}/.test(page));
  /*
   * CORRECTION D. La nature du media ne vient plus de la regle de cadre : la
   * hauteur est fixe, donc plus rien ne la relie au media. Elle est lue
   * directement, comme avant F1. F2.2 reste en place : le champ du serveur
   * d'abord, la requete en repli.
   */
  check('et seulement sur une vraie vidéo',
    /coverMediaType === 'VIDEO' \|\| coverAttachment\?\.type === 'video'/.test(page));
  check('la couverture vidéo passe toujours par le lecteur partagé',
    /<MediaCarousel/.test(page));
});

runAll();
