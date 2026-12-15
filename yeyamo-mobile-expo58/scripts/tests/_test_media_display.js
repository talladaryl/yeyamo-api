/**
 * C6b M — l'affichage des médias.
 *
 * <p>Constat : le serveur répond bien (302 vers media.yeyamo.com, puis 200
 * image/jpeg, vérifié média par média) et pourtant les miniatures du profil et
 * du fil restaient grises, et l'image d'une story neuve ne s'affichait pas.</p>
 *
 * <p>Cause lue dans le code : chaque rendu mémorisait son échec dans un état
 * local (`CarouselImagePage.failed`, `PublicationGridItem.fallback`). Dans une
 * liste recyclée, l'instance survit et reçoit un AUTRE média : l'échec du
 * précédent restait affiché pour le suivant, sans jamais retenter.</p>
 *
 * <p>Tourne contre le VRAI `services/api/contracts.ts` et le VRAI
 * `components/media/MediaImage.tsx`.</p>
 *
 * Execution :  node scripts/tests/_test_media_display.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner } = require('./_test_bootstrap');

// Le JSX du composant : `_test_bootstrap` n'enregistre que `.ts`.
require('sucrase/register/tsx');

// `react-native` est ecrit en Flow : Node ne sait pas le lire. Ce harnais ne
// rend rien, il lit la logique du composant.
registerStub('react-native', { __esModule: true, View: () => null, Text: () => null });
registerStub('expo-image', { __esModule: true, Image: () => null });
registerStub('@/components/ui/Icon', { __esModule: true, Icon: () => null });

const contracts = require(PROJECT_ROOT + '/src/services/api/contracts.ts');
const { mediaPathOf } = require(PROJECT_ROOT + '/src/components/media/MediaImage.tsx');

const { scenario, runAll } = createRunner();

/** La base inerte posée par `_test_bootstrap` pour `@/config/env`. */
const BASE = 'http://127.0.0.1:65000';
const ID = '4f84f769-58d5-47a3-83c0-ac437276f6e4';

scenario('Les adresses des médias sont construites sur la base de l\'API', (check) => {
  check('le contenu pointe sur /api/v1/media/{id}/content',
    contracts.mediaContentUrl(ID) === `${BASE}/api/v1/media/${ID}/content`, contracts.mediaContentUrl(ID));
  check('la miniature pointe sur /api/v1/media/{id}/thumbnail',
    contracts.mediaThumbnailUrl(ID) === `${BASE}/api/v1/media/${ID}/thumbnail`, contracts.mediaThumbnailUrl(ID));
  check('aucune double insertion de /api/v1',
    (contracts.mediaContentUrl(ID).match(/\/api\/v1/g) || []).length === 1, contracts.mediaContentUrl(ID));
  check('l\'adresse est absolue', contracts.mediaContentUrl(ID).startsWith('http'));
});

scenario('Une adresse relative du serveur devient absolue, une absolue est gardée', (check) => {
  // `MediaResponse.from` rend « /api/v1/media/{id}/content », donc relatif.
  check('le chemin relatif prend la base',
    contracts.absoluteApiUrl(`/api/v1/media/${ID}/content`) === `${BASE}/api/v1/media/${ID}/content`,
    String(contracts.absoluteApiUrl(`/api/v1/media/${ID}/content`)));
  check('une adresse déjà absolue n\'est pas réécrite',
    contracts.absoluteApiUrl('https://media.yeyamo.com/thumbnails/2026/12/x.jpg')
      === 'https://media.yeyamo.com/thumbnails/2026/12/x.jpg');
  check('une valeur absente rend null, jamais une chaîne vide',
    contracts.absoluteApiUrl(null) === null && contracts.absoluteApiUrl(undefined) === null
      && contracts.absoluteApiUrl('') === null);
});

scenario('La trace ne porte que le CHEMIN : ni hôte, ni jeton, ni paramètre signé', (check) => {
  const signed = 'https://media.yeyamo.com/private/2026/12/piece.jpg'
    + '?X-Amz-Signature=abcdef0123456789&X-Amz-Credential=secret';
  const traced = mediaPathOf(signed);

  check('le chemin est conservé', traced === '/private/2026/12/piece.jpg', traced);
  check('aucun hôte', !traced.includes('media.yeyamo.com'), traced);
  check('aucune signature', !traced.includes('X-Amz-Signature') && !traced.includes('abcdef'), traced);
  check('aucun schéma', !traced.includes('https'), traced);
  check('une valeur absente rend une chaîne vide', mediaPathOf(null) === '' && mediaPathOf(undefined) === '');
});

scenario('L\'échec d\'un média n\'est jamais mémorisé au-delà de ce média', (check) => {
  const source = fs.readFileSync(path.join(PROJECT_ROOT, 'src/components/media/MediaImage.tsx'), 'utf8');

  // La garde qui remet la tentative à zéro dès que le média change : c'est elle
  // qui empêche un échec de survivre au recyclage d'une ligne de liste.
  check('l\'état est indexé sur le média', /const key = `\$\{mediaId\}\|/.test(source));
  check('la tentative repart quand la clé change', /if \(attempt\.key !== key\)/.test(source));
  check('la clé de recyclage d\'expo-image suit le média', /recyclingKey=\{key\}/.test(source));
  check('un repli est tenté avant de renoncer', /retryWithFallback/.test(source));
  check('l\'échec est tracé', /MEDIA_IMAGE_LOAD_ERROR/.test(source));
  check('la trace ne passe que le chemin', /path: mediaPathOf\(source\)/.test(source));
});

scenario('Les trois rendus de média passent par le composant partagé', (check) => {
  const files = {
    'components/profile/PublicationGrid.tsx': 'grille du profil',
    'components/media/MediaCarousel.tsx': 'carte du fil',
    'app/(story)/[id].tsx': 'visionneuse de story',
  };
  for (const [relative, label] of Object.entries(files)) {
    const source = fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
    check(`${label} : utilise MediaImage`, source.includes('<MediaImage'), relative);
    check(`${label} : plus d'état d'échec local`,
      !/useState\(false\);?\s*\n\s*if \(failed\)/.test(source) && !/setFallback\(/.test(source), relative);
  }
});

scenario('Aucun en-tête Authorization n\'est envoyé à un média', (check) => {
  const roots = ['src/components', 'src/app', 'src/features'];
  const offenders = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) { walk(full); continue; }
      if (!/\.tsx?$/.test(entry.name)) continue;
      const source = fs.readFileSync(full, 'utf8');
      // Un `source={{ uri, headers }}` enverrait le jeton jusqu'au seau R2,
      // qui le refuserait : expo-image et <Image> ne doivent porter aucun en-tête.
      for (const match of source.matchAll(/source=\{\{[^}]*\}\}/g)) {
        if (/headers/i.test(match[0])) offenders.push(`${full} :: ${match[0].slice(0, 80)}`);
      }
    }
  };
  roots.forEach((root) => walk(path.join(PROJECT_ROOT, root)));
  check('aucune image ne porte d\'en-tête', offenders.length === 0, offenders.join(' | '));
});

scenario('Les pièces d\'identité ne passent pas par le composant public', (check) => {
  const source = fs.readFileSync(
    path.join(PROJECT_ROOT, 'src/components/partner-dashboard/IdentityDocumentStep.tsx'), 'utf8');
  check('aucun MediaImage', !source.includes('MediaImage'));
  // L'aperçu est la photo LOCALE que la personne vient de prendre, jamais une
  // adresse du seau privé.
  check('l\'aperçu est une URI locale', source.includes('setPreview(photo.uri)'));
});

runAll();
