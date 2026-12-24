/**
 * T2-D 2.1 et 2.2 — un seul bouton d'action, compact, avec une vraie cible.
 *
 * <p>Constat : chaque surface dessinait le sien. Dans le fil, « Accéder au
 * groupe » faisait 48 de haut (`min-h-12 py-3`) et TOUTE la largeur du panneau,
 * posé sur le média -- plus imposant que la légende de la publication. Sur la
 * page d'un événement, le même bouton faisait 52 (`min-h-13 py-3.5`). La puce
 * « Voir la recette » était un troisième dessin : rayon plein, texte 12. Aucune
 * de ces trois formes ne garantissait une zone tactile de 44.</p>
 *
 * <p>Correction : `PostActionButton`, un seul composant. Hauteur DESSINÉE 36,
 * cible portée à 44 par `hitSlop`, texte 14 semi-gras, icône Feather 16, rayon
 * 12, fond plat, largeur au contenu. `fullWidth` existe, mais seulement pour
 * l'action principale d'une page de détail (2.2).</p>
 *
 * Execution :  node scripts/tests/_test_post_action_button.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  POST_ACTION_BUTTON_HEIGHT,
  POST_ACTION_MIN_TOUCH_SIZE,
  POST_ACTION_ICON_SIZE,
  postActionVerticalSlop,
  postActionTouchableHeight,
} = require(PROJECT_ROOT + '/src/components/ui/post-action-button.metrics.ts');

const { scenario, runAll } = createRunner();

const read = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

/** Le code sans ses commentaires : ils citent les dimensions qu'ils remplacent. */
const code = (relative) =>
  read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

/** Les surfaces qui portent un bouton d'action de publication ou de carte. */
const SURFACES = [
  'src/components/feed/VerticalFeedItem.tsx',
  'src/app/(events)/[id].tsx',
  'src/app/(events)/[id]/tickets.tsx',
];

scenario('Les mesures du bouton sont celles demandées', (check) => {
  check('hauteur dessinée 36', POST_ACTION_BUTTON_HEIGHT === 36, String(POST_ACTION_BUTTON_HEIGHT));
  check('cible tactile 44', POST_ACTION_MIN_TOUCH_SIZE === 44, String(POST_ACTION_MIN_TOUCH_SIZE));
  check('icône Feather 16', POST_ACTION_ICON_SIZE === 16, String(POST_ACTION_ICON_SIZE));
});

scenario('Le hitSlop comble exactement l\'écart entre le dessin et la cible', (check) => {
  const button = code('src/components/ui/PostActionButton.tsx');
  check('le complément est calculé, pas écrit à la main',
    button.includes('postActionVerticalSlop()'));
  check('et il est posé sur le haut et le bas',
    button.includes('hitSlop={{ top: VERTICAL_SLOP, bottom: VERTICAL_SLOP'));
  check('le debord vaut 4', postActionVerticalSlop() === 4, String(postActionVerticalSlop()));
  // 36 + 4 + 4 = 44 : la verification qui compte.
  check('la hauteur touchable est bien 44',
    postActionTouchableHeight() === POST_ACTION_MIN_TOUCH_SIZE,
    String(postActionTouchableHeight()));
});

scenario('Le dessin suit les conventions du projet', (check) => {
  const button = code('src/components/ui/PostActionButton.tsx');
  check('rayon 12', button.includes('rounded-xl'));
  check('texte 14 semi-gras', button.includes('text-sm font-semibold'));
  check('icônes Feather', button.includes("from '@expo/vector-icons'") && button.includes('<Feather'));
  check('aucun dégradé', !button.includes('Gradient'));
  check('largeur au contenu par défaut', button.includes("fullWidth ? 'w-full' : 'self-start'"));
  check('un état chargement', button.includes('<ActivityIndicator'));
  check('un état désactivé qui atténue sans effacer',
    button.includes('opacity: inactive ? 0.55 : 1'));
  check('l\'état est annoncé aux lecteurs d\'écran',
    button.includes('accessibilityState={{ disabled: inactive, busy: isLoading }}'));
});

scenario('Aucune surface ne redessine son bouton d\'action', (check) => {
  for (const surface of SURFACES) {
    const source = code(surface);
    check(`${surface} utilise le composant partagé`, source.includes('<PostActionButton'), surface);
    // Les anciennes hauteurs, chacune nommée : si l'une revient, le harnais le dit.
    check(`${surface} n'a plus de bouton de 48`, !source.includes('min-h-12 flex-row items-center justify-center rounded-xl'), surface);
    check(`${surface} n'a plus de bouton de 52`, !source.includes('min-h-13 flex-row items-center justify-center rounded-xl'), surface);
  }
});

scenario('Dans le fil, aucun bouton d\'action ne prend toute la largeur', (check) => {
  const feed = code('src/components/feed/VerticalFeedItem.tsx');
  check('le bouton du groupe est compact', /<PostActionButton[\s\S]{0,400}label="Accéder au groupe"/.test(feed));
  check('et il ne demande pas la pleine largeur',
    !/<PostActionButton[\s\S]{0,400}fullWidth[\s\S]{0,200}label="Accéder au groupe"/.test(feed)
      && !/label="Accéder au groupe"[\s\S]{0,300}fullWidth/.test(feed));
  check('la puce d\'un contenu lié passe par le même composant',
    /<PostActionButton[\s\S]{0,300}variant="overlay"/.test(feed));
  check('elle n\'est plus une pastille à rayon plein',
    !feed.includes('rounded-full bg-white/15'));
});

scenario('La pleine largeur reste à l\'action principale d\'une page de détail', (check) => {
  const event = code('src/app/(events)/[id].tsx');
  check('« Acheter un billet » garde sa pleine largeur',
    /label="Acheter un billet"[\s\S]{0,200}fullWidth|fullWidth[\s\S]{0,200}label="Acheter un billet"/.test(event));
  check('« Accéder au groupe » ne l\'a pas',
    !/label="Accéder au groupe"[\s\S]{0,200}fullWidth/.test(event));

  const tickets = code('src/app/(events)/[id]/tickets.tsx');
  check('le choix d\'un billet garde la sienne', tickets.includes('fullWidth'));
});

scenario('Les contrôles sans libellé ont aussi une cible de 44', (check) => {
  const card = code('src/components/events/EventCard.tsx');
  check('le signet d\'une carte d\'événement a un hitSlop', card.includes('hitSlop={{ top: 4, bottom: 4'));
  check('et un libellé d\'accessibilité', card.includes("accessibilityLabel={isSaved ? 'Retirer des favoris'"));

  const post = code('src/app/(post)/[id].tsx');
  check('la ligne du lieu associé aussi', post.includes('hitSlop={{ top: 12, bottom: 12'));
});

runAll();
