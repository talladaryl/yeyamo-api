/**
 * C6c P5 — la pastille « 1/N » du carrousel du fil.
 *
 * <p>Ce qui est vérifié : la pastille suit le défilement, elle est masquée pour
 * un média unique, et elle reste bornée à la liste — une inertie de défilement
 * peut dépasser la dernière page, et une largeur de vue nulle arrive pendant la
 * première mesure.</p>
 *
 * <p>Tourne contre le VRAI `components/media/MediaCarousel.tsx`.</p>
 *
 * Execution :  node scripts/tests/_test_carousel_counter.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// Le JSX du composant : `_test_bootstrap` n'enregistre que `.ts`.
require('sucrase/register/tsx');

// `react-native` et `expo-video` sont ecrits en Flow ou natifs : ce harnais ne
// rend rien, il lit la logique du composant.
registerStub('react-native', {
  __esModule: true, View: () => null, Text: () => null, FlatList: () => null,
  ActivityIndicator: () => null, TouchableOpacity: () => null, Platform: { OS: 'ios' },
  StyleSheet: { create: (styles) => styles, absoluteFillObject: {} },
});
registerStub('expo-image', { __esModule: true, Image: () => null });
registerStub('expo-video', { __esModule: true, useVideoPlayer: () => null, VideoView: () => null });
registerStub('@/components/ui/Icon', { __esModule: true, Icon: () => null });
registerStub('@/components/media/MediaImage', { __esModule: true, MediaImage: () => null });
registerStub('./VideoProgressBar', { __esModule: true, VideoProgressBar: () => null });

const { carouselCounterLabel, carouselPageFromOffset } =
  require(PROJECT_ROOT + '/src/components/media/MediaCarousel.tsx');

const { scenario, runAll } = createRunner();

scenario('La pastille dit la page et le total', (check) => {
  check('première page sur trois', carouselCounterLabel(0, 3) === '1/3', String(carouselCounterLabel(0, 3)));
  check('deuxième page', carouselCounterLabel(1, 3) === '2/3', String(carouselCounterLabel(1, 3)));
  check('dernière page', carouselCounterLabel(2, 3) === '3/3', String(carouselCounterLabel(2, 3)));
  check('dix médias', carouselCounterLabel(9, 10) === '10/10', String(carouselCounterLabel(9, 10)));
});

scenario('Un média unique n\'a pas de pastille', (check) => {
  check('un seul média', carouselCounterLabel(0, 1) === null, String(carouselCounterLabel(0, 1)));
  check('aucun média', carouselCounterLabel(0, 0) === null, String(carouselCounterLabel(0, 0)));
  check('deux médias en ont une', carouselCounterLabel(0, 2) === '1/2', String(carouselCounterLabel(0, 2)));
});

scenario('La pastille suit le défilement, page par page', (check) => {
  const WIDTH = 390;
  check('au repos', carouselPageFromOffset(0, WIDTH, 4) === 0);
  check('une page défilée', carouselPageFromOffset(WIDTH, WIDTH, 4) === 1);
  check('à mi-chemin, la page la plus proche',
    carouselPageFromOffset(WIDTH * 1.6, WIDTH, 4) === 2, String(carouselPageFromOffset(WIDTH * 1.6, WIDTH, 4)));
  check('et la pastille le dit', carouselCounterLabel(carouselPageFromOffset(WIDTH * 2, WIDTH, 4), 4) === '3/4');
});

scenario('Jamais hors de la liste', (check) => {
  const WIDTH = 390;
  check('une inertie au-delà de la dernière page reste sur la dernière',
    carouselPageFromOffset(WIDTH * 9, WIDTH, 3) === 2, String(carouselPageFromOffset(WIDTH * 9, WIDTH, 3)));
  check('un rebond négatif reste sur la première',
    carouselPageFromOffset(-120, WIDTH, 3) === 0, String(carouselPageFromOffset(-120, WIDTH, 3)));
  check('une largeur non encore mesurée ne change pas de page',
    carouselPageFromOffset(500, 0, 3) === 0, String(carouselPageFromOffset(500, 0, 3)));
  check('la pastille borne aussi son affichage',
    carouselCounterLabel(99, 3) === '3/3', String(carouselCounterLabel(99, 3)));
});

runAll();
