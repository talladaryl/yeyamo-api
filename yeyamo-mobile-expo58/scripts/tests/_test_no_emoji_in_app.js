/**
 * Charte : aucun emoji dans ce qui est livre.
 *
 * <p><strong>Pourquoi un harnais.</strong> La charte dit « couleurs plates et
 * unies, aucun degrade, aucun emoji, rayon minimal de 12, icones du composant
 * partage ». Les quatre autres regles sont tenues par un harnais
 * (`_test_theme_tokens.js` pour les couleurs, `_test_media_frame.js` pour les
 * rayons). L'interdiction des emoji, elle, ne reposait que sur la relecture :
 * sept caracteres etaient revenus dans `src/`, dont deux ecrans de succes et un
 * tableau de bord partenaire. Une regle sans verification n'est pas une regle.</p>
 *
 * <p><strong>Ce qui est cherche.</strong> Tout caractere de la classe Unicode
 * `Extended_Pictographic`, litteral, dans les sources de `src/`. Cette classe
 * couvre les emoji au sens strict (U+1F389, U+1F44B...) mais aussi les
 * pictogrammes anciens qu'on prend pour du texte : U+2197 (la fleche en
 * diagonale du tableau de bord) en fait partie, et c'etait bien une icone
 * dessinee avec un caractere au lieu du composant partage.</p>
 *
 * <p><strong>Les commentaires ne sont PAS retires avant la recherche</strong>,
 * contrairement aux autres harnais de ce dossier. C'est delibere : un
 * commentaire n'a jamais besoin d'un emoji, et le retirer ouvrirait la porte
 * exacte qu'on veut fermer — un caractere pose dans un `{/* ... *\/}` de JSX.
 * Ce fichier-ci nomme donc les caracteres par leur point de code, jamais par
 * leur glyphe, sans quoi il ferait echouer sa propre verification.</p>
 *
 * <p><strong>La seule exception, et pourquoi.</strong> `getCountryFlag` fabrique
 * le drapeau d'un pays a partir de son code ISO, avec les indicateurs
 * regionaux : `String.fromCodePoint(127397 + ...)`. Ce n'est pas une decoration,
 * c'est l'identite du pays, decidee en F4, et elle est affichee sur onze ecrans.
 * Son repli, quand le code ISO est invalide, est un litteral — le seul tolere.
 * Le harnais le borne : un seul fichier, une seule ligne, et c'est bien celle du
 * repli.</p>
 *
 * Execution :  node scripts/tests/_test_no_emoji_in_app.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('NoEmojiInAppTest');

const PICTOGRAPHIC = /\p{Extended_Pictographic}/u;

/**
 * Le seul fichier autorise a porter un caractere pictographique litteral, avec
 * sa raison. Toute ligne ajoutee ici doit porter la sienne, et le harnais
 * verifie que le fichier existe encore.
 */
const ALLOWED = [
  ['src/features/country/country.mappers.ts',
    'le repli du drapeau de pays, quand le code ISO est invalide : les drapeaux sont l’identite du pays, pas une decoration'],
];

/** Tous les fichiers de `src/`, sauf les verifications nommees du depot. */
function sources() {
  const out = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (/\.(tsx?|jsx?)$/.test(entry.name) && !/\.test\.mts$/.test(entry.name)) out.push(relative);
    }
  };
  walk('src');
  return out;
}

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}

/** Les lignes pictographiques d'un fichier, numerotees comme un editeur. */
function offendingLines(relative) {
  return read(relative)
    .split('\n')
    .map((line, index) => [index + 1, line])
    .filter(([, line]) => PICTOGRAPHIC.test(line));
}

scenario('Aucun emoji litteral dans src/, hors l’exception documentee', (check) => {
  const allowed = new Set(ALLOWED.map(([relative]) => relative));
  const offenders = [];
  for (const relative of sources()) {
    if (allowed.has(relative)) continue;
    for (const [line] of offendingLines(relative)) offenders.push(`${relative}:${line}`);
  }
  check('aucun caractere Extended_Pictographic', offenders.length === 0, offenders.join(', '));
});

