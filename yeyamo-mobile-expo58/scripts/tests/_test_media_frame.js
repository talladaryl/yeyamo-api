/**
 * T2-D 3.2 — le cadre d'un média suit son ratio réel (règle R-a3).
 *
 * <p>Constat : `VerticalFeedList` imposait le plein écran par construction
 * (`pagingEnabled`, `snapToInterval={itemHeight}`, `getItemLayout` à hauteur
 * constante). Tout média y était recadré dans un cadre vertical plein écran :
 * une photo 16:9 perdait ses bords, un panorama n'avait plus de sujet.</p>
 *
 * <p>Correction : une règle unique et pure, `mediaFrame`. Ratio réel borné entre
 * 9:16 et 1,91:1, hauteur plafonnée à 75 % de la hauteur visible, affichage en
 * entier (contain) sur fond plat hors de ces bornes, repli 4:5 quand les
 * dimensions manquent ou ne sont pas crédibles.</p>
 *
 * Execution :  node scripts/tests/_test_media_frame.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  mediaFrame,
  hasUsableDimensions,
  MIN_ASPECT_RATIO,
  MAX_ASPECT_RATIO,
  FALLBACK_ASPECT_RATIO,
  MAX_HEIGHT_SHARE,
  MAX_CREDIBLE_DIMENSION,
} = require(PROJECT_ROOT + '/src/features/feed/media-frame.ts');

const { scenario, runAll } = createRunner();

/** Un écran de référence : 390 de large, 780 de haut visible. */
const SCREEN = { frameWidth: 390, visibleHeight: 780 };
/** Le plafond : 75 % de 780. */
const CEILING = 585;

const close = (value, expected, tolerance = 0.001) => Math.abs(value - expected) <= tolerance;

scenario('Les bornes sont celles de la règle F1.1', (check) => {
  /*
   * F1.1 resserre la borne basse de 9:16 a 4:5. Elle vaut desormais la meme chose
   * que le repli, ce qui est l'interet : la mesure tardive d'un portrait ne peut
   * plus qu'ELARGIR le cadre, donc la page ne remonte pas sous le doigt.
   */
  check('le portrait le plus haut est 4:5', close(MIN_ASPECT_RATIO, 0.8), String(MIN_ASPECT_RATIO));
  check('la borne basse vaut le repli, par construction',
    close(MIN_ASPECT_RATIO, FALLBACK_ASPECT_RATIO));
  check('le paysage le plus large est 1,91:1', close(MAX_ASPECT_RATIO, 1.91), String(MAX_ASPECT_RATIO));
  check('le repli est 4:5', close(FALLBACK_ASPECT_RATIO, 0.8), String(FALLBACK_ASPECT_RATIO));
  check('le plafond est 75 %', close(MAX_HEIGHT_SHARE, 0.75), String(MAX_HEIGHT_SHARE));
});

scenario('Un carré garde son ratio', (check) => {
  const frame = mediaFrame({ width: 1000, height: 1000, ...SCREEN });

  check('le ratio est 1', close(frame.aspectRatio, 1), String(frame.aspectRatio));
  check('la hauteur vaut la largeur', frame.height === 390, String(frame.height));
  check('le média remplit le cadre', frame.contain === false);
  check('et ce n\'est pas un repli', frame.fallback === false);
});

scenario('Un paysage 16:9 garde son ratio : il est dans les bornes', (check) => {
  const frame = mediaFrame({ width: 1920, height: 1080, ...SCREEN });

  check('le ratio reste 16:9', close(frame.aspectRatio, 1920 / 1080), String(frame.aspectRatio));
  check('la hauteur suit', frame.height === Math.round(390 / (1920 / 1080)), String(frame.height));
  check('rien n\'est posé en entier', frame.contain === false);
});

scenario('Un portrait 9:16 est désormais ramené à la borne 4:5', (check) => {
  const frame = mediaFrame({ width: 1080, height: 1920, ...SCREEN });

  /*
   * 0,5625 est maintenant SOUS la borne : le cadre est pose a 4:5, soit
   * 390 / 0,8 = 488 points -- bien en dessous du plafond de 585, qui ne joue
   * donc plus. Avant F1.1 ce meme media donnait un cadre de 585 points, et
   * c'est 97 points de page gagnes sur chaque fiche en portrait.
   */
  check('le ratio est ramené à 4:5', close(frame.aspectRatio, 0.8), String(frame.aspectRatio));
  check('la hauteur suit la borne, pas le plafond',
    frame.height === Math.round(390 / 0.8), String(frame.height));
  check('le plafond ne joue plus pour ce média', frame.height < CEILING, String(frame.height));
  check('donc le média est posé en entier', frame.contain === true);
});

