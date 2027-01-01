/**
 * T2b.1 (point 5) — le bouton flottant d'Explorer se distingue, et il s'efface.
 *
 * <p><strong>Les deux défauts.</strong> Il portait un « + », exactement comme le
 * bouton de la barre d'onglets, alors que les deux ouvrent des choses
 * différentes : la barre mène à « publier », celui-ci aux deux actions propres à
 * Explorer. Et il couvrait le lien « Voir tout » de la section placée à sa
 * hauteur.</p>
 *
 * <p><strong>Ce que ce test garantit.</strong> Que l'icône n'est plus un « + »,
 * que l'étiquette dit ce que le bouton OUVRE dans les deux langues, et que la
 * règle de masquage est celle qu'on a voulue -- y compris le cas qui compte le
 * plus : il reste visible en haut de l'écran.</p>
 *
 * Exécution :  node scripts/tests/_test_explore_fab_distinct_and_hides_on_scroll.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('ExploreFabDistinctAndHidesOnScrollTest');

const { emploieLaPhrase, pourquoi, valeur, FR, EN } = require('./_i18n_phrase');
const {
  faudraitMasquer,
  FAB_GESTE_MINIMAL,
  FAB_ZONE_HAUTE,
  FAB_TRANSLATION,
  FAB_DUREE_MS,
} = require(PROJECT_ROOT + '/src/features/explore/fab-visibility.ts');

function lire(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, (bloc) => bloc.replace(/[^\n]/g, ''))
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((ligne) => !ligne.trim().startsWith('//'))
    .join('\n');
}

const EXPLORE = 'src/app/(tabs)/explore.tsx';
const ONGLETS = 'src/app/(tabs)/_layout.tsx';

scenario('L’icône du bouton flottant n’est plus celle de la barre d’onglets', (check) => {
  const explore = strip(lire(EXPLORE));
  check('Lucide MapPinPlus dans le bouton', /<MapPinPlus size=\{28\}/.test(explore));
  check('distinct des onglets', !strip(lire(ONGLETS)).includes('<MapPinPlus') && !explore.includes('<Icon name="add" size={30}'));
  check('sans nouveau paquet', explore.includes("from '@/components/explore/MapPinPlus'") && !explore.includes("from '@expo/vector-icons'"));
  check('translation complète et nettoyage', explore.includes('tabBarHeight + FAB_BOTTOM_GAP + FAB_SIZE') && explore.includes('animation.stop()'));
  check('libellés exacts', valeur(FR, 'explore.home.createInExplore') === 'Créer une aventure ou un lieu'
    && valeur(EN, 'explore.home.createInExplore') === 'Create an adventure or a place');
});

scenario('L’étiquette dit ce que le bouton OUVRE, dans les deux langues', (check) => {
  const explore = strip(lire(EXPLORE));
  check('le bouton porte une étiquette accessible',
    /accessibilityLabel=\{t\('explore\.home\.createInExplore'\)\}/.test(explore));
  check('et elle existe des deux côtés', emploieLaPhrase(explore, 'explore.home.createInExplore'),
    pourquoi(explore, 'explore.home.createInExplore'));
  /*
   * Elle doit NOMMER les deux actions, et non dire « créer » tout court : un
   * lecteur d'écran annonce cette phrase sans rien d'autre autour.
   */
  check('elle nomme l’aventure ET le lieu, en français',
    /aventure/i.test(valeur(FR, 'explore.home.createInExplore'))
    && /lieu/i.test(valeur(FR, 'explore.home.createInExplore')),
    valeur(FR, 'explore.home.createInExplore'));
  check('et en anglais',
    /adventure/i.test(valeur(EN, 'explore.home.createInExplore'))
    && /place/i.test(valeur(EN, 'explore.home.createInExplore')),
    valeur(EN, 'explore.home.createInExplore'));
  check('le rôle est déclaré', /accessibilityRole="button"[\s\S]{0,120}createInExplore|createInExplore[\s\S]{0,120}accessibilityRole="button"/.test(explore));
});

scenario('En HAUT de l’écran, il est toujours visible', (check) => {
  /*
   * C'est la règle qui compte le plus : on arrive en haut, et le bouton doit
   * être là sans qu'on ait rien à faire. Elle l'emporte même sur un geste
   * descendant franc.
   */
  check('au repos tout en haut', faudraitMasquer({ scrollY: 0, precedent: 0, isScrolling: false, masque: false }) === false);
  check('en descendant depuis le haut', faudraitMasquer({ scrollY: 60, precedent: 0, isScrolling: true, masque: false }) === false);
  check('même s’il était masqué, il revient en arrivant en haut',
    faudraitMasquer({ scrollY: 10, precedent: 400, isScrolling: true, masque: true }) === false);
  check('juste à la limite, il reste visible',
    faudraitMasquer({ scrollY: FAB_ZONE_HAUTE, precedent: 400, isScrolling: true, masque: true }) === false);
});

