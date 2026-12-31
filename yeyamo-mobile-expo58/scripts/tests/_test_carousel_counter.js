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

/*
 * G3 R49. La lecture de source, pour verifier la CHAINE du fil : ce harnais
 * charge le composant, mais la question « tous les medias sont-ils passes ? »
 * se lit dans le code, pas dans un rendu que ce harnais ne fait pas.
 */
const fs = require('fs');
function readSource(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function code(relative) {
  return readSource(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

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

// ---- 3b.1 h (D5) : la pastille est posee SUR le media ---------------------

scenario('La pastille est mesuree sur le CADRE, jamais sur l\'ecran', (check) => {
  const fs = require('fs');
  const source = fs.readFileSync(
    path.join(PROJECT_ROOT, 'src/components/media/MediaCarousel.tsx'), 'utf8').replace(/\r\n/g, '\n');

  // Elle vit dans la vue racine du carrousel, dont la taille est le cadre du
  // media : `width` et `height` recus en proprietes.
  check('elle est posee en absolu dans le cadre', source.includes('className="absolute right-3 rounded-xl px-2 py-1"'));
  check('a 12 points du bord droit', source.includes('export const COUNTER_INSET = 12;'));
  check('et son retrait du haut est pilote', source.includes('style={{ top: counterTopInset, backgroundColor: OVERLAY_BACKGROUND }}'));
  // Rien dans le composant ne lit la zone de securite : c'est l'appelant qui sait
  // si son cadre commence au bord de l'ecran.
  check('le composant ne lit jamais la zone de securite lui-meme',
    !source.includes('useSafeAreaInsets'));

  const feed = fs.readFileSync(
    path.join(PROJECT_ROOT, 'src/components/feed/VerticalFeedItem.tsx'), 'utf8').replace(/\r\n/g, '\n');
  // Le fil, dont le cadre EST l'ecran, ajoute la marge du haut : sans elle la
  // pastille se posait a cote de l'heure et du reseau.
  check('le fil ajoute la marge de securite du haut',
    feed.includes('counterTopInset={insets.top + COUNTER_INSET}'));

  for (const screen of ['src/app/(post)/[id].tsx', 'src/app/(offers)/[id].tsx']) {
    const code = fs.readFileSync(path.join(PROJECT_ROOT, screen), 'utf8');
    check(`${screen} garde le retrait par defaut`, !code.includes('counterTopInset'));
  }
});

scenario('La pastille disparait pour un media unique', (check) => {
  // Deja vrai avant ce lot, et verifie ici parce que D5 ne le change pas.
  check('un seul media : aucune pastille', carouselCounterLabel(0, 1) === null);
  check('deux medias : une pastille', carouselCounterLabel(0, 2) === '1/2');
});

// ---------------------------------------------------------------------------
// G3 R49 — la pastille est bien posee sur le media DANS LE FIL
// ---------------------------------------------------------------------------

scenario('Le fil passe TOUS les médias au carrousel, donc la pastille s\'affiche', (check) => {
  /*
   * R49 demandait « une publication a plusieurs images affiche le compteur pose
   * sur le media, comme sur le detail ». La relecture montre que c'etait DEJA le
   * cas : rien n'a ete corrige ici. Ce scenario le FIGE, parce que la chaine est
   * longue -- l'API garde tous les medias, la carte les passe tous, le carrousel
   * n'affiche la pastille qu'au-dela d'un -- et il suffit qu'un maillon prenne
   * `media[0]` pour que la pastille disparaisse sans bruit.
   */
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('la carte construit ses pages depuis TOUS les medias',
    /post\.media\.map\(\(media\) => \(\{/.test(item), 'un maillon ne garde qu\'un media');
  check('aucun media n\'est tronque', !/post\.media\[0\]|post\.media\.slice\(0, 1\)/.test(item));
  check('elle utilise bien le carrousel partage', /<MediaCarousel/.test(item));
  check('et lui donne le decalage du haut du fil',
    /counterTopInset=\{insets\.top \+ COUNTER_INSET\}/.test(item),
    'sans cela la pastille passerait sous la barre d\'etat');

  const api = code('src/features/feed/feed.api.ts');
  check('l\'API garde tous les identifiants de media',
    /item\.mediaIds\.map\(/.test(api));
  check('et n\'en tronque aucun',
    !/mediaIds\.slice\(0, 1\)|mediaIds\[0\]\s*\]/.test(api));
});

scenario('La pastille du fil est la MEME que celle du detail', (check) => {
  // Une seule implementation : la pastille ne peut pas diverger entre les deux.
  const carousel = code('src/components/media/MediaCarousel.tsx');
  // La DECLARATION ne compte pas : on cherche les points d'APPEL.
  const calls = (carousel.match(/(?<!function )carouselCounterLabel\(/g) ?? []).length;
  check('le libelle n\'est calcule qu\'a un seul endroit', calls === 1, `${calls} appels`);
  check('et il est rendu dans le carrousel partage',
    /<Text className="text-xs font-semibold text-white">\{carouselCounterLabel\(index, items\.length\)\}<\/Text>/
      .test(carousel));
  // Le fil et la fiche d'offre passent par ce meme composant.
  for (const relative of ['src/components/feed/VerticalFeedItem.tsx', 'src/app/(offers)/[id].tsx']) {
    check(`${relative} passe par le carrousel partage`, /<MediaCarousel/.test(code(relative)));
  }
});

runAll();
