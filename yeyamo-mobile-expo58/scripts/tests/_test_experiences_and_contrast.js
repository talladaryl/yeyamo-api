/**
 * AP 2.7 — Les restes du lot 3b.4 : l'onglet « Expériences », l'alignement de la
 * colonne d'actions, et le contraste du menu « ⋯ ».
 *
 * Exécution :  node scripts/tests/_test_experiences_and_contrast.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AP 2.7 — expériences, alignement, contraste');

const { themeColors } = require(PROJECT_ROOT + '/src/constants/theme.ts');
const { calculateContrastRatio, CONTRAST_RATIOS } =
  require(PROJECT_ROOT + '/src/constants/accessibility.ts');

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
function code(relative) { return strip(read(relative)); }

/** Compose une couleur `rgba(r, g, b, a)` sur un fond opaque, et rend un hex. */
function over(rgba, background) {
  const parts = /rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+))?\s*\)/.exec(rgba);
  if (!parts) throw new Error(`couleur non reconnue : ${rgba}`);
  const alpha = parts[4] === undefined ? 1 : Number(parts[4]);
  const back = /^#?([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(background);
  const channel = (index) => Math.round(
    alpha * Number(parts[index]) + (1 - alpha) * parseInt(back[index], 16),
  );
  return `#${[1, 2, 3].map((index) => channel(index).toString(16).padStart(2, '0')).join('')}`;
}

// ---------------------------------------------------------------------------
// 2.7 a — ExperiencesTabListsActivityOffersTest
// ---------------------------------------------------------------------------

scenario('« Expériences » ne lit plus un index qui n’a jamais rien', (check) => {
  const screen = code('src/app/(explore)/experiences.tsx');
  check('plus aucune recherche de découverte', !/useDiscoverySearch/.test(screen));
  check('plus aucun type EXPERIENCE demandé au serveur', !/'EXPERIENCE'/.test(screen));
  check('les offres ACTIVITY alimentent l’écran', /usePublicOffers\('ACTIVITY'\)/.test(screen));
  check('et la carte mène à la page de l’offre', /router\.push\(`\/\(offers\)\/\$\{item\.id\}`\)/.test(screen));
  check('plus de renvoi vers la recherche', !/\/\(explore\)\/search\?type=EXPERIENCE/.test(screen));
  check('la démonstration garde ses expériences fictives', /mockExperiences/.test(screen));
});

scenario('Les deux écrans dessinent la MÊME carte d’offre', (check) => {
  const shared = read('src/components/offers/OfferCard.tsx');
  check('la carte est partagée', /export function OfferCard/.test(shared));
  ['src/app/(offers)/index.tsx', 'src/app/(explore)/experiences.tsx'].forEach((screen) => {
    check(`${screen} l’importe`, /import \{ OfferCard \} from '@\/components\/offers\/OfferCard'/.test(code(screen)));
  });
  check('et plus aucune copie locale',
    !/function OfferCard\(/.test(code('src/app/(offers)/index.tsx')));
  check('la carte distingue table et activité', /offer\.kind === 'TABLE'/.test(shared));
});

scenario('L’index de découverte ne porte toujours aucune expérience', (check) => {
  // Le defaut tenait a cela, et il faut que le constat reste verifiable.
  const consumer = fs.readFileSync(path.join(PROJECT_ROOT, '..',
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/messaging/DiscoveryEventConsumer.java'),
    'utf8');
  check('aucun document EXPERIENCE n’est écrit', !/EXPERIENCE/.test(consumer));
});

// ---------------------------------------------------------------------------
// 2.7 b — FeedActionColumnSitsOnTheTextTest
// ---------------------------------------------------------------------------

scenario('La colonne d’actions partage le bas du panneau de texte', (check) => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  const column = /className="absolute right-3 gap-4" style=\{\{ bottom: ([^}]+) \}\}/.exec(item);
  const panel = /className="absolute left-4 right-20" style=\{\{ bottom: ([^}]+) \}\}/.exec(item);
  check('les deux blocs sont trouvés', Boolean(column) && Boolean(panel));
  check(`la même expression de bas (${column && column[1].trim()})`,
    Boolean(column) && Boolean(panel) && column[1].trim() === panel[1].trim());
  check('et c’est bien la base partagée, pas un nombre',
    Boolean(column) && /bottomOverlayInset \+ PANEL_BOTTOM_OFFSET/.test(column[1]));
  check('plus aucun décalage de 18 points', !/bottomOverlayInset \+ 18/.test(item));
});

