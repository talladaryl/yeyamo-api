/*
 * Compte les chaines FRANCAISES ecrites en dur dans l'interface.
 *
 * Ce qui est compte : un litteral de chaine (guillemets simples, doubles, ou
 * accolades JSX) qui contient soit une lettre accentuee francaise, soit un mot
 * outil francais isole. Les commentaires sont retires avant le comptage, ainsi
 * que les imports, sans quoi un commentaire en francais serait compte comme une
 * chaine d'interface.
 *
 * <p>Ce n'est pas un test : c'est une MESURE, rejouee a la fin de chaque phase
 * du lot T pour montrer ce qui reste. Le garde, lui, est
 * `_test_no_hardcoded_ui_strings.js`, qui arrive en T2.</p>
 *
 * <p>La detection est une heuristique assumee : une lettre accentuee francaise,
 * ou un mot outil francais isole. Elle compte donc quelques faux positifs (un
 * nom propre accentue) et manque quelques faux negatifs (« Save » ecrit en
 * dur). Ce qu'on en attend est une TENDANCE comparable d'une phase a l'autre,
 * pas un chiffre exact.</p>
 *
 * Usage :  node scripts/tools/count-fr-strings.js [--liste] [dossier...]
 *
 * <p>T2b : l'option --liste imprime CE QUI RESTE, fichier:ligne et texte, et
 * plus seulement le nombre. Un nombre dit ou en est la phase ; la liste dit
 * quoi faire ensuite. Sans elle, il fallait relire les fichiers a la main.</p>
 */
'use strict';
const fs = require('fs');
const path = require('path');

const ARGS = process.argv.slice(2);
const LISTE = ARGS.includes('--liste');
const CIBLES = ARGS.filter((a) => a !== '--liste');
const ROOTS = CIBLES.length ? CIBLES : ['src/app', 'src/components'];
const DIACRITICS = /[\u00e0\u00e2\u00e4\u00e7\u00e8\u00e9\u00ea\u00eb\u00ee\u00ef\u00f4\u00f6\u00f9\u00fb\u00fc\u0153\u00c0\u00c2\u00c7\u00c8\u00c9\u00ca\u00cb\u00ce\u00cf\u00d4\u00d9\u0152]/;
/*
 * T1.1 : la liste s'etend aux mots FREQUENTS des messages d'interface, et plus
 * seulement aux mots outils. « Adresse e-mail invalide. » ne portait ni accent
 * ni mot outil : le compteur ne la voyait pas.
 */
const MOTS = /\b(le|la|les|un|une|des|du|de|votre|vos|notre|nos|vous|votre|pour|avec|sans|aucun|aucune|et|ou|est|sont|cette|ce|ces|dans|sur|par|plus|tout|tous|toute|toutes|son|sa|ses|leur|leurs|qui|que|quoi|oui|non|chez|vers|depuis|jusqu|adresse|invalide|professionnel|professionnelle|minimum|maximum|saisi|saisie|obligatoire|requis|requise|caracteres|modifier|supprimer|ajouter|enregistrer|annuler|continuer|envoyer|fermer|ouvrir|choisir|selectionner|chargement|erreur|reussi|echec)\b/i;

function walk(dir) {
  if (!fs.existsSync(dir)) return [];
  // Un FICHIER passe aussi : « ... count-fr-strings.js src/app/(profile)/language.tsx ».
  if (!fs.statSync(dir).isDirectory()) {
    return /\.(tsx|ts)$/.test(dir) && !/\.(test|spec)\./.test(dir) ? [dir] : [];
  }
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) return walk(full);
    return /\.(tsx|ts)$/.test(e.name) && !/\.(test|spec)\./.test(e.name) ? [full] : [];
  });
}

/*
 * Les EXCEPTIONS, justifiees ligne par ligne.
 *
 * <p>Une ligne qui porte `i18n-exempt:` suivi de sa raison n'est pas comptee.
 * C'est le seul moyen de distinguer un nom propre d'un texte d'interface : le
 * compteur ne sait pas que « Yaounde » est une ville et « Sauvegarder » un
 * bouton. La raison est ecrite A COTE du code, pas dans une liste lointaine qui
 * se perime.</p>
 */
const EXEMPT = /i18n-exempt\s*:/;

let exemptions = 0;

function strip(source) {
  /*
   * L'ORDRE compte. Le marqueur est cherche AVANT que les commentaires de bloc
   * soient retires : ecrit dans un commentaire JSX (`{/* ... *\/}`), il etait
   * sinon detruit avant d'etre vu, et la ligne restait comptee. C'est le defaut
   * que `step1.tsx` a revele.
   */
  return source
    .split('\n')
    .map((line) => {
      if (EXEMPT.test(line)) { exemptions += 1; return ''; }
      return line;
    })
    .join('\n')
    .replace(/\/\*[\s\S]*?\*\//g, (bloc) => bloc.replace(/[^\n]/g, ''))
    .split('\n')
    .map((line) => (/^\s*(\/\/|\*|import\s|export\s+\*|from\s)/.test(line) ? '' : line))
    .join('\n');
}

/*
 * T1.1. Les litteraux de GABARIT (accents graves) sont desormais analyses.
 *
 * <p>C'etait un angle mort : tout message construit par interpolation
 * echappait au compteur, et c'est la forme la plus frequente des messages
 * d'erreur. Le motif capture le texte entre les accents graves, interpolations
 * comprises -- celles-ci ne contiennent pas de lettre accentuee, donc elles ne
 * declenchent pas de faux positif a elles seules.</p>
 */
const LITTERAL = /'([^'\\\n]{3,})'|"([^"\\\n]{3,})"|`([^`\\]{3,}?)`|>\s*([^<>{}\n]{3,}?)\s*</g;

function compte(file) {
  const code = strip(fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n'));
  const trouves = [];
  let n = 0;
  let m;
  while ((m = LITTERAL.exec(code)) !== null) {
    const texte = m[1] || m[2] || m[3] || m[4];
    if (!texte) continue;
    if (/^[a-z0-9@/_.#-]+$/i.test(texte)) continue;            // chemin, cle, classe
    if (/^[\s\p{P}\p{S}]+$/u.test(texte)) continue;            // ponctuation seule
    // Un document HTML n'est pas du texte d'interface : il n'affiche rien.
    if (/<!doctype|<html\b|<style>|<meta\b/i.test(texte)) continue;
    if (DIACRITICS.test(texte) || MOTS.test(texte)) {
      n += 1;
      // La ligne se deduit du decalage : le code depouille garde ses sauts de ligne.
      if (LISTE) trouves.push([code.slice(0, m.index).split('\n').length, texte.trim()]);
    }
  }
  return LISTE ? { n, trouves } : { n, trouves: [] };
}

const parDossier = new Map();
let total = 0;
for (const root of ROOTS) {
  for (const file of walk(root)) {
    const rel = file.split(path.sep).join('/');
    const parts = rel.split('/');
    const dossier = parts.slice(0, 3).join('/');
    const { n, trouves } = compte(file);
    if (n === 0) continue;
    if (LISTE) trouves.forEach(([ligne, texte]) => console.log(`${rel}:${ligne}  ${texte}`));
    parDossier.set(dossier, (parDossier.get(dossier) || 0) + n);
    total += n;
  }
}
[...parDossier.entries()].sort((a, b) => b[1] - a[1])
  .forEach(([d, n]) => console.log(String(n).padStart(5), d));
console.log(String(total).padStart(5), 'TOTAL');
if (exemptions > 0) console.log(String(exemptions).padStart(5), 'lignes exemptees (i18n-exempt)');
