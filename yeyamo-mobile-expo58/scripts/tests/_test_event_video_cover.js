/**
 * T2-D 4 — une vidéo peut présenter un événement.
 *
 * <p>Constat E4 : impossible de mettre une vidéo sur un événement. La cause
 * n'était PAS media-service, qui accepte les vidéos depuis toujours, mais
 * `MediaOwnershipClient:55` dans event-service, qui refusait tout média dont
 * `mediaType` n'était pas `IMAGE`. Côté mobile, le sélecteur ne proposait que
 * `['images']`, l'envoi annonçait `type: 'image'` en dur, et la couverture était
 * rendue par un composant image — pour une vidéo, l'adresse du contenu est le
 * fichier entier, donc un rectangle vide.</p>
 *
 * <p>Correction : le serveur accepte IMAGE et VIDEO ; le mobile choisit, limite,
 * compresse, envoie et affiche une vidéo comme il le fait pour une publication.
 * Les limites de durée et de poids sont la MÊME règle, partagée.</p>
 *
 * Execution :  node scripts/tests/_test_event_video_cover.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const { createRunner, registerStub } = require('./_test_bootstrap');

/*
 * Les doublures de ce que Node ne peut pas charger : `video-limits.ts` tire
 * `video-compression.ts`, qui parle au module natif de compression, et
 * `media.utils.ts`, qui parle au manipulateur d'images. La REGLE, elle, est du
 * JavaScript pur -- c'est elle qu'on eprouve ici, dans sa vraie version.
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
  manipulateAsync: async () => ({ uri: 'stub', width: 0, height: 0 }),
  SaveFormat: { JPEG: 'jpeg' },
});

const {
  MAX_VIDEO_SECONDS,
  rejectUnusableVideo,
  videoTooHeavyMessage,
} = require(PROJECT_ROOT + '/src/features/media/video-limits.ts');

const { scenario, runAll } = createRunner();

/** Le code sans ses commentaires : ils citent ce qu'ils remplacent. */
const code = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

const serverCode = (relative) =>
  fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith("//") && !line.trim().startsWith("*"))
    .join('\n');

scenario('Les limites d\'une vidéo sont celles d\'une publication, et une seule règle les dit', (check) => {
  check('soixante secondes', MAX_VIDEO_SECONDS === 60, String(MAX_VIDEO_SECONDS));

  const tooLong = rejectUnusableVideo([{ uri: 'x', type: 'video', duration: 75_000 }]);
  check('une vidéo de 75 s est refusée', typeof tooLong === 'string', String(tooLong));
  check('le message dit la règle puis la durée mesurée',
    tooLong.includes('60 secondes') && tooLong.includes('75'), String(tooLong));

  // Partie 5 : la limite est passée de 50 à 100 Mo, des deux côtés et jusque dans
  // `spring.servlet.multipart.max-file-size`. 80 Mo PASSE donc désormais, et c'est
  // à 120 qu'on refuse. Le test suit la règle, il ne la contourne pas.
  check('une vidéo de 80 Mo passe maintenant',
    rejectUnusableVideo([{ uri: 'x', type: 'video', fileSize: 80 * 1024 * 1024 }]) === null);

  const tooHeavy = rejectUnusableVideo([{ uri: 'x', type: 'video', fileSize: 120 * 1024 * 1024 }]);
  check('une vidéo de 120 Mo est refusée', typeof tooHeavy === 'string', String(tooHeavy));
  check('le message dit le poids et la limite',
    tooHeavy.includes('120 Mo') && tooHeavy.includes('100 Mo'), String(tooHeavy));

  check('une vidéo courte et légère passe',
    rejectUnusableVideo([{ uri: 'x', type: 'video', duration: 20_000, fileSize: 5 * 1024 * 1024 }]) === null);
  check('une durée inconnue n\'est pas un refus',
    rejectUnusableVideo([{ uri: 'x', type: 'video' }]) === null);
  check('une image n\'est jamais concernée',
    rejectUnusableVideo([{ uri: 'x', type: 'image', fileSize: 90 * 1024 * 1024 }]) === null);
  check('le message de poids est calculé, pas écrit',
    videoTooHeavyMessage(10 * 1024 * 1024).includes('10 Mo'));
});

