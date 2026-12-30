/**
 * F1.2 et F1.6 — les carrousels défilent vraiment.
 *
 * <p>Harnais nommé <strong>EventCarouselScrollsTest</strong>, demandé par le
 * cahier.</p>
 *
 * <p><strong>Ce que la production a montré (preuve P5).</strong> « 1/5 »
 * s'affichait et rien ne glissait. Deux causes distinctes, trouvées à deux
 * endroits différents :</p>
 *
 * <ol>
 *   <li>La page d'un LIEU portait un compteur ÉCRIT EN DUR, `1/{photos.length}`,
 *       posé sur une image fixe de 300 points : il annonçait cinq photos là où
 *       une seule était rendue. C'est de là que vient le « 1/5 » de la capture.</li>
 *   <li>La page d'un ÉVÉNEMENT, elle, n'affichait aucun compteur : son carrousel
 *       ne recevait qu'un seul élément, parce que `mapEvent` ne recopiait pas
 *       `mediaIds` — champ pourtant déclaré dans le contrat et rendu par
 *       event-service depuis toujours.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_event_carousel_scrolls.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('F1.2 — EventCarouselScrollsTest');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8');
}

/** La source sans ses commentaires — ancrée au début de ligne, voir W.2. */
function code(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

scenario('EventCarouselScrollsTest : la galerie arrive jusqu\'à l\'écran', (check) => {
  const api = code(read('features/events/events.api.ts'));
  const screen = code(read('app/(events)/[id].tsx'));

  // La cause exacte : la recopie manquait.
  check('mapEvent recopie la galerie', /media_ids:\s*\[\.\.\.new Set/.test(api));
  check('la couverture est placée en premier',
    /event\.coverMediaId,\s*\.\.\.\(event\.mediaIds \?\? \[\]\)/.test(api));
  check('l\'écran passe toute la galerie', /mediaIds=\{event\.media_ids \?\? \[\]\}/.test(screen));
  check('et la transmet au carrousel', /items=\{carouselItems\}/.test(screen));
  /*
   * CORRECTION D. Ces deux verifications disaient l'inverse de la decision de
   * Daryl : la regle proportionnelle ne vaut QUE pour les offres, et la hauteur
   * d'avant F1 etait la bonne pour un evenement. Ce que ce harnais doit tenir,
   * c'est que la galerie ARRIVE jusqu'au carrousel -- pas la facon de calculer la
   * hauteur. Le cadre fixe est verifie par EventAndPlaceDetailKeepFixedFrameTest,
   * dans _test_media_frame.js.
   */
  check('la hauteur est celle d\'avant F1, nommée une seule fois',
    /const EVENT_COVER_HEIGHT = 280;/.test(screen));
  check('toutes les pages du carrousel ont la même hauteur',
    /height=\{EVENT_COVER_HEIGHT\}/.test(screen));
});

scenario('Le carrousel partagé sait défiler, et il est le seul utilisé', (check) => {
  const carousel = code(read('components/media/MediaCarousel.tsx'));

  check('il pagine', /pagingEnabled/.test(carousel));
  check('il est horizontal', /\bhorizontal\b/.test(carousel));
  check('il verrouille la direction du geste', /directionalLockEnabled/.test(carousel));
  check('il autorise l\'imbrication sur Android', /nestedScrollEnabled/.test(carousel));
  check('il mesure chaque page', /getItemLayout/.test(carousel));
  check('et il suit la page atteinte', /onMomentumScrollEnd/.test(carousel));
});

scenario('Aucune page de détail ne garde son carrousel écrit à la main', (check) => {
  const screens = {
    'lieu': 'app/(places)/[id].tsx',
    'événement': 'app/(events)/[id].tsx',
    'offre': 'app/(offers)/[id].tsx',
    'expérience': 'app/(experiences)/[id].tsx',
  };

  for (const [quoi, chemin] of Object.entries(screens)) {
    const source = code(read(chemin));
    check(quoi + ' : utilise le carrousel partagé', /MediaCarousel/.test(source));
    // Un ScrollView horizontal avec pagination, imbrique dans le ScrollView
    // vertical de la page : c'est exactement ce qui ne defilait pas sur Android.
    check(quoi + ' : plus de pagination écrite à la main',
      !/ScrollView horizontal pagingEnabled/.test(source));
  }
});

scenario('Le compteur écrit en dur de la page d\'un lieu a disparu', (check) => {
  const place = code(read('app/(places)/[id].tsx'));

  // C'est lui qui annoncait « 1/5 » pour une seule image rendue.
  check('plus de compteur figé sur la première page',
    !/1\/\{place\.photos/.test(place));
  check('la galerie est rendue par un composant dédié', /PlaceGallery/.test(place));
  check('et elle lit les identifiants de média', /place\.media_ids/.test(place));
});

scenario('Le serveur rend bien la galerie d\'un événement', (check) => {
  const response = readServer('event-service/src/main/java/com/yeyamo_mobile/api/event_service/dto/EventResponse.java');
  const service = readServer('event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java');

  check('le contrat porte la galerie', /List<UUID> mediaIds/.test(response));
  check('la réponse d\'un événement la remplit',
    /EventResponse\.from\(event, gallery\(event\.getId\(\)\)\)/.test(service));
});

scenario('F1.6 : la publication automatique porte toute la galerie', (check) => {
  const target = code(readServer('content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/EventSocialDistributionTargetService.java'));
  const payload = readServer('event-service/src/main/java/com/yeyamo_mobile/api/event_service/event/DomainEventPayload.java');
  const publisher = code(readServer('event-service/src/main/java/com/yeyamo_mobile/api/event_service/event/EventPublisher.java'));

  check('le message de domaine transporte la galerie', /List<UUID> mediaIds/.test(payload));
  check('le publieur la remplit', /gallery\(event\.getId\(\)\)/.test(publisher));
  check('le brouillon porte tous les médias utilisables', /usableMedia\(command\)/.test(target));
  check('la liste à un seul média a disparu', !/List\.of\(cover\.mediaId\(\)\)/.test(target));
});

runAll();
