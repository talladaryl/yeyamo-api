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
  POST_ACTION_HORIZONTAL_SLOP,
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
  // MISE A JOUR H2 2.3 : les DEUX boutons d'activite passent par le composant
  // partage, donc aucun ne prend toute la largeur. Le libelle vient de
  // `feedActionLabel` et n'est plus ecrit en dur ici.
  // MISE A JOUR 3b (D3) : un seul libelle, rendu par la regle partagee.
  const compact = feed.match(/<PostActionButton[\s\S]{0,600}?label=\{activityAction\.label\}/g) ?? [];
  check('les deux boutons d\'activite sont compacts', compact.length === 2, `${compact.length} trouve(s)`);
  check('et il ne demande pas la pleine largeur',
    !/<PostActionButton[\s\S]{0,400}fullWidth[\s\S]{0,200}label="Accéder au groupe"/.test(feed)
      && !/label="Accéder au groupe"[\s\S]{0,300}fullWidth/.test(feed));
  check('la puce d\'un contenu lié passe par le même composant',
    /<PostActionButton[\s\S]{0,300}variant="overlay"/.test(feed));
  check('elle n\'est plus une pastille à rayon plein',
    !feed.includes('rounded-full bg-white/15'));
});

scenario('La pleine largeur reste à l\'action principale d\'une page de détail', (check) => {
  const event = require('./_i18n_phrase').sourceFr(code('src/app/(events)/[id].tsx').replace(/\bt\('/g, "translate('"));
  check('« Acheter un billet » garde sa pleine largeur',
    /label="Acheter un billet"[\s\S]{0,200}fullWidth|fullWidth[\s\S]{0,200}label="Acheter un billet"/.test(event));
  check('« Accéder au groupe » ne l\'a pas',
    !/label="Accéder au groupe"[\s\S]{0,200}fullWidth/.test(event));

  const tickets = code('src/app/(events)/[id]/tickets.tsx');
  check('le choix d\'un billet garde la sienne', tickets.includes('fullWidth'));
});

/**
 * T2-D 3.0 — sur Android, un debord qui sort du parent ne sert a rien.
 *
 * <p>`hitSlop` etend la zone tactile, mais un appui hors du cadre du PARENT
 * n'atteint pas l'enfant : la cible de 44 n'est reelle que si le conteneur
 * laisse au moins 4 points au-dessus et au-dessous du bouton. Chaque surface est
 * verifiee ici, une assertion par surface, avec la raison.</p>
 */
scenario('Chaque parent laisse la place que le debord exige (Android)', (check) => {
  check('le debord est vertical seulement',
    POST_ACTION_HORIZONTAL_SLOP === 0, String(POST_ACTION_HORIZONTAL_SLOP));
  const button = code('src/components/ui/PostActionButton.tsx');
  check('et la largeur est garantie sans debord',
    button.includes('minWidth: POST_ACTION_MIN_TOUCH_SIZE'));
  check('le hitSlop ne porte plus de gauche ni de droite',
    /hitSlop=\{\{ top: VERTICAL_SLOP, bottom: VERTICAL_SLOP \}\}/.test(button));

  // 1. Le fil : le bouton est le DERNIER enfant du panneau d'informations
  //    (`absolute left-4 right-20`). Sans marge, le debord du bas sortirait.
  const feed = code('src/components/feed/VerticalFeedItem.tsx');
  /*
   * MISE A JOUR H2 2.3 : il y a DEUX boutons d'activite dans le fil, et chacun
   * peut etre le dernier enfant du panneau -- « Acceder au groupe » pour une
   * sortie, « Voir l'evenement » pour un evenement. La regle de debord vaut donc
   * pour les deux. Le libelle n'est plus ecrit en dur : il vient de
   * `feedActionLabel`, qui tranche entre les deux cas.
   */
  const activityButtons = feed.match(/<PostActionButton\s+className="mt-1 mb-1"/g) ?? [];
  // MISE A JOUR 3b (D3) : les deux boutons lisent `activityAction.label`, la
  // regle unique. Ce qui compte reste la MARGE, pour les deux.
  check('fil : 4 points au-dessus et au-dessous des DEUX boutons d\'activite',
    activityButtons.length === 2 && /activityActionFor\(post\.reference_subtype,/.test(feed),
    `VerticalFeedItem.tsx — ${activityButtons.length} bouton(s) avec la marge`);
  // La puce d'un contenu lie a deja `mb-2 mt-2`, soit 8 points de chaque cote.
  check('fil : la puce d\'un contenu lié a déjà sa marge',
    /className="mb-2 mt-2"\s*\n?\s*variant="overlay"/.test(feed)
      || /variant="overlay"[\s\S]{0,120}className="mb-2 mt-2"/.test(feed)
      || /className="mb-2 mt-2"/.test(feed),
    'VerticalFeedItem.tsx');

  // 2. La page d'un evenement : le bouton du groupe est SEUL dans son conteneur.
  const event = require('./_i18n_phrase').sourceFr(code('src/app/(events)/[id].tsx').replace(/\bt\('/g, "translate('"));
  check('événement : le bouton du groupe porte `my-1`',
    /className="my-1"[\s\S]{0,200}label="Accéder au groupe"/.test(event),
    '(events)/[id].tsx');
  // « Voir le trajet » : `mb-4` dessous, et le conteneur `px-4` au-dessus.
  check('événement : « Voir le trajet » a 16 points dessous',
    /className="mb-4"[\s\S]{0,200}label="Voir le trajet"/.test(event),
    '(events)/[id].tsx');
  check('événement : le contenu est dans un conteneur à 16 points',
    event.includes('<View className="px-4">'), '(events)/[id].tsx');
  // « Acheter un billet » : dernier enfant d'une carte `p-4`.
  check('événement : « Acheter un billet » est dans une carte à 16 points',
    /rounded-2xl border p-4[\s\S]{0,2200}label="Acheter un billet"/.test(event),
    '(events)/[id].tsx');

  // 3. La page des billets : le bouton est dans un `mt-4`, lui-meme dans `p-4`.
  const tickets = code('src/app/(events)/[id]/tickets.tsx');
  check('billets : la carte réserve 16 points autour du bouton',
    /rounded-2xl border p-4/.test(tickets) && /className="mt-4"/.test(tickets),
    '(events)/[id]/tickets.tsx');
});

scenario('Les contrôles sans libellé ont aussi une cible de 44', (check) => {
  const card = require('./_i18n_phrase').sourceFr(code('src/components/events/EventCard.tsx'));
  check('le signet d\'une carte d\'événement a un hitSlop', card.includes('hitSlop={{ top: 4, bottom: 4'));
  check('et un libellé d\'accessibilité', card.includes("accessibilityLabel={isSaved ? 'Retirer des favoris'"));
  // Posé à 12 points des bords de son conteneur : les 4 du debord y tiennent.
  check('et son parent lui laisse 12 points de chaque côté',
    card.includes('absolute top-3 right-3'), 'EventCard.tsx');

  const post = code('src/app/(post)/[id].tsx');
  check('la ligne du lieu associé aussi', post.includes('hitSlop={{ top: 12, bottom: 12'));
  // `px-4 pb-3` : 16 points a gauche et a droite, 12 en dessous ; au-dessus, la
  // legende occupe le meme parent, donc le debord y reste.
  check('et son parent lui laisse 16 points de côté et 12 dessous',
    post.includes('<View className="px-4 pb-3">'), '(post)/[id].tsx');
});

runAll();
