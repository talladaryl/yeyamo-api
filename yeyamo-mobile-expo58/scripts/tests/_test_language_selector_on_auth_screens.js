/**
 * T1 — le sélecteur FR | EN vit sur les cinq écrans d'avant connexion, et nulle
 * part ailleurs.
 *
 * <p><strong>Ce qui existait.</strong> Rien. La langue ne se changeait que dans
 * Profil &gt; Paramètres &gt; Langue, donc uniquement UNE FOIS CONNECTÉ : un
 * anglophone arrivant sur l'application lisait un écran de connexion en
 * français, sans aucun moyen d'en sortir.</p>
 *
 * <p>Le second volet compte autant que le premier : le sélecteur ne doit PAS
 * apparaître sur les écrans connectés, où la langue se règle dans les
 * Paramètres. Un contrôle présent à deux endroits concurrents est une invitation
 * à la divergence.</p>
 *
 * Exécution :  node scripts/tests/_test_language_selector_on_auth_screens.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('LanguageSelectorOnAuthScreensTest');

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

const COMPONENT = 'src/components/language/LanguageSelector.tsx';

/** Les cinq écrans d'avant connexion nommés par la consigne. */
const AVANT_CONNEXION = [
  ['src/app/(auth)/login.tsx', 'la connexion'],
  ['src/app/(auth)/register.tsx', 'l’inscription explorateur'],
  ['src/app/(auth)/register-partner.tsx', 'l’inscription partenaire'],
  ['src/app/(auth)/forgot-password.tsx', 'le mot de passe oublié'],
  ['src/app/(auth)/verify-code.tsx', 'la saisie du code'],
];

/** Des écrans CONNECTÉS, où il n'a rien à faire. */
const CONNECTES = [
  ['src/app/(tabs)/profile.tsx', 'son propre profil'],
  ['src/app/(profile)/settings.tsx', 'les paramètres'],
  ['src/app/(profile)/language.tsx', 'l’écran Langue lui-même'],
  ['src/components/partner-dashboard/PartnerProfileDashboard.tsx', 'le tableau de bord partenaire'],
];

scenario('Le sélecteur est présent sur les CINQ écrans d’avant connexion', (check) => {
  for (const [relative, quoi] of AVANT_CONNEXION) {
    const source = code(relative);
    check(`${quoi} — importe le sélecteur`,
      source.includes("from '@/components/language/LanguageSelector'"), relative);
    check(`${quoi} — le rend`, /<LanguageSelector/.test(source), relative);
  }
});

scenario('Il est ABSENT des écrans connectés', (check) => {
  for (const [relative, quoi] of CONNECTES) {
    const source = code(relative);
    check(`${quoi} — aucun sélecteur`, !/<LanguageSelector/.test(source), relative);
  }
});

scenario('Le choix d’avant connexion porte l’origine « auth-screen »', (check) => {
  const source = code(COMPONENT);
  /*
   * C'est cette origine, et elle seule, qui fait gagner le choix sur la langue
   * du profil à la connexion suivante. S'il enregistrait `settings`, la règle 3
   * deviendrait inapplicable.
   */
  check('setLanguage reçoit « auth-screen »', /setLanguage\(code, 'auth-screen'\)/.test(source));
  check('et jamais « settings »', !/'settings'/.test(source));
});

scenario('Accessibilité : un groupe de boutons radio, lisible et atteignable', (check) => {
  const source = code(COMPONENT);
  check('le groupe est un radiogroup', source.includes('accessibilityRole="radiogroup"'));
  check('chaque segment est un radio', source.includes('accessibilityRole="radio"'));
  check('l’état coché est annoncé', source.includes('accessibilityState={{ checked }}'));
  check('le libellé dit la langue', source.includes("fr: 'Langue : français'")
    && source.includes("en: 'Language: English'"));
  check('la zone touchable fait au moins 44 points',
    /minHeight: 44/.test(source) && /minWidth: 44/.test(source));
  check('et un hitSlop élargit encore la cible', /hitSlop=/.test(source));
});

scenario('Design : plat, rayon suffisant, couleurs du thème', (check) => {
  const source = code(COMPONENT);
  check('aucun dégradé', !/LinearGradient|gradient/i.test(source));
  check('aucune couleur écrite en dur', !/#[0-9A-Fa-f]{6}/.test(source));
  check('la langue active prend la couleur primaire', source.includes('colors.primary'));
  check('et son texte le jeton onPrimary', source.includes('colors.onPrimary'));
  check('le rayon est d’au moins 12', /rounded-xl/.test(source) && !/rounded-(none|sm|md)\b/.test(source));
});

scenario('L’icône passe par le composant partagé', (check) => {
  const source = code(COMPONENT);
  check('Icon, et non une bibliothèque directe',
    source.includes("from '@/components/ui/Icon'") && !/lucide-react-native|@expo\/vector-icons/.test(source));
  check('aucune dépendance Lucide n’a été ajoutée',
    !/lucide/i.test(read('package.json')));
});

runAll();
