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
 * Usage :  node scripts/tools/count-fr-strings.js [dossier...]
 */
'use strict';
const fs = require('fs');
const path = require('path');

const ROOTS = process.argv.slice(2).length ? process.argv.slice(2) : ['src/app', 'src/components'];
const DIACRITICS = /[\u00e0\u00e2\u00e4\u00e7\u00e8\u00e9\u00ea\u00eb\u00ee\u00ef\u00f4\u00f6\u00f9\u00fb\u00fc\u0153\u00c0\u00c2\u00c7\u00c8\u00c9\u00ca\u00cb\u00ce\u00cf\u00d4\u00d9\u0152]/;
const MOTS = /\b(le|la|les|un|une|des|du|de|votre|vos|notre|nos|vous|votre|pour|avec|sans|aucun|aucune|et|ou|est|sont|cette|ce|ces|dans|sur|par|plus|tout|tous|toute|toutes|son|sa|ses|leur|leurs|qui|que|quoi|oui|non|chez|vers|depuis|jusqu)\b/i;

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

function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .map((line) => (/^\s*(\/\/|\*|import\s|export\s+\*|from\s)/.test(line) ? '' : line))
    .join('\n');
}

const LITTERAL = /'([^'\\\n]{3,})'|"([^"\\\n]{3,})"|>\s*([^<>{}\n]{3,}?)\s*</g;

function compte(file) {
  const code = strip(fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n'));
  let n = 0;
  let m;
  while ((m = LITTERAL.exec(code)) !== null) {
    const texte = m[1] || m[2] || m[3];
    if (!texte) continue;
    if (/^[a-z0-9@/_.#-]+$/i.test(texte)) continue;            // chemin, cle, classe
    if (/^[\s\p{P}\p{S}]+$/u.test(texte)) continue;            // ponctuation seule
    if (DIACRITICS.test(texte) || MOTS.test(texte)) n += 1;
  }
  return n;
}

const parDossier = new Map();
let total = 0;
for (const root of ROOTS) {
  for (const file of walk(root)) {
    const rel = file.split(path.sep).join('/');
    const parts = rel.split('/');
    const dossier = parts.slice(0, 3).join('/');
    const n = compte(file);
    if (n === 0) continue;
    parDossier.set(dossier, (parDossier.get(dossier) || 0) + n);
    total += n;
  }
}
[...parDossier.entries()].sort((a, b) => b[1] - a[1])
  .forEach(([d, n]) => console.log(String(n).padStart(5), d));
console.log(String(total).padStart(5), 'TOTAL');