scenario('Un portrait plus haut que la borne est posé en entier', (check) => {
  // 1000x2500 = 0,4 : bien en dessous de la borne basse.
  const frame = mediaFrame({ width: 1000, height: 2500, ...SCREEN });

  check('le ratio est ramené à la borne basse',
    close(frame.aspectRatio, MIN_ASPECT_RATIO), String(frame.aspectRatio));
  check('la hauteur suit la borne', frame.height === Math.round(390 / MIN_ASPECT_RATIO),
    String(frame.height));
  check('et reste sous le plafond', frame.height <= CEILING, String(frame.height));
  check('le média est affiché en entier, jamais recadré', frame.contain === true);
  check('et ce n\'est pas un repli : les dimensions étaient connues', frame.fallback === false);
});

scenario('Un panorama 3:1 est ramené à 1,91:1 et posé en entier', (check) => {
  const frame = mediaFrame({ width: 3000, height: 1000, ...SCREEN });

  check('le ratio est la borne haute', close(frame.aspectRatio, MAX_ASPECT_RATIO), String(frame.aspectRatio));
  check('la hauteur suit la borne', frame.height === Math.round(390 / MAX_ASPECT_RATIO), String(frame.height));
  check('le média est affiché en entier', frame.contain === true);
});

scenario('Sans dimensions, le cadre est 4:5', (check) => {
  for (const absent of [
    { width: null, height: null },
    { width: 0, height: 0 },
    { width: undefined, height: undefined },
    { width: 1000, height: null },
    { width: -5, height: 10 },
  ]) {
    const frame = mediaFrame({ ...absent, ...SCREEN });
    check(`${JSON.stringify(absent)} : ratio 4:5`,
      close(frame.aspectRatio, FALLBACK_ASPECT_RATIO), String(frame.aspectRatio));
    check(`${JSON.stringify(absent)} : marqué comme repli`, frame.fallback === true);
    // 390 / 0,8 = 487,5 : sous le plafond, donc le média remplit le cadre.
    check(`${JSON.stringify(absent)} : hauteur 488`, frame.height === 488, String(frame.height));
  }
});

scenario('Une valeur absurde retombe sur le repli', (check) => {
  const tooWide = mediaFrame({ width: MAX_CREDIBLE_DIMENSION + 1, height: 1000, ...SCREEN });
  check('largeur au-delà de 20000 : repli 4:5',
    tooWide.fallback === true && close(tooWide.aspectRatio, FALLBACK_ASPECT_RATIO));

  const tooTall = mediaFrame({ width: 1000, height: 999999, ...SCREEN });
  check('hauteur au-delà de 20000 : repli 4:5',
    tooTall.fallback === true && close(tooTall.aspectRatio, FALLBACK_ASPECT_RATIO));

  // La borne elle-meme reste acceptee : c'est « au-dela » qui est refuse.
  const atTheLimit = mediaFrame({ width: MAX_CREDIBLE_DIMENSION, height: MAX_CREDIBLE_DIMENSION, ...SCREEN });
  check('20000 pile reste crédible', atTheLimit.fallback === false);

  const notANumber = mediaFrame({ width: Number.NaN, height: Number.POSITIVE_INFINITY, ...SCREEN });
  check('NaN et Infinity : repli', notANumber.fallback === true);
});

scenario('hasUsableDimensions dit la même chose que le cadre', (check) => {
  check('1080x1920 est utilisable', hasUsableDimensions(1080, 1920) === true);
  check('0 ne l\'est pas', hasUsableDimensions(0, 1920) === false);
  check('null non plus', hasUsableDimensions(null, null) === false);
  check('au-delà de 20000 non plus', hasUsableDimensions(30000, 100) === false);
});

scenario('Le plafond suit la hauteur visible, pas une constante', (check) => {
  const small = mediaFrame({ width: 1000, height: 2000, frameWidth: 390, visibleHeight: 400 });
  check('sur un écran court, le plafond vaut 300', small.height === 300, String(small.height));

  const tall = mediaFrame({ width: 1000, height: 2000, frameWidth: 390, visibleHeight: 1200 });
  // 390 / 0,8 = 488, sous 900 : c'est la borne de ratio qui decide, pas le plafond.
  check('sur un écran haut, c\'est la borne de ratio qui décide',
    tall.height === Math.round(390 / MIN_ASPECT_RATIO), String(tall.height));
});

scenario('Une hauteur visible inconnue ne plafonne rien', (check) => {
  const frame = mediaFrame({ width: 1000, height: 2500, frameWidth: 390, visibleHeight: 0 });

  check('la borne de ratio s\'applique seule',
    frame.height === Math.round(390 / MIN_ASPECT_RATIO), String(frame.height));
  check('et le média reste posé en entier', frame.contain === true);
});

/** Le code sans ses commentaires : ils citent ce qu'ils remplacent. */
const code = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