scenario('Il s’efface en descendant, il revient en remontant', (check) => {
  const bas = FAB_ZONE_HAUTE + 200;
  check('un geste descendant franc le masque',
    faudraitMasquer({ scrollY: bas + 100, precedent: bas, isScrolling: true, masque: false }) === true);
  check('un geste montant franc le ramène',
    faudraitMasquer({ scrollY: bas, precedent: bas + 100, isScrolling: true, masque: true }) === false);
  /*
   * Le seuil est ce qui empêche le clignotement : un défilement est bruité, et
   * quelques points de tremblement ne doivent rien décider.
   */
  check('un tremblement descendant ne décide rien',
    faudraitMasquer({ scrollY: bas + FAB_GESTE_MINIMAL - 1, precedent: bas, isScrolling: true, masque: false }) === false);
  check('un tremblement montant non plus',
    faudraitMasquer({ scrollY: bas, precedent: bas + FAB_GESTE_MINIMAL - 1, isScrolling: true, masque: true }) === true);
  check('pile au seuil, rien ne change encore',
    faudraitMasquer({ scrollY: bas + FAB_GESTE_MINIMAL, precedent: bas, isScrolling: true, masque: false }) === false);
});

scenario('À l’ARRÊT du défilement, il revient', (check) => {
  const bas = FAB_ZONE_HAUTE + 400;
  check('le doigt relâché le ramène',
    faudraitMasquer({ scrollY: bas, precedent: bas - 300, isScrolling: false, masque: true }) === false);
  check('et il ne se masque jamais à l’arrêt',
    faudraitMasquer({ scrollY: bas + 500, precedent: bas, isScrolling: false, masque: false }) === false);
});

scenario('Une suite de gestes complète se comporte comme prévu', (check) => {
  /*
   * Le scénario de la capture : on arrive, on descend jusqu'à la section dont
   * le lien était recouvert, on remonte un peu, on lâche.
   */
  const gestes = [
    { scrollY: 0, isScrolling: false, attendu: false, quoi: 'à l’arrivée' },
    { scrollY: 40, isScrolling: true, attendu: false, quoi: 'premiers points' },
    { scrollY: 300, isScrolling: true, attendu: true, quoi: 'on descend' },
    { scrollY: 700, isScrolling: true, attendu: true, quoi: 'on continue' },
    { scrollY: 600, isScrolling: true, attendu: false, quoi: 'on remonte' },
    { scrollY: 600, isScrolling: false, attendu: false, quoi: 'on lâche' },
    { scrollY: 20, isScrolling: true, attendu: false, quoi: 'retour en haut' },
  ];
  let masque = false;
  let precedent = 0;
  for (const geste of gestes) {
    masque = faudraitMasquer({ scrollY: geste.scrollY, precedent, isScrolling: geste.isScrolling, masque });
    if (Math.abs(geste.scrollY - precedent) > FAB_GESTE_MINIMAL) precedent = geste.scrollY;
    check(`${geste.quoi} — ${geste.attendu ? 'masqué' : 'visible'}`, masque === geste.attendu,
      `scrollY ${geste.scrollY}, masqué ${masque}`);
  }
});

scenario('L’animation est une TRANSLATION, et rien d’autre', (check) => {
  const explore = strip(lire(EXPLORE));
  check('le bouton est enveloppé dans une vue animée', /<Animated\.View/.test(explore));
  check('elle translate', /transform: \[\{ translateY: fabTranslation \}\]/.test(explore));
  /*
   * Design plat : ni fondu, ni ombre nouvelle. L'ombre existante du bouton
   * reste celle d'avant -- on ne l'anime pas, et on n'en ajoute pas.
   */
  check('aucune opacité animée', !/opacity: fab|animatedOpacity|Animated[\s\S]{0,200}opacity:/.test(explore));
  check('aucune ombre animée', !/shadow[A-Za-z]*: fab/.test(explore));
  check('l’animation est courte', FAB_DUREE_MS > 0 && FAB_DUREE_MS <= 250, String(FAB_DUREE_MS));
  check('elle sort de l’écran, elle ne rétrécit pas',
    FAB_TRANSLATION > 0 && !/scale/.test(explore.slice(explore.indexOf('fabTranslation'))));
  // Hors fil JavaScript : sinon l'animation saccade pendant le defilement.
  check('elle tourne sur le pilote natif', /useNativeDriver: true/.test(explore));
  // Masque, il ne doit plus RIEN intercepter : sinon il couvre encore le lien.
  check('masqué, il n’intercepte plus les appuis',
    /pointerEvents=\{fabMasque \? 'none' : 'auto'\}/.test(explore));
});

scenario('La décision vient du module partagé, pas de l’écran', (check) => {
  const explore = strip(lire(EXPLORE));
  check('l’écran appelle le crochet', /useFabMasque\(scrollState\.value\.scrollY, scrollState\.value\.isScrolling\)/.test(explore));
  check('et il ne recalcule rien lui-même',
    !/scrollY >[\s\S]{0,40}setFab/.test(explore) && !/const fabMasque = scroll/.test(explore));
  const module = strip(lire('src/features/explore/fab-visibility.ts'));
  check('le délai de repos est annulé', module.includes('setTimeout(') && module.includes('return () => clearTimeout(timer)'));
  check('la règle est une fonction PURE', /export function faudraitMasquer\(/.test(module));
  check('elle ne lit ni store ni navigation',
    !/useLanguageStore|useThemeStore|useIsFocused|useRouter/.test(module));
});

runAll();
