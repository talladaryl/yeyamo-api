/**
 * CP 1 — la lecture video : visibilite, focus, arriere-plan, et un seul lecteur.
 *
 * <p>Constat : dans le fil, une video jouait ; en defilant jusqu'a une
 * publication image, en changeant d'onglet ou en ouvrant un profil, le SON
 * continuait, en boucle.</p>
 *
 * <p>Causes lues dans le code, trois, distinctes :</p>
 * <ol>
 *   <li>`SponsoredFeedCard` lancait la lecture dans le rappel de mise en place
 *       d'`useVideoPlayer`. Ce rappel ne tourne QU'A LA CREATION du lecteur :
 *       rien ne mettait donc jamais en pause, et `loop = true` faisait le
 *       reste.</li>
 *   <li>La visionneuse de stories ne tenait compte que de ses propres feuilles :
 *       ni le focus de l'ecran, ni l'etat de l'application. Un profil ouvert
 *       depuis une story laissait le son derriere lui, et la minuterie
 *       continuait de faire defiler les stories en arriere-plan.</li>
 *   <li>Les apercus de creation et l'audio de prononciation n'avaient aucune
 *       garde : une lecture lancee a la main survivait a l'ecran.</li>
 * </ol>
 *
 * <p>Correction : une regle unique dans `features/media/playback.ts`, un
 * controleur qui garantit qu'un seul lecteur joue, et des branchements React
 * dans `features/media/usePlayback.ts`. Ce harnais tourne contre le VRAI
 * `playback.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_video_playback.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const playback = require(PROJECT_ROOT + '/src/features/media/playback.ts');
const {
  shouldVideoPlay,
  isVisibleEnough,
  FEED_VISIBILITY_THRESHOLD_PERCENT,
  VideoPlaybackController,
} = playback;

const { scenario, runAll } = createRunner();

/** Les conditions d'une carte qui doit jouer : tout est au vert. */
function playing(overrides) {
  return Object.assign({
    hasSource: true,
    isVisible: true,
    isScreenFocused: true,
    appIsActive: true,
    isCovered: false,
    manuallyPaused: false,
  }, overrides || {});
}

/** Un lecteur de test qui note ce qu'on lui demande. */
function fakePlayer(name, trace) {
  return {
    play: () => trace.push(name + ':play'),
    pause: () => trace.push(name + ':pause'),
  };
}

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}

// ---------------------------------------------------------------------------
// La decision
// ---------------------------------------------------------------------------

scenario('La decision de lecture : chaque condition est bloquante', (check) => {
  check('tout au vert : la video joue', shouldVideoPlay(playing()) === true);
  check('pas de source : rien ne joue',
    shouldVideoPlay(playing({ hasSource: false })) === false);
  check('carte sous le seuil de visibilite : pause',
    shouldVideoPlay(playing({ isVisible: false })) === false);
  check('ecran sans focus (autre onglet, profil ouvert) : pause',
    shouldVideoPlay(playing({ isScreenFocused: false })) === false);
  check('application en arriere-plan : pause',
    shouldVideoPlay(playing({ appIsActive: false })) === false);
  check('une feuille ou une modale recouvre : pause',
    shouldVideoPlay(playing({ isCovered: true })) === false);
  check('pause demandee par l\'utilisateur : pause',
    shouldVideoPlay(playing({ manuallyPaused: true })) === false);
});

scenario('La reprise exige visibilite ET focus, pas l\'une ou l\'autre', (check) => {
  check('visible mais ecran sans focus : toujours en pause',
    shouldVideoPlay(playing({ isVisible: true, isScreenFocused: false })) === false);
  check('ecran focalise mais carte invisible : toujours en pause',
    shouldVideoPlay(playing({ isVisible: false, isScreenFocused: true })) === false);
  check('les deux de retour : la lecture reprend',
    shouldVideoPlay(playing({ isVisible: true, isScreenFocused: true })) === true);
  check('focus retrouve mais application encore en arriere-plan : pause',
    shouldVideoPlay(playing({ isScreenFocused: true, appIsActive: false })) === false);
});

scenario('Le seuil de visibilite du fil est 60 %', (check) => {
  check('la constante vaut 60', FEED_VISIBILITY_THRESHOLD_PERCENT === 60,
    String(FEED_VISIBILITY_THRESHOLD_PERCENT));
  check('59 % ne suffit pas', isVisibleEnough(59) === false);
  check('60 % suffit', isVisibleEnough(60) === true);
  check('100 % suffit', isVisibleEnough(100) === true);
  check('une valeur absente ne suffit jamais',
    isVisibleEnough(NaN) === false && isVisibleEnough(undefined) === false);
});

// ---------------------------------------------------------------------------
// Le controleur : un seul lecteur
// ---------------------------------------------------------------------------

