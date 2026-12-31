/**
 * G3 R52 — le bouton « Vues » est atteignable, et le cadrage est celui du fil.
 *
 * <p><strong>Le recouvrement, et il était exact.</strong> Le bouton « Vues »
 * était posé à `bottom: insets.bottom + 16` et la légende à
 * `bottom: bottomInset + 16` avec `bottomInset = insets.bottom` : <strong>le
 * même décalage au point près</strong>. Et la légende s'étend sur toute la
 * largeur (`left-4 right-4`), donc elle recouvrait entièrement le bouton — qui
 * n'existe que sur sa propre story. Dès qu'une story portait un texte, on ne
 * pouvait plus savoir qui l'avait vue.</p>
 *
 * <p><strong>Le cadrage.</strong> Le fil rend ses médias en `contain`
 * (`VerticalFeedItem.tsx:330`), la story les rendait en `cover` — qui RECADRE
 * pour remplir. Sur une photo 16/9 dans un écran 9/19,5, cela coupe la moitié de
 * l'image : c'est le « zoom excessif » de la recette.</p>
 *
 * <p><strong>Les cibles touchables.</strong> Le bouton faisait environ 32 points
 * de haut (`py-2` autour d'une icône de 16), et « Voir plus » encore moins
 * (`py-1`). La règle est 44.</p>
 *
 * Exécution :  node scripts/tests/_test_story_viewers_button_reachable.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('StoryViewersButtonIsReachableTest');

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

const STORY = 'src/app/(story)/[id].tsx';
const FEED = 'src/components/feed/VerticalFeedItem.tsx';

scenario('La légende ne recouvre plus le bouton « Vues »', (check) => {
  const story = code(STORY);
  /*
   * LA règle. La légende doit commencer au-dessus du bouton, et seulement
   * quand ce bouton existe — il n'apparaît que sur sa propre story.
   */
  check('un dégagement est réservé au bouton',
    /const VIEWS_BUTTON_CLEARANCE = 56;/.test(story));
  check('la légende s’en décale, et seulement sur sa propre story',
    /bottomInset=\{insets\.bottom \+ \(isOwnStory \? VIEWS_BUTTON_CLEARANCE : 0\)\}/.test(story),
    'la légende est encore au même niveau que le bouton');
  // Le degagement couvre bien la cible de 44 plus un ecart lisible.
  check('le dégagement dépasse la cible de 44 points', 56 >= 44 + 8);
});

scenario('Le bouton « Vues » atteint 44 points', (check) => {
  const story = code(STORY);
  const button = story.slice(story.indexOf('setViewersOpen(true)'),
    story.indexOf('setViewersOpen(true)') + 700);
  check('il déclare une hauteur minimale de 44', /minHeight: 44/.test(button), button.slice(0, 200));
  check('et une marge de frappe autour',
    /hitSlop=\{\{ top: 8, bottom: 8, left: 8, right: 8 \}\}/.test(button));
  check('il garde son libellé d’accessibilité',
    /accessibilityLabel=\{`Voir qui a vu cette story/.test(button));
  check('et son rôle', /accessibilityRole="button"/.test(button));
  // Le rayon reste a 12 au moins : la charte vise les rectangles.
  check('le rayon reste conforme', /rounded-xl/.test(button));
});

scenario('« Voir plus » est une cible, pas une ligne de texte', (check) => {
  const story = code(STORY);
  const toggle = story.slice(story.indexOf('onPress={toggle}'), story.indexOf('onPress={toggle}') + 400);
  check('il déclare 44 points', /minHeight: 44/.test(toggle), toggle.slice(0, 160));
  check('et une marge de frappe', /hitSlop=/.test(toggle));
  check('plus de py-1 ras du texte', !/className="mt-2 self-center px-3 py-1"/.test(story));
});

scenario('Le cadrage est celui du fil, pas un recadrage', (check) => {
  const story = code(STORY);
  const feed = code(FEED);
  check('le fil rend en contain', /contentFit="contain"/.test(feed));
  check('la story aussi, désormais', /contentFit="contain"/.test(story));
  /*
   * `cover` RECADRE pour remplir : sur une photo 16/9 dans un ecran 9/19,5, il
   * en coupe la moitie. Il ne doit plus rester un seul `cover` dans cet ecran.
   */
  check('plus aucun cover dans l’écran de story', !/contentFit="cover"/.test(story),
    'un recadrage subsiste');

  // Les TROIS rendus de l'ecran : la video, son affiche, et l'image.
  const occurrences = (story.match(/contentFit="contain"/g) ?? []).length;
  check('les trois rendus sont alignés', occurrences === 3, `${occurrences} rendus`);
});

scenario('Le bouton n’existe que pour l’auteur de la story', (check) => {
  const story = code(STORY);
  check('il est conditionné à sa propre story', /\{isOwnStory \? \(/.test(story));
  // Et la liste des vues est mise en pause pendant qu'elle est ouverte : sans
  // cela la story continuerait d'avancer sous la feuille.
  check('la lecture s’arrête quand la liste est ouverte',
    /viewersOpen/.test(story) && /isPaused \|\| viewersOpen/.test(story));
});

runAll();
