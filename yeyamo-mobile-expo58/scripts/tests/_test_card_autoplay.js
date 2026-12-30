/**
 * F1.3 — le défilement automatique des cartes d'Explorer.
 *
 * <p>Deux harnais nommés, demandés par le cahier :
 * <strong>CardAutoplayStopsWhenNotVisibleTest</strong> et
 * <strong>CardAutoplayRespectsReduceMotionTest</strong>.</p>
 *
 * <p>La décision vit dans un module PUR (`card-autoplay.ts`), ce qui permet de
 * l'éprouver sans rendre quoi que ce soit. Le câblage du composant, lui, est lu
 * dans sa source : un `AppState` oublié ou un minuteur non nettoyé ne se voit
 * autrement qu'en laissant le téléphone chauffer.</p>
 *
 * Exécution :  node scripts/tests/_test_card_autoplay.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('F1.3 — défilement automatique des cartes');

require('sucrase/register/ts');
const {
  CARD_AUTOPLAY_INTERVAL_MS,
  cardCounterLabel,
  cardPrefetchIndexes,
  nextCardIndex,
  shouldAutoplay,
} = require(path.join(PROJECT_ROOT, 'src/features/explore/card-autoplay.ts'));

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}

/** La source sans ses commentaires — ancrée au début de ligne, voir W.2. */
function code(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

/** Toutes les conditions réunies : la carte défile. */
const RUNNING = {
  total: 5,
  isVisible: true,
  isFocused: true,
  appActive: true,
  isScrolling: false,
  longPressing: false,
  reduceMotion: false,
};

scenario('CardAutoplayStopsWhenNotVisibleTest', (check) => {
  check('une carte visible et au premier plan défile', shouldAutoplay(RUNNING) === true);

  // C'est LE point du test : une carte sortie de l'écran n'a plus de minuteur.
  check('sortie de l\'écran, elle s\'arrête',
    shouldAutoplay({ ...RUNNING, isVisible: false }) === false);
  check('écran sans focus, elle s\'arrête',
    shouldAutoplay({ ...RUNNING, isFocused: false }) === false);
  check('application en arrière-plan, elle s\'arrête',
    shouldAutoplay({ ...RUNNING, appActive: false }) === false);
  check('liste en train de défiler, elle s\'arrête',
    shouldAutoplay({ ...RUNNING, isScrolling: true }) === false);
  check('appui long en cours, elle s\'arrête',
    shouldAutoplay({ ...RUNNING, longPressing: true }) === false);
  check('un média unique ne défile jamais',
    shouldAutoplay({ ...RUNNING, total: 1 }) === false);
  check('aucun média non plus',
    shouldAutoplay({ ...RUNNING, total: 0 }) === false);
});

scenario('CardAutoplayRespectsReduceMotionTest', (check) => {
  check('« réduire les animations » arrête tout',
    shouldAutoplay({ ...RUNNING, reduceMotion: true }) === false);
  // Et rien d'autre ne peut la relancer : la condition prime sur la visibilité.
  check('même visible et au premier plan',
    shouldAutoplay({ ...RUNNING, reduceMotion: true, isVisible: true, appActive: true }) === false);

  // La pastille reste, pour dire qu'il y a d'autres images sur la page de détail.
  check('la pastille annonce toujours le total', cardCounterLabel(0, 5) === '1/5');
  check('et rien pour un média unique', cardCounterLabel(0, 1) === null);
});

scenario('Le minuteur est de 4 s, et la page suivante boucle', (check) => {
  check('l\'intervalle est de 4 secondes', CARD_AUTOPLAY_INTERVAL_MS === 4000);
  check('la page suivante avance', nextCardIndex(0, 5) === 1);
  check('et revient à la première', nextCardIndex(4, 5) === 0);
  // Une carte recyclee peut porter un index du lieu precedent.
  check('un index hors liste repart de zéro', nextCardIndex(9, 5) === 0);
  check('un index négatif aussi', nextCardIndex(-1, 5) === 0);
});

scenario('Seule la page suivante est préchargée', (check) => {
  check('une seule, jamais la galerie entière', cardPrefetchIndexes(0, 5).length === 1);
  check('c\'est bien la suivante', cardPrefetchIndexes(0, 5)[0] === 1);
  check('rien à précharger pour un média unique', cardPrefetchIndexes(0, 1).length === 0);
});

scenario('Le composant est câblé sur ces règles, et nettoie derrière lui', (check) => {
  // Dépouillée : sinon les commentaires s'intercalent entre les motifs cherchés.
  const strip = code(read('components/explore/CardMediaStrip.tsx'));

  check('il lit la décision partagée', /shouldAutoplay\(/.test(strip));
  check('il écoute le passage en arrière-plan', /AppState\.addEventListener/.test(strip));
  /*
   * Corrige apres la regression F1 : cette verification exigeait
   * `useIsFocused()` DANS le composant. C'etait precisement le defaut -- expo
   * router 58 ne monte aucun conteneur de React Navigation, donc le crochet
   * tombait a chaque ouverture d'Explorer. Le focus vient de l'ecran, par le
   * contexte ; voir _test_no_navigation_hook_in_list_components.js.
   */
  check('il écoute le focus de l\'écran, fourni par l\'écran',
    /fromContext\.isFocused/.test(strip) && !/useIsFocused\(\)/.test(strip));
  check('il écoute « réduire les animations »',
    /AccessibilityInfo\.isReduceMotionEnabled/.test(strip));
  check('et son basculement pendant l\'affichage',
    /reduceMotionChanged/.test(strip));
  // Un minuteur non nettoye continuerait pour une carte sortie de l'ecran.
  check('le minuteur est nettoyé au démontage', /clearInterval\(timer\)/.test(strip));
  check('l\'effet dépend de la décision, donc il se remonte',
    /\[fade, items\.length, running\]/.test(strip));
  check('il précharge en VIGNETTE, jamais l\'original',
    /mediaThumbnailUrl/.test(strip) && !/mediaContentUrl/.test(strip));
  check('une vidéo montre son badge et ne se lit pas',
    /VideoPlayBadge/.test(strip) && !/useVideoPlayer/.test(strip));
  // Aucun geste dans la carte : le balayage reste celui de la liste.
  check('aucun carrousel à glisser dans la carte',
    !/pagingEnabled/.test(strip) && !/horizontal/.test(strip));
});

runAll();