scenario('Une seule video joue : reclamer met tous les autres en pause', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('feed:1', fakePlayer('feed1', trace));
  controller.register('feed:2', fakePlayer('feed2', trace));
  controller.register('story:9', fakePlayer('story9', trace));

  controller.claim('feed:1');
  check('le lecteur reclame joue', trace.includes('feed1:play'), trace.join(','));
  check('les deux autres sont mis en pause',
    trace.includes('feed2:pause') && trace.includes('story9:pause'), trace.join(','));
  check('un seul lecteur est actif', controller.activeKey() === 'feed:1', String(controller.activeKey()));

  trace.length = 0;
  controller.claim('story:9');
  check('reclamer ailleurs met le precedent en pause',
    trace.includes('feed1:pause'), trace.join(','));
  check('et lance le nouveau', trace.includes('story9:play'), trace.join(','));
  check('l\'actif a change', controller.activeKey() === 'story:9');
});

scenario('La pause precede toujours la lecture : jamais deux sons ensemble', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('a', fakePlayer('a', trace));
  controller.register('b', fakePlayer('b', trace));
  controller.claim('a');
  trace.length = 0;
  controller.claim('b');
  const pauseIndex = trace.indexOf('a:pause');
  const playIndex = trace.indexOf('b:play');
  check('l\'ancien est mis en pause avant que le nouveau ne joue',
    pauseIndex !== -1 && playIndex !== -1 && pauseIndex < playIndex, trace.join(','));
});

scenario('Le demontage met en pause ET desinscrit : aucun lecteur orphelin', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('feed:1', fakePlayer('feed1', trace));
  controller.claim('feed:1');
  trace.length = 0;

  controller.unregister('feed:1');
  check('le lecteur demonte est mis en pause', trace.includes('feed1:pause'), trace.join(','));
  check('il n\'est plus inscrit', controller.registeredCount() === 0,
    String(controller.registeredCount()));
  check('plus aucun lecteur actif', controller.activeKey() === null, String(controller.activeKey()));

  trace.length = 0;
  controller.claim('feed:1');
  check('reclamer un lecteur desinscrit ne joue rien',
    trace.length === 0, trace.join(','));
});

scenario('Relacher un lecteur ne touche pas les autres', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('a', fakePlayer('a', trace));
  controller.register('b', fakePlayer('b', trace));
  controller.claim('a');
  trace.length = 0;
  controller.release('a');
  check('le lecteur relache est mis en pause', trace.includes('a:pause'), trace.join(','));
  check('l\'autre n\'est pas touche', !trace.includes('b:pause') && !trace.includes('b:play'),
    trace.join(','));
  check('il reste inscrit', controller.registeredCount() === 2);
});

scenario('L\'arriere-plan de l\'application arrete TOUT', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('feed:1', fakePlayer('feed1', trace));
  controller.register('story:9', fakePlayer('story9', trace));
  controller.register('create:preview', fakePlayer('preview', trace));
  controller.claim('feed:1');
  trace.length = 0;

  controller.pauseAll();
  check('les trois lecteurs sont mis en pause',
    trace.filter((entry) => entry.endsWith(':pause')).length === 3, trace.join(','));
  check('aucun n\'a ete relance', !trace.some((entry) => entry.endsWith(':play')), trace.join(','));
  check('plus aucun lecteur actif', controller.activeKey() === null);
  check('les inscriptions survivent : la reprise reste possible',
    controller.registeredCount() === 3, String(controller.registeredCount()));
});

scenario('Un lecteur deja libere ne fait pas tomber l\'ecran', (check) => {
  const trace = [];
  const controller = new VideoPlaybackController();
  controller.register('released', {
    play: () => { throw new Error('Cannot reuse a released shared object'); },
    pause: () => { throw new Error('Cannot reuse a released shared object'); },
  });
  controller.register('alive', fakePlayer('alive', trace));

  let threw = false;
  try {
    controller.claim('alive');
    controller.claim('released');
    controller.pauseAll();
    controller.unregister('released');
  } catch {
    threw = true;
  }
  check('aucune exception ne remonte', threw === false);
  check('le lecteur vivant a bien ete commande', trace.length > 0, trace.join(','));
});

// ---------------------------------------------------------------------------
// Le branchement reel : chaque lecteur de l'application passe par le controleur
// ---------------------------------------------------------------------------