scenario('La règle n\'est plus recopiée dans l\'écran de publication', (check) => {
  const publication = code('src/app/(create)/publication.tsx');
  check('la publication importe la règle partagée',
    publication.includes("from '@/features/media/video-limits'"));
  check('et ne redéfinit plus sa propre constante',
    !publication.includes('const MAX_VIDEO_SECONDS = 60'));
  check('ni sa propre fonction de refus',
    !publication.includes('const rejectUnusableVideo ='));
});

scenario('Le sélecteur de couverture accepte une vidéo', (check) => {
  const screen = code('src/app/(create)/event.tsx');

  check('la galerie propose images ET vidéos',
    screen.includes("mediaTypes: ['images', 'videos']"), '(create)/event.tsx');
  check('la durée est bornée au choix', screen.includes('videoMaxDuration: MAX_VIDEO_SECONDS'));
  check('une vidéo refusée est annoncée', screen.includes('rejectUnusableVideo([asset])'));
  check('une vidéo ne passe pas par l\'éditeur de filtres',
    screen.includes('if (isVideoAsset(asset)) {') && screen.includes('acceptVideoCover(asset)'));
  check('le vrai type MIME est retenu', screen.includes('resolveMediaMimeType(asset)'));
  check('l\'aperçu lit la vidéo', screen.includes('<CoverVideoPreview uri={coverImage} />'));
  check('et il passe par le contrôleur unique de CP 1',
    screen.includes('usePausableMediaPlayback(`create-event-cover:'));
});

scenario('L\'envoi annonce le vrai type, et compresse', (check) => {
  const review = code('src/app/(create)/event-review.tsx');

  check('le type n\'est plus écrit en dur',
    !review.includes("type: 'image',") || review.includes("type: isVideo ? 'video' : 'image'"),
    '(create)/event-review.tsx');
  check('le nom de fichier suit le type',
    review.includes("isVideo ? 'event-cover.mp4' : 'event-cover.jpg'"));
  check('une vidéo est compressée comme celle d\'une publication',
    review.includes("compressVideoForUpload(picked, { flow: 'outing-cover' })"));
  check('l\'aperçu de vérification lit la vidéo aussi',
    review.includes('<CoverVideoPreview uri={eventForm.cover_image_url} />'));
});

scenario('La couverture s\'affiche, qu\'elle soit image ou vidéo', (check) => {
  const detail = code('src/app/(events)/[id].tsx');

  check('la page passe par EventCover', detail.includes('<EventCover'));
  /*
   * F1.2 a deplace ces trois choses, sans en retirer aucune. `EventCover` porte
   * desormais TOUTE la galerie, et la lecture des metadonnees comme le calcul du
   * cadre avaient ete mis en facteur par F1.2. La correction D a ramene le cadre
   * a sa hauteur d'avant F1 sur les quatre ecrans de detail ; la lecture des
   * metadonnees, elle, reste ici, parce que le badge de lecture en depend.
   */
  /*
   * CORRECTION D. EventCover interroge toujours media-service pour savoir si la
   * couverture est une video -- c'est ce dont le badge de lecture depend --, mais
   * plus par la regle de cadre : sa hauteur est de nouveau fixe. La lecture est
   * celle d'avant F1, directe.
   */
  check('EventCover demande le média au serveur',
    detail.includes('useMediaAttachment(first?.id ?? null)'));
  check('une vidéo se lit par MediaCarousel, donc par le contrôleur unique',
    detail.includes('<MediaCarousel') && detail.includes("type: 'video' as const"));
  check('la hauteur est celle d\'avant F1, nommée une seule fois',
    detail.includes('const EVENT_COVER_HEIGHT = 280;'));
  check('avec la miniature en affiche', detail.includes('thumbnailUrl: mediaThumbnailUrl(id)'));
  check('les événements similaires lisent la vignette',
    detail.includes('mediaThumbnailUrl(similarEvent.cover_media_id)'));

  const explore = code('src/app/(explore)/events.tsx');
  check('la liste Explorer aussi', explore.includes('mediaThumbnailUrl(item.cover_media_id)'));
});

