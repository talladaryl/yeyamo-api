/**
 * T1.1 — le sélecteur de langue est entièrement visible sur les cinq écrans
 * d'avant connexion.
 *
 * <p><strong>Ce qui n'allait pas, sur la capture iPhone.</strong> Le sélecteur
 * vivait DANS la bande rouge de l'écran de connexion, et la carte blanche
 * remontait de 36 points par-dessus (`-mt-9`) : elle le recouvrait presque
 * entièrement. Le texte d'accueil de la bande, posé dans une rangée
 * `justify-between` sans aucune contrainte de largeur, était en plus rogné
 * horizontalement en « Wel… ». Deux défauts distincts, l'un vertical et l'autre
 * horizontal.</p>
 *
 * <p><strong>Ce qui le rendait possible.</strong> La hauteur de la bande venait
 * de `className="h-48"` sur un `LinearGradient`. NativeWind 4 n'applique
 * `className` à un composant tiers que si `cssInterop` l'a enregistré, et aucun
 * ne l'est dans ce dépôt : la bande n'avait donc probablement pas la hauteur
 * qu'on croyait. Le gabarit ne dépend plus de cette question — la hauteur est
 * posée en `style`, calculée depuis la hauteur MESURÉE de l'en-tête.</p>
 *
 * Exécution :  node scripts/tests/_test_auth_language_switch_visible.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AuthLanguageSwitchVisibleTest');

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

const LAYOUT = 'src/components/auth/AuthScreenLayout.tsx';

const ECRANS = [
  ['src/app/(auth)/login.tsx', 'la connexion'],
  ['src/app/(auth)/register.tsx', 'l’inscription explorateur'],
  ['src/app/(auth)/register-partner.tsx', 'l’inscription partenaire'],
  ['src/app/(auth)/forgot-password.tsx', 'le mot de passe oublié'],
  ['src/app/(auth)/verify-code.tsx', 'la saisie du code'],
];

scenario('Les cinq écrans passent par le MÊME gabarit', (check) => {
  for (const [relative, quoi] of ECRANS) {
    const source = code(relative);
    check(`${quoi} — emploie AuthScreenLayout`,
      source.includes("from '@/components/auth/AuthScreenLayout'") && /<AuthScreenLayout/.test(source),
      relative);
    /*
     * Et plus aucun réglage à la main : un écran qui garderait son propre
     * SafeScreen plus son ScrollView rouvrirait la porte aux cinq réglages
     * divergents que le gabarit existe pour fermer.
     */
    check(`${quoi} — ne remonte plus sa propre carte`,
      !/-mt-9|marginTop: -3[0-9]/.test(source), relative);
  }
});

scenario('Le sélecteur est rendu dans l’en-tête, hors de la carte', (check) => {
  const layout = code(LAYOUT);
  check('le gabarit rend le sélecteur lui-même', /<LanguageSelector/.test(layout));
  /*
   * L'ordre de rendu ne suffit pas : sur Android, un frère déclaré plus tard
   * peut passer devant. Il faut les deux propriétés.
   */
  check('zIndex le garde au-dessus', /zIndex: 20/.test(layout));
  check('et elevation fait de même sur Android', /elevation: 20/.test(layout));
  check('aucun écran ne rend le sélecteur directement',
    ECRANS.every(([relative]) => !/<LanguageSelector/.test(code(relative))));
});

scenario('La marge haute de la carte est CALCULÉE, jamais figée', (check) => {
  const layout = code(LAYOUT);
  check('la hauteur de l’en-tête est mesurée', /onLayout=\{measureHeader\}/.test(layout));
  check('la bannière en découle', /const bannerHeight = headerHeight \+ GAP_UNDER_HEADER \+ overlap/.test(layout));
  check('l’écart sous l’en-tête vaut au moins 12', /GAP_UNDER_HEADER = 12/.test(layout));
  // Sans ce garde, chaque mesure relancerait un rendu, qui relancerait une mesure.
  check('la mesure ne boucle pas',
    /Math\.abs\(measured - headerHeight\) > 1/.test(layout));
  check('et une hauteur plancher protège le premier rendu',
    /useState\(56\)/.test(layout));
});

scenario('Plus aucun espacement bas fixe de grande taille', (check) => {
  const layout = code(LAYOUT);
  check('l’espacement bas suit la zone sûre',
    /paddingBottom: insets\.bottom \+ BOTTOM_SPACING/.test(layout));
  check('et il vaut 24, pas davantage', /BOTTOM_SPACING = 24/.test(layout));
  for (const [relative, quoi] of ECRANS) {
    const source = code(relative);
    /*
     * `pb-8` et au-delà, c'est le grand vide sous « Pas encore de compte ? ».
     * La carte s'arrête désormais à son contenu.
     */
    check(`${quoi} — aucun pb-8 ou plus grand`,
      !/\bpb-(8|10|12|16|20|24|32|36)\b/.test(source), relative);
  }
});

scenario('Aucun LinearGradient dans (auth) ni components/auth', (check) => {
  /*
   * La règle du design plat. Il y en avait un : la bande à trois arrêts rouges
   * de l'écran de connexion. Il est remplacé par une couleur unie prise dans
   * les jetons, pas conservé en fond absolu.
   */
  const fautifs = [];
  const walk = (dir) => fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true })
    .forEach((entry) => {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) return walk(relative);
      if (!/\.tsx?$/.test(entry.name)) return;
      /*
       * `code()` et non `read()` : ce fichier-ci explique dans ses propres
       * commentaires POURQUOI le dégradé a été retiré, et le gabarit fait de
       * même. Lire la source brute ferait échouer la règle sur la prose qui la
       * justifie -- le piège classique de ce dossier.
       */
      if (/LinearGradient|expo-linear-gradient/.test(code(relative))) fautifs.push(relative);
    });
  walk('src/app/(auth)');
  walk('src/components/auth');
  check('aucun dégradé', fautifs.length === 0, fautifs.join(', '));
  check('la bannière est une couleur unie du thème',
    /backgroundColor: rounded \? colors\.primary/.test(code(LAYOUT)));
});

scenario('Les textes anglais rétrécissent au lieu de déborder', (check) => {
  /*
   * « Continue with Google » et « Create a partner account » sont plus longs que
   * leurs équivalents français : sur un iPhone SE, ils doivent rétrécir plutôt
   * que pousser le sélecteur hors de l'écran.
   */
  const social = code('src/components/auth/SocialButton.tsx');
  check('le bouton social tient sur une ligne',
    /numberOfLines=\{1\}/.test(social) && /shrink/.test(social));
  const partner = code('src/app/(auth)/register-partner.tsx');
  check('le titre partenaire rétrécit',
    /numberOfLines=\{1\}/.test(partner) && /shrink/.test(partner));
  const layout = code(LAYOUT);
  check('et la zone de gauche de l’en-tête est bornée',
    /flex-1 shrink/.test(layout));
});

scenario('Le défilement et la zone sûre restent assurés', (check) => {
  const layout = code(LAYOUT);
  check('le contenu défile', /<ScrollView/.test(layout));
  check('le clavier ne masque rien', /KeyboardAvoidingView/.test(layout));
  check('les touches restent prises pendant la saisie',
    /keyboardShouldPersistTaps="handled"/.test(layout));
  check('la zone sûre est respectée', /<SafeScreen>/.test(layout));
  check('et la fenêtre modale vit hors du défilement', /\{overlay\}/.test(layout));
});

runAll();