scenario('Tous les lecteurs de l\'application sont inscrits au controleur', (check) => {
  const carousel = read('src/components/media/MediaCarousel.tsx');
  check('le carrousel du fil et du detail passe par le controleur',
    carousel.includes('useExclusiveVideoPlayback('));
  check('il ne pilote plus la lecture lui-meme',
    !/if \(shouldPlay\) player\.play\(\);\s*\n\s*else player\.pause\(\);/.test(carousel));

  const sponsored = read('src/components/feed/SponsoredFeedCard.tsx');
  check('la carte sponsorisee passe par le controleur',
    sponsored.includes('useExclusiveVideoPlayback('));
  check('elle ne lance plus la lecture dans le rappel de mise en place',
    !/instance\.loop = true; if \(isActive\) instance\.play\(\)/.test(sponsored), 'setup');

  const story = read('src/app/(story)/[id].tsx');
  check('la visionneuse de stories passe par le controleur',
    story.includes('useExclusiveVideoPlayback('));
  check('elle tient compte du focus et de l\'arriere-plan',
    story.includes('usePlaybackGate()'));
  check('sa minuterie se fige aussi quand l\'ecran n\'est plus actif',
    story.includes('!screenActive || isPaused'));

  const publication = read('src/app/(create)/publication.tsx');
  check('l\'apercu video de la creation de publication est inscrit',
    publication.includes('usePausableMediaPlayback('));
  const createStory = read('src/app/(create)/story.tsx');
  check('l\'apercu video de la creation de story est inscrit',
    createStory.includes('usePausableMediaPlayback('));
  const audio = read('src/features/culture/components/RemoteAudioPlayer.tsx');
  check('l\'audio de prononciation est inscrit',
    audio.includes('usePausableMediaPlayback('));
});

scenario('La garde focus + arriere-plan est partagee, plus recopiee', (check) => {
  const gate = read('src/features/media/usePlaybackGate.ts');
  check('la garde lit le focus de navigation', gate.includes('useFocusEffect('));
  check('la garde lit l\'etat de l\'application', gate.includes('useAppIsActive()'));
  // La garde vit a part : un composant d'affichage ne doit pas tirer le routeur.
  const hook = read('src/features/media/usePlayback.ts');
  check('le branchement du controleur n\'importe pas expo-router',
    !hook.includes("from 'expo-router'"));

  const feed = read('src/components/feed/VerticalFeedList.tsx');
  check('le fil utilise la garde partagee', feed.includes('usePlaybackGate()'));
  check('le fil ne recopie plus la paire focus/AppState',
    !feed.includes("from '@/hooks/useAppIsActive'"));
  check('le fil rend sa decision avec la regle unique',
    feed.includes('shouldVideoPlay({'));
  check('le seuil de visibilite de la liste est bien 60',
    feed.includes('itemVisiblePercentThreshold: 60'));

  const detail = read('src/app/(post)/[id].tsx');
  check('le detail d\'une publication utilise la garde partagee',
    detail.includes('usePlaybackGate()'));
  check('le detail ne recopie plus la paire focus/AppState',
    !detail.includes("from '@/hooks/useAppIsActive'"));
});

scenario('Le filet global : l\'arriere-plan arrete tout, sans dependre d\'un ecran', (check) => {
  const layout = read('src/app/_layout.tsx');
  check('la racine importe le controleur',
    layout.includes("from '@/features/media/playback'"));
  check('elle arrete tout quand l\'application quitte le premier plan',
    /if \(!appIsActive\) videoPlayback\.pauseAll\(\);/.test(layout));
});

scenario('CP 1.3 — la miniature tient l\'affiche, jamais un rectangle noir', (check) => {
  const carousel = read('src/components/media/MediaCarousel.tsx');
  check('le carrousel affiche la miniature tant que la video n\'est pas prete',
    carousel.includes('loading ?') && carousel.includes('item.thumbnailUrl'));
  check('il ecoute le statut du lecteur pour savoir quand retirer l\'affiche',
    carousel.includes("'statusChange'") && carousel.includes("'readyToPlay'"));

  const story = read('src/app/(story)/[id].tsx');
  check('la story affiche sa miniature par MediaImage avant la premiere image',
    story.includes('posterVisible') && story.includes('<MediaImage'));
  check('elle retire l\'affiche au premier statut lisible',
    story.includes("payload.status === 'readyToPlay'"));

  const sponsored = read('src/components/feed/SponsoredFeedCard.tsx');
  check('la carte sponsorisee affiche aussi une affiche',
    sponsored.includes('posterVisible'));
});

scenario('L\'etat muet choisi par l\'utilisateur n\'est jamais touche par la pause', (check) => {
  const controller = read('src/features/media/playback.ts');
  check('le controleur ne touche jamais au son',
    !controller.includes('.muted'), 'playback.ts');
  const hook = read('src/features/media/usePlayback.ts')
    + read('src/features/media/usePlaybackGate.ts');
  check('les branchements non plus', !hook.includes('.muted'), 'usePlayback.ts');
  const carousel = read('src/components/media/MediaCarousel.tsx');
  check('le carrousel garde son propre reglage, pilote par la prop `muted`',
    carousel.includes('player.muted = muted;'));
});

runAll();
