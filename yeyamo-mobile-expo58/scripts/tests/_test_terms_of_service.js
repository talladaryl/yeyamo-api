/**
 * AP 4.1 — les conditions d'utilisation existent vraiment.
 *
 * <p><strong>Ce qu'il y avait.</strong> `settings.tsx:84` faisait
 * `Alert.alert('CGU', "Conditions d'utilisation")` — une pop-up qui répète son
 * propre titre, sans une ligne de contenu. L'entrée existait donc, et menait à
 * rien. Un examinateur du Play Store qui tape dessus voit exactement ça, et
 * Google exige des conditions accessibles.</p>
 *
 * <p><strong>Ce que ce harnais verrouille.</strong> Que l'entrée mène à un écran,
 * que l'écran rende la structure du fichier de contenu, et surtout qu'une section
 * vide ne soit JAMAIS présentée comme une section lue — c'est la seule chose qui
 * rende acceptable de livrer avec un texte encore à écrire.</p>
 *
 * Exécution :  node scripts/tests/_test_terms_of_service.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AP 4.1 — conditions d\'utilisation');

const terms = require(PROJECT_ROOT + '/src/content/terms-of-service.ts');
const legal = require(PROJECT_ROOT + '/src/config/legal-links.ts');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}

scenario('L\'entrée de Paramètres mène à un écran, plus à une pop-up', (check) => {
  const settings = read('app/(profile)/settings.tsx');
  check('plus aucune alerte « CGU »', !/Alert\.alert\('CGU'/.test(settings));
  check('l\'entrée pousse la route', /router\.push\('\/\(profile\)\/terms'\)/.test(settings));
  /*
   * T2 : la façade `i18n.t` a cédé la place au crochet `useT()`. Ce que cette
   * règle garantit n'est pas le NOM de la fonction, c'est que le libellé vient
   * du dictionnaire et non d'une chaîne en dur. Elle est RENFORCEE : elle exige
   * en plus que l'écran emploie le crochet, donc qu'il suive un changement de
   * langue sur-le-champ -- ce que `i18n.t`, simple fonction, ne faisait pas.
   */
  check('le libellé vient de l\'i18n', /label=\{t\('settings\.terms'\)\}/.test(settings));
  check('et il passe par le crochet, pas par la façade',
    /const t = useT\(\);/.test(settings) && !/i18n\.t\(/.test(settings));
  check('l\'écran existe', fs.existsSync(path.join(PROJECT_ROOT, 'src/app/(profile)/terms.tsx')));

  // Et le libellé est bien défini dans les deux langues.
  const fr = JSON.parse(read('i18n/locales/fr.json'));
  const en = JSON.parse(read('i18n/locales/en.json'));
  check('le libellé français existe', typeof fr.settings.terms === 'string' && fr.settings.terms.length > 0);
  check('le libellé anglais aussi', typeof en.settings.terms === 'string' && en.settings.terms.length > 0);
});

scenario('Le fichier de contenu porte une structure, pas du texte inventé', (check) => {
  check('il y a des sections', Array.isArray(terms.TERMS_SECTIONS) && terms.TERMS_SECTIONS.length >= 10);
  check('chaque section a un identifiant et un titre',
    terms.TERMS_SECTIONS.every((s) => typeof s.id === 'string' && s.id.length > 0
      && typeof s.title === 'string' && s.title.length > 0));
  check('les identifiants sont uniques',
    new Set(terms.TERMS_SECTIONS.map((s) => s.id)).size === terms.TERMS_SECTIONS.length);
  check('chaque section a un champ de corps',
    terms.TERMS_SECTIONS.every((s) => typeof s.body === 'string'));

  // Les sujets qu'un contrat de service doit couvrir pour cette application.
  const ids = terms.TERMS_SECTIONS.map((s) => s.id);
  for (const expected of ['object', 'account', 'conduct', 'content', 'bookings', 'partners',
    'suspension', 'liability', 'changes', 'law', 'contact']) {
    check(`la section « ${expected} » est prévue`, ids.includes(expected));
  }
});

scenario('Une section vide n\'est jamais présentée comme une section lue', (check) => {
  const screen = read('app/(profile)/terms.tsx');
  check('un corps vide affiche un texte d\'attente',
    /Cette section est en cours de publication\./.test(screen));
  check('la condition porte sur le corps dépouillé',
    /section\.body\.trim\(\) !== ''/.test(screen));
  check('un encart prévient tant que rien n\'est publié',
    /termsAreUnpublished\(\)/.test(screen) && /en cours de publication/.test(screen));
  check('la date ne s\'affiche pas si elle est vide',
    /TERMS_LAST_UPDATED\.trim\(\) !== ''/.test(screen));

  // Les deux aides du fichier de contenu disent la vérité sur l'état actuel.
  check('termsAreUnpublished reflète l\'état du fichier',
    terms.termsAreUnpublished() === terms.TERMS_SECTIONS.every((s) => s.body.trim() === ''));
  check('unpublishedSectionIds liste exactement les sections vides',
    terms.unpublishedSectionIds().join(',')
      === terms.TERMS_SECTIONS.filter((s) => s.body.trim() === '').map((s) => s.id).join(','));
});

scenario('L\'écran suit le modèle de la politique de confidentialité', (check) => {
  const screen = read('app/(profile)/terms.tsx');
  const privacy = read('app/(profile)/privacy-policy.tsx');
  for (const shared of ['SupportPageLayout', 'useThemeStore', 'Linking.openURL']) {
    check(`même ${shared} que la politique de confidentialité`,
      screen.includes(shared) && privacy.includes(shared));
  }
  check('aucune couleur en dur', !/#[0-9a-fA-F]{6}/.test(screen));
  check('la zone tactile du lien fait au moins 48 points', /min-h-12/.test(screen));
  check('le lien est annoncé comme un lien', /accessibilityRole="link"/.test(screen));
});

scenario('L\'adresse publique est déclarée une seule fois', (check) => {
  check('TERMS_URL existe', typeof legal.TERMS_URL === 'string');
  check('elle est sur le site public, pas sur l\'API',
    legal.TERMS_URL.startsWith('https://yeyamo.com/'));
  check('elle est en HTTPS', legal.TERMS_URL.startsWith('https://'));

  const screen = read('app/(profile)/terms.tsx');
  check('l\'écran l\'importe au lieu de la réécrire',
    /TERMS_URL/.test(screen) && !/https:\/\/yeyamo\.com/.test(screen));

  // Les trois adresses exigées par Google Play vivent au même endroit.
  check('la politique de confidentialité aussi', typeof legal.PRIVACY_POLICY_URL === 'string');
  check('la suppression de compte aussi', typeof legal.ACCOUNT_DELETION_URL === 'string');
});

scenario('Aucun texte juridique n\'a été inventé', (check) => {
  // Le point de la consigne : les titres sont posés, les corps attendent Daryl.
  // Si ce test devient faux, c'est que quelqu'un a rempli les corps — auquel cas
  // il faut relire ce qui a été écrit, pas supprimer le test.
  const bodies = terms.TERMS_SECTIONS.map((s) => s.body.trim()).filter((b) => b !== '');
  check('les corps sont vides, à remplir par Daryl', bodies.length === 0,
    `${bodies.length} section(s) remplie(s)`);
  check('la date de version attend aussi', terms.TERMS_LAST_UPDATED.trim() === '');
});

runAll();