scenario('Le serveur accepte une vidéo sur un événement', (check) => {
  const client = serverCode(
    'event-service/src/main/java/com/yeyamo_mobile/api/event_service/partner/MediaOwnershipClient.java');

  check('les types affichables sont nommés',
    client.includes('DISPLAYABLE_TYPES = java.util.Set.of("IMAGE", "VIDEO")'));
  check('et le refus ne cite plus IMAGE seul',
    !client.includes('!"IMAGE".equals(summary.mediaType())'));
  check('la propriété, l\'existence et l\'état restent exigés',
    client.includes('ownerUserId.equals(summary.ownerId())')
      && client.includes('"PUBLIC".equals(summary.visibility())'));
  check('l\'état de la vignette n\'est PAS une condition',
    !/thumbnailStatus[\s\S]{0,200}refused\.add/.test(client));

  const summary = serverCode(
    'media-service/src/main/java/com/yeyamo_mobile/api/media_service/interfaces/rest/InternalMediaSummaryController.java');
  check('media-service rend l\'état de la vignette',
    summary.includes('media.getThumbnailStatus()'));
  check('en AJOUT de champ, en fin de record',
    /String mediaType,\s*\n?\s*String thumbnailStatus\) \{\}/.test(summary));
});

scenario('La publication automatique de T2-C acceptait déjà la vidéo', (check) => {
  // Constat utile : le blocage etait dans event-service, et LA SEULEMENT.
  // content-service verifiait deja « IMAGE ou VIDEO » pour la publication
  // automatique comme pour la story : rien a changer ici, et c'est ce que cette
  // verification fige -- pour qu'un futur resserrement ne casse pas E4 a nouveau.
  const validator = serverCode(
    'content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/client/EventSocialMediaValidator.java');

  check('les deux types sont acceptés',
    validator.includes('"IMAGE".equals(text(metadata, "type")) || "VIDEO".equals(text(metadata, "type"))'));
  check('et les deux familles de type MIME aussi',
    validator.includes('"image/"') && validator.includes('"video/"'));
});

scenario('Un événement publié exige toujours un média, vidéo comprise', (check) => {
  const service = serverCode(
    'event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java');

  check('la règle de publication est intacte', service.includes('missing.add("MEDIA")'));
  check('et le contrôle des médias est appelé à la publication',
    service.includes('requireOwnedMedia(gallery(id), event.getOwnerUserId())'));
  check('plus aucun appel ne parle d\'images seules',
    !service.includes('requireOwnedImages'));
});

// ---------------------------------------------------------------------------
// G1 R30 — la progression s'affiche, et Annuler fonctionne
// ---------------------------------------------------------------------------

scenario('L\'envoi de la couverture annonce sa progression', (check) => {
  const screen = code('src/app/(create)/event-review.tsx');
  /*
   * Le mecanisme existait deja -- `uploadMediaFormData` accepte `onProgress`
   * depuis la partie 5, et `publication.tsx` comme `story.tsx` s'en servent --
   * mais cet ecran ne le branchait pas. Une video de trente secondes laissait
   * un bouton fige plusieurs minutes, sans un mot.
   */
  check('un etat de progression existe', /const \[uploadRatio, setUploadRatio\]/.test(screen));
  check('il est branche sur l\'envoi', /\(ratio\) => setUploadRatio\(ratio\)/.test(screen));
  check('le pourcentage est affiche', /Math\.round\(uploadRatio \* 100\)/.test(screen));
  check('et il est remis a zero quoi qu\'il arrive',
    /finally \{[\s\S]{0,200}setUploadRatio\(null\);/.test(screen));
});

scenario('Annuler interrompt vraiment l\'envoi, et n\'est pas une panne', (check) => {
  const screen = code('src/app/(create)/event-review.tsx');
  check('un controleur d\'annulation existe',
    /const uploadAbort = useRef<AbortController \| null>\(null\)/.test(screen));
  check('il est cree POUR cet envoi', /const controller = new AbortController\(\)/.test(screen));
  check('son signal part avec la requete', /controller\.signal/.test(screen));
  check('un bouton l\'actionne', /uploadAbort\.current\?\.abort\(\)/.test(screen));
  // Une annulation demandee ne doit pas s'afficher en banniere rouge.
  check('une annulation n\'est pas traitee comme une erreur',
    /uploadWasCancelled\(submissionError\)/.test(screen));
  check('elle est tracee pour elle-meme', /OUTING_COVER_UPLOAD_CANCELLED/.test(screen));
});

scenario('Le signal traverse bien la couche d\'API', (check) => {
  const api = code('src/features/post/post.api.ts');
  check('uploadMedia accepte un signal', /signal\?: AbortSignal/.test(api));
  check('et le transmet', /uploadMediaFormData\(formData, '\/media', onProgress, timeoutMs, signal\)/.test(api));
  const media = code('src/features/media/media.api.ts');
  check('uploadWasCancelled existe pour le reconnaitre',
    /export function uploadWasCancelled/.test(media));
});

runAll();