scenario('L’exception reste bornee a une seule ligne, et c’est celle du repli', (check) => {
  for (const [relative, raison] of ALLOWED) {
    check(`${relative} existe encore`, fs.existsSync(path.join(PROJECT_ROOT, relative)));
    check(`${relative} porte sa raison`, raison.length > 40);

    const lines = offendingLines(relative);
    check(`${relative} : une seule ligne pictographique`, lines.length === 1,
      lines.map(([line]) => line).join(', '));
    if (lines.length === 1) {
      const [, text] = lines[0];
      check(`${relative} : c’est bien le repli de getCountryFlag`,
        text.includes('countryCode.length !== 2') && text.includes('return'), text.trim());
    }
  }

  // Le drapeau lui-meme est CALCULE, pas ecrit : la regle ne peut pas etre
  // contournee en collant vingt drapeaux dans un tableau.
  const mappers = read('src/features/country/country.mappers.ts');
  check('le drapeau est fabrique a partir du code ISO, pas ecrit en dur',
    mappers.includes('String.fromCodePoint') && mappers.includes('127397'));
});

/*
 * Les sept emplacements nettoyes, nommes un par un. Sans eux, une regression
 * ferait echouer le scenario 1 avec un chemin, mais rien ne dirait que c'est un
 * retour en arriere sur un defaut deja corrige.
 */
const NETTOYES = [
  ['src/app/(create)/event-review.tsx', 'l’ecran de succes d’une sortie'],
  ['src/app/(create)/culture-contribution.tsx', 'l’ecran de succes d’une contribution'],
  ['src/app/(onboarding)/step2.tsx', 'la legende de l’integration'],
  ['src/components/partner-dashboard/PartnerProfileDashboard.tsx', 'la fleche d’evolution d’un indicateur'],
  ['src/components/partner-dashboard/PartnerIndicators.tsx', 'les indicateurs du tableau de bord partenaire'],
  ['src/features/mock/mockData.ts', 'trois messages du mode demonstration'],
];

scenario('Les emplacements nettoyes le restent', (check) => {
  for (const [relative, quoi] of NETTOYES) {
    check(`${relative} — ${quoi}`, offendingLines(relative).length === 0,
      offendingLines(relative).map(([line]) => line).join(', '));
  }
});

scenario('Les deux ecrans de succes et l’indicateur passent par le composant partage', (check) => {
  for (const relative of ['src/app/(create)/event-review.tsx',
    'src/app/(create)/culture-contribution.tsx',
    'src/components/partner-dashboard/PartnerProfileDashboard.tsx',
    'src/components/partner-dashboard/PartnerIndicators.tsx']) {
    const source = read(relative);
    check(`${relative} importe Icon`, source.includes("from '@/components/ui/Icon'"));
  }

  /*
   * G4 R76. La regle VISAIT un `Metric` dont l'evolution etait toujours vide :
   * les trois appels passaient `change=""`, et le caractere de fleche restait
   * seul sous le chiffre. Ce composant n'existe plus -- l'ecran n'affiche plus
   * d'evolution du tout. La regle est donc RENFORCEE : au lieu d'exiger que
   * l'evolution soit conditionnelle, elle exige qu'aucune evolution vide ne
   * soit rendue, sur l'ancien ecran comme sur le nouveau composant.
   */
  for (const relative of ['src/components/partner-dashboard/PartnerProfileDashboard.tsx',
    'src/components/partner-dashboard/PartnerIndicators.tsx']) {
    const source = read(relative);
    check(`${relative} — aucune evolution n’est annoncee sans valeur`,
      !/change=""/.test(source));
    check(`${relative} — aucune fleche dessinee a la main`,
      !/[\u2190-\u21ff\u2b00-\u2bff]/.test(source));
  }
});

runAll();