// ---------------------------------------------------------------------------
// 2.7 c — StoryMenuMeetsContrastTest
// ---------------------------------------------------------------------------

scenario('Le menu « ⋯ » d’une story atteint 4,5:1', (check) => {
  const dark = themeColors.dark;
  const row = dark.elevated;
  const pairs = [
    ['texte courant sur une rangée', dark.text, row],
    ['action destructrice sur une rangée', dark.danger, row],
    ['texte courant sur la feuille', dark.text, dark.surface],
    ['action destructrice sur la feuille', dark.danger, dark.surface],
  ];
  pairs.forEach(([label, front, back]) => {
    const ratio = calculateContrastRatio(front, back);
    check(`${label} : ${ratio.toFixed(2)}:1`, ratio >= CONTRAST_RATIOS.NORMAL_TEXT);
  });
  // Le rouge de la marque, lui, echouait : c'est la raison du changement.
  const brand = calculateContrastRatio(dark.primary, row);
  check(`le rouge de la marque échouait bien (${brand.toFixed(2)}:1)`,
    brand < CONTRAST_RATIOS.NORMAL_TEXT);
});

scenario('La pastille « ⋯ » reste lisible sur une story blanche', (check) => {
  const viewer = code('src/app/(story)/[id].tsx');
  check('la pastille prend le jeton d’overlay du thème sombre',
    (viewer.match(/backgroundColor: themeColors\.dark\.overlay/g) ?? []).length === 2);
  check('plus aucune classe bg-black/35', !/bg-black\/35/.test(viewer));
  check('et l’icône prend le jeton de texte', /color=\{themeColors\.dark\.text\}/.test(viewer));

  // Le pire cas : du BLANC sous la pastille.
  const composed = over(themeColors.dark.overlay, '#FFFFFF');
  const ratio = calculateContrastRatio(themeColors.dark.text, composed);
  check(`sur blanc, l’icône donne ${ratio.toFixed(2)}:1`, ratio >= CONTRAST_RATIOS.NORMAL_TEXT);
  // Et l'ancienne valeur, pour mémoire : 35 % de noir sur blanc.
  const before = calculateContrastRatio('#FFFFFF', over('rgba(0, 0, 0, 0.35)', '#FFFFFF'));
  check(`l’ancienne pastille échouait (${before.toFixed(2)}:1)`,
    before < CONTRAST_RATIOS.NORMAL_TEXT);
});

scenario('Plus aucun rouge destructeur écrit à la main', (check) => {
  const sheets = [
    'src/components/story/StoryActionsSheet.tsx',
    'src/components/feed/PostActionsSheet.tsx',
    'src/components/feed/ConfirmDeleteSheet.tsx',
    'src/components/post/OwnPostActionsSheet.tsx',
    'src/components/chat/MessageActionsSheet.tsx',
    'src/components/chat/GroupMemberActionsSheet.tsx',
  ];
  sheets.forEach((sheet) => {
    const source = code(sheet);
    check(`${sheet} n’écrit plus de rouge`, !/#EF4444|#B91C1C|#F87171/.test(source));
    check(`${sheet} passe par un jeton`, /colors\.danger|SHEET\.danger/.test(source));
  });
});

scenario('La feuille des stories ne garde aucune couleur en dur', (check) => {
  const sheet = code('src/components/story/StoryActionsSheet.tsx');
  check('plus de fond #191919', !/#191919/.test(sheet));
  check('plus de rangée bg-white/[0.07]', !/bg-white\/\[0\.07\]/.test(sheet));
  check('plus de texte text-white', !/text-white/.test(sheet));
  check('plus de voile bg-black/45', !/bg-black\/45/.test(sheet));
  check('les couleurs viennent d’un seul objet', /const SHEET = \{/.test(sheet));
  check('bâti sur les jetons du thème sombre',
    (sheet.match(/themeColors\.dark\./g) ?? []).length >= 5);
  check('aucun dégradé, aucun emoji', !/LinearGradient|Gradient/.test(sheet));
  check('le rayon reste au moins 12', /rounded-t-\[28px\]/.test(sheet) && /rounded-xl/.test(sheet));
});

runAll();
