/**
 * T2-D 1.1 et 1.3 — Le badge, sa forme, et sa place.
 *
 * <p><strong>État avant.</strong> `CertifiedBadge` était appelé directement par
 * douze écrans, chacun plaçant le badge à la main et choisissant sa taille : six
 * valeurs différentes (11, 13, 14, 15, 17, 18), et sur l'écran de son propre
 * profil — `(tabs)/profile.tsx:222` — un badge placé AVANT le nom, ce que son
 * commentaire assumait. La forme était un cercle lisse de `taille × 1.35`, soit
 * 23 px à 17 : d'où « trop grand ». Et « @explorateur » s'affichait collé à
 * l'étiquette « Partenaire », deux affirmations contradictoires côte à côte.</p>
 *
 * Exécution :  node scripts/tests/_test_certified_badge_placement.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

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

/** L'inventaire complet des surfaces où un badge de certification s'affiche. */
const SURFACES = [
  'src/app/(post)/[id].tsx',
  'src/app/(profile)/menu.tsx',
  'src/app/(profile)/[username].tsx',
  'src/app/(story)/[id].tsx',
  'src/app/(tabs)/profile.tsx',
  'src/components/comments/CommentItem.tsx',
  'src/components/feed/VerticalFeedItem.tsx',
  'src/components/profile/NotificationItem.tsx',
  'src/components/profile/PersonRow.tsx',
  'src/components/social/UserListItem.tsx',
  'src/components/social/UserSearchCard.tsx',
  'src/components/story/StoryViewersSheet.tsx',
];

scenario('Le badge est un sceau festonné plat, pas un disque', (check) => {
  const badge = read('src/components/ui/CertifiedBadge.tsx');
  check('dessiné en SVG', /from 'react-native-svg'/.test(badge));
  check('plus aucun disque lisse', !/borderRadius: diameter \/ 2/.test(badge));
  check('douze lobes', /const lobes = 12;/.test(badge));
  check('un rayon qui alterne, donc des festons', /index % 2 === 0 \? outer : inner/.test(badge));
  check('bleu plat #2563EB', /const CERTIFIED_BLUE = '#2563EB';/.test(badge));
  check('coche blanche', /stroke="#FFFFFF"/.test(badge));
  check('aucun dégradé', !/Gradient/i.test(badge));
  check('aucune ombre', !/shadow/i.test(badge));
  check('le libellé d\'accessibilité exact', /accessibilityLabel="Compte partenaire certifié"/.test(badge));
});

scenario('Trois tailles nommées, et plus six valeurs libres', (check) => {
  const badge = read('src/components/ui/CertifiedBadge.tsx');
  check('14, 16, 18', /CERTIFIED_BADGE_SIZES = \{ sm: 14, md: 16, lg: 18 \}/.test(badge));
  check('une valeur libre est ramenée à la plus proche', /nearestNamedSize/.test(badge));

  // Plus aucune surface ne passe un nombre.
  SURFACES.forEach((file) => {
    const source = code(file);
    check(`${path.basename(file)} : aucune taille numérique`,
      !/CertifiedBadge size=\{\d+\}/.test(source));
  });
});

scenario('Le badge suit toujours le nom', (check) => {
  // Le composant unique garantit l'ordre : nom, puis badges.
  // Sur le corps JSX seulement : les imports citent les deux badges avant le nom.
  const component = code('src/components/ui/NameWithBadge.tsx');
  const jsx = component.slice(component.indexOf('return ('));
  const nameIndex = jsx.indexOf('{name}');
  const verifiedIndex = jsx.indexOf('<VerifiedBadge');
  const certifiedIndex = jsx.indexOf('<CertifiedBadge');
  check('le nom vient en premier', nameIndex > 0 && nameIndex < verifiedIndex);
  check('puis le badge vérifié', verifiedIndex < certifiedIndex);
  check('puis le badge certifié', certifiedIndex > 0);

  // Et plus aucun écran ne place un badge avant son nom.
  SURFACES.forEach((file) => {
    const source = code(file);
    check(`${path.basename(file)} : aucun badge avant le nom`,
      !/<CertifiedBadge[^>]*\/>\s*<Text[^>]*>\{[a-zA-Z.?]*display_name\}/.test(source));
  });

  const own = code('src/app/(tabs)/profile.tsx');
  check('l\'écran de son propre profil passe par le composant unique',
    /<NameWithBadge\s+name=\{data\.display_name\}/.test(own));
  check('et n\'appelle plus le badge directement', !/<CertifiedBadge/.test(own));
});

scenario('« @explorateur » n\'est plus collé à « Partenaire »', (check) => {
  // L'étiquette ne doit plus partager la rangée du pseudo : si elle le suit, ce
  // doit être dans un bloc qui ouvre une NOUVELLE rangée (`flex-row`), donc avec
  // un retour à la ligne visuel.
  ['src/app/(tabs)/profile.tsx', 'src/app/(profile)/menu.tsx'].forEach((file) => {
    const source = code(file).replace(/\n\s*/g, '');
    const after = source.slice(source.indexOf('.username}</Text>'));
    const tag = after.indexOf('<PartnerRoleTag');
    check(`${path.basename(file)} : l'étiquette ouvre sa propre rangée`,
      tag < 0 || /<View className="mt-\d[^"]*flex-row[^"]*">\s*$/.test(after.slice(0, tag)));
  });

  const own = code('src/app/(tabs)/profile.tsx');
  check('l\'étiquette est dans son propre bloc', /\{data\.certified \? \(\s*<View className="mt-2 flex-row items-center">\s*<PartnerRoleTag \/>/.test(own));

  const publicProfile = code('src/app/(profile)/[username].tsx');
  check('le profil public l\'affiche aussi sous le nom',
    /\{profile\.certified \? <View className="mt-2 flex-row items-center"><PartnerRoleTag \/><\/View> : null\}/.test(publicProfile));
});

runAll();