/**
 * DÉCISION DE DARYL : le fil RESTE en plein écran.
 *
 * <p>La phase 3.3 avait retiré `pagingEnabled`, `snapToInterval` et
 * `snapToAlignment`, et fait suivre à chaque élément la hauteur de son média.
 * Daryl a demandé l'affichage d'avant, à l'identique : un média par écran,
 * défilement par pages. Les deux fichiers du fil ont donc été rendus tels
 * qu'ils étaient, et c'est ce que cette vérification fige — pour qu'on ne les
 * change pas par mégarde une deuxième fois.</p>
 *
 * <p>La règle de ratio, elle, n'est pas annulée : elle reste la source unique du
 * cadre pour le DÉTAIL d'une publication, et les dimensions mesurées par
 * media-service (orientation EXIF, ffprobe) restent acquises.</p>
 */
scenario('Le fil garde son plein écran, par décision de Daryl', (check) => {
  const list = code('src/components/feed/VerticalFeedList.tsx');

  check('la pagination est en place', list.includes('pagingEnabled'));
  check('l\'accrochage suit la hauteur de l\'écran', list.includes('snapToInterval={itemHeight}'));
  check('l\'alignement est imposé', list.includes('snapToAlignment="start"'));
  check('getItemLayout rend une hauteur constante',
    /length: itemHeight, offset: itemHeight \* index/.test(list));
  check('la liste ne calcule plus de cadre par élément', !list.includes('mediaFrame({'));

  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('l\'élément reprend la hauteur de l\'écran', item.includes('height: itemHeight'));
  check('et le média la remplit', item.includes('height={itemHeight}'));
  check('le fond reste plat et uni', item.includes('bg-[#0A0A0A]'));
  check('aucun dégradé ni flou', !item.includes('Gradient') && !item.includes('Blur'));

  // Le seul correctif de la phase 3 qui SURVIT dans le fil : la cible tactile
  // du bouton, demandee en 3.0 et sans rapport avec le cadrage.
  check('le correctif Android du bouton est conservé', item.includes('className="mt-1 mb-1"'));
});

scenario('Le contrôleur vidéo unique est intact (CP 1)', (check) => {
  const list = code('src/components/feed/VerticalFeedList.tsx');
  check('la décision de lecture reste celle de playback.ts', list.includes('shouldVideoPlay({'));
  check('le seuil de visibilité reste 60 %', list.includes('itemVisiblePercentThreshold: 60'));
  check('la garde focus / arrière-plan est toujours lue',
    list.includes('gate.isScreenFocused') && list.includes('gate.appIsActive'));
  check('une feuille ouverte couvre toujours la lecture', list.includes('isCovered: sheetOpen || suspended'));
});

scenario('La règle est écrite une seule fois, et le détail la lit', (check) => {
  const rule = fs.readFileSync(path.join(PROJECT_ROOT, 'src/features/feed/media-frame.ts'), 'utf8');
  check('aucun dégradé n\'est évoqué comme solution', !rule.includes('Gradient'));
  check('le repli est nommé, pas deviné', rule.includes('FALLBACK_ASPECT_RATIO'));
  check('les dimensions viennent du serveur',
    rule.includes('media-service') && rule.includes('MediaAttachment.width/height'));
  check('la javadoc dit où la règle s\'applique vraiment',
    rule.includes('reste en plein écran par décision'));

  // Le detail d'une publication : le cadre prend le ratio du PREMIER media, les
  // autres s'y posent en entier -- d'ou `contain` des qu'il y en a plus d'un.
  const detail = code('src/app/(post)/[id].tsx');
  check('le détail applique la règle', detail.includes('mediaFrame({'));
  check('et n\'impose plus 4:5 à tout le monde', !detail.includes('height={width * 1.25}'));
  check('les médias suivants d\'un carrousel sont posés en entier',
    detail.includes("detailFrame.contain || carouselItems.length > 1 ? 'contain' : 'cover'"));

  /*
   * La couverture d'un evenement la lit aussi (T2-D 4.3), mais par le CROCHET
   * PARTAGE depuis F1.1 : la page d'un evenement, celle d'un lieu, celle d'une
   * offre et le detail d'une publication posent toutes leur cadre de la meme
   * facon, et c'est `useFirstMediaFrame` qui appelle `mediaFrame`. Verifier la
   * presence de `mediaFrame({` dans chaque ecran reviendrait a interdire
   * justement la mise en facteur que F1.1 demande.
   */
  const frameHook = code('src/features/media/useFirstMediaFrame.ts');
  check('le crochet partagé applique la règle', frameHook.includes('mediaFrame({'));
  for (const [quoi, chemin] of Object.entries({
    'événement': 'src/app/(events)/[id].tsx',
    'lieu': 'src/app/(places)/[id].tsx',
    'offre': 'src/app/(offers)/[id].tsx',
    'expérience': 'src/app/(experiences)/[id].tsx',
  })) {
    check(quoi + ' : la couverture lit la règle partagée',
      code(chemin).includes('useFirstMediaFrame({'));
  }

  // La grille du profil garde ses vignettes carrees : meme largeur, meme hauteur.
  const grid = code('src/components/profile/PublicationGrid.tsx');
  check('la grille du profil garde ses vignettes carrées',
    grid.includes('{ width: itemSize, height: itemSize }'));
});

runAll();
