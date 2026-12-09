/**
 * C4 T5 — le formateur de dates partagé.
 *
 * <p>Tourne contre le VRAI `utils/datetime.ts` et les VRAIES traductions de
 * `i18n/locales/fr.json`. Ce qui est vérifié, c'est donc le texte que la
 * personne lit, pas une transcription de ce texte.</p>
 *
 * <p>Le défaut corrigé : une page affichait « 2026-12-08T20:54:04.075442Z »
 * telle quelle, et la messagerie rendait « just now » et « 1d ago » en anglais
 * sous une interface française.</p>
 *
 * Exécution :  node scripts/tests/_test_datetime.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  parseServerDate, isSameLocalDay, formatPostDate, formatRelativeDuration, formatDayHeader,
} = require(PROJECT_ROOT + '/src/utils/datetime.ts');
const { timeAgo } = require(PROJECT_ROOT + '/src/utils/format.ts');

const { scenario, runAll } = createRunner();

/** « a l'instant », lu dans les traductions plutot qu'ecrit en dur ici. */
const i18nNow = require(PROJECT_ROOT + '/src/i18n/locales/fr.json').datetime.now;

/** Un instant LOCAL, pour que le test ne dépende pas du fuseau de la machine. */
function local(year, month, day, hour = 12, minute = 0, second = 0, ms = 0) {
  return new Date(year, month - 1, day, hour, minute, second, ms);
}

/** Le même instant, écrit comme le serveur l'écrit, avec `digits` décimales. */
function serverIso(date, digits) {
  const base = date.toISOString();           // toujours 3 décimales
  if (digits === 3) return base;
  const [head, tail] = base.split('.');
  const fraction = tail.replace('Z', '');     // « 075 »
  if (digits === 0) return `${head}Z`;
  return `${head}.${fraction.padEnd(digits, '7').slice(0, digits)}Z`;
}

// ─── Scénarios ───────────────────────────────────────────────────────────────
scenario('1. de 0 a 9 decimales : la MEME date, toujours lisible', (check) => {
  const instant = local(2026, 12, 8, 20, 54, 4, 75);
  for (const digits of [0, 3, 6, 9]) {
    const iso = serverIso(instant, digits);
    const parsed = parseServerDate(iso);
    check(`${digits} decimales : la date est lue`, parsed !== null, iso);
    if (!parsed) continue;
    // A la seconde près : au-delà de 3 décimales, les chiffres sont tronqués.
    const sameSecond = Math.floor(parsed.getTime() / 1000) === Math.floor(instant.getTime() / 1000);
    check(`${digits} decimales : la meme seconde`, sameSecond,
      `${parsed.toISOString()} vs ${instant.toISOString()}`);
    check(`${digits} decimales : jamais la chaine ISO brute en sortie`,
      !formatPostDate(iso, local(2026, 12, 9, 10)).includes('T'),
      formatPostDate(iso, local(2026, 12, 9, 10)));
  }
  // Six décimales, le cas réel du serveur : la fraction est bien tronquée à 3.
  const six = parseServerDate('2026-12-08T20:54:04.075442Z');
  check('six decimales : les microsecondes sont ecartees',
    six !== null && six.getUTCMilliseconds() === 75, six && six.toISOString());
});

scenario('2. une date invalide rend une chaine VIDE, jamais l\'ISO brute', (check) => {
  const refused = [null, undefined, '', '   ', 'pas-une-date', '2026-13-45T99:99:99Z', {}, [], 42];
  for (const value of refused) {
    check(`refusee sans exception : ${JSON.stringify(value)}`,
      parseServerDate(value) === null, String(parseServerDate(value)));
    check(`formatPostDate rend ''`, formatPostDate(value) === '', JSON.stringify(formatPostDate(value)));
    check(`formatRelativeDuration rend ''`, formatRelativeDuration(value) === '');
    check(`formatDayHeader rend ''`, formatDayHeader(value) === '');
  }
  // Le cas qui a motivé ce lot : la chaîne ISO ne doit JAMAIS ressortir.
  const raw = '2026-12-08T20:54:04.075442Z';
  check('une date VALABLE ne ressort pas en ISO',
    !formatPostDate(raw, local(2026, 12, 9, 10)).includes('2026-12-08T'),
    formatPostDate(raw, local(2026, 12, 9, 10)));
});

scenario('3. les paliers de formatPostDate, en francais', (check) => {
  const now = local(2026, 12, 9, 10, 30);
  const cases = [
    ['a l\'instant', local(2026, 12, 9, 10, 29, 31), 'à l\'instant'],
    ['5 minutes', local(2026, 12, 9, 10, 25), 'il y a 5 min'],
    ['59 minutes', local(2026, 12, 9, 9, 31), 'il y a 59 min'],
    ['3 heures, le meme jour', local(2026, 12, 9, 7, 15), 'il y a 3 h'],
  ];
  for (const [label, date, expected] of cases) {
    const actual = formatPostDate(date, now);
    check(`${label} -> « ${expected} »`, actual === expected, actual);
  }

  // Hier : l'heure est donnée, parce que « il y a 20 h » se lit mal.
  const yesterday = formatPostDate(local(2026, 12, 8, 20, 54), now);
  check('hier -> « hier à HH:MM »', yesterday.startsWith('hier à '), yesterday);
  check('hier : l\'heure locale y est', /20[:h]54/.test(yesterday), yesterday);

  // Plus loin : une date courte, sans heure.
  const older = formatPostDate(local(2026, 12, 2, 9, 0), now);
  check('avant-hier et plus -> une date courte', older.includes('2') && !older.includes('à'), older);
  check('et sans l\'annee courante', !older.includes('2026'), older);

  // Une autre année porte l'année.
  const lastYear = formatPostDate(local(2025, 8, 3, 9, 0), now);
  check('une autre annee la mentionne', lastYear.includes('2025'), lastYear);
});

scenario('4. minuit et le changement de jour', (check) => {
  // 23:59 la veille et 00:01 le jour : une minute d'écart, deux jours LOCAUX.
  const justBefore = local(2026, 12, 8, 23, 59, 30);
  const justAfter = local(2026, 12, 9, 0, 0, 30);

  check('une minute d\'ecart, mais pas le meme jour local',
    isSameLocalDay(justBefore, justAfter) === false);
  check('et le meme jour pour deux instants du meme jour',
    isSameLocalDay(local(2026, 12, 9, 0, 1), local(2026, 12, 9, 23, 58)) === true);

  // A 00:00:30, un message de 23:59:30 est « à l'instant » (moins d'une minute)
  // mais son EN-TETE DE JOUR doit dire « Hier » : ce sont deux questions
  // differentes, et c'est exactement le defaut corrige.
  check('en-tete d\'un message de la veille -> « Hier »',
    formatDayHeader(justBefore, justAfter) === 'Hier',
    formatDayHeader(justBefore, justAfter));
  check('en-tete d\'un message du jour -> « Aujourd\'hui »',
    formatDayHeader(justAfter, justAfter) === 'Aujourd\'hui',
    formatDayHeader(justAfter, justAfter));

  // Minuit pile se lit comme le jour qui commence, pas comme celui qui finit.
  check('minuit pile appartient au jour qui commence',
    formatDayHeader(local(2026, 12, 9, 0, 0, 0), local(2026, 12, 9, 12)) === 'Aujourd\'hui');

  // Plus loin que la veille : un libellé daté, jamais « Aujourd'hui ».
  const old = formatDayHeader(local(2026, 12, 2), local(2026, 12, 9, 12));
  check('une date plus ancienne porte sa date', old !== 'Aujourd\'hui' && old !== 'Hier' && old.length > 0, old);
});

scenario('5. la messagerie est en francais, et passe par les traductions', (check) => {
  const now = local(2026, 12, 9, 10, 30);
  const expectations = [
    [local(2026, 12, 9, 10, 29, 40), 'à l\'instant'],
    [local(2026, 12, 9, 10, 20), 'il y a 10 min'],
    [local(2026, 12, 9, 7, 30), 'il y a 3 h'],
    [local(2026, 12, 8, 10, 30), 'il y a 1 j'],
    [local(2026, 12, 5, 10, 30), 'il y a 4 j'],
  ];
  for (const [date, expected] of expectations) {
    const actual = formatRelativeDuration(date, now);
    check(`« ${expected} »`, actual === expected, actual);
  }

  // Aucun libellé anglais ne doit subsister dans aucune sortie.
  const outputs = expectations.map(([date]) => formatRelativeDuration(date, now))
    .concat([formatDayHeader(local(2026, 12, 9), now), formatDayHeader(local(2026, 12, 8), now)]);
  const english = ['just now', 'ago', 'Today', 'Yesterday'];
  check('aucun libelle anglais', !outputs.some((text) => english.some((word) => text.includes(word))),
    outputs.join(' | '));

  // `timeAgo`, que trois ecrans appellent encore, delegue bien. Il n'accepte
  // pas d'instant de reference : le test part donc de l'heure reelle.
  const justNow = new Date(Date.now() - 20_000).toISOString();
  check('timeAgo delegue au formateur traduit', timeAgo(justNow) === i18nNow, timeAgo(justNow));
  const tenMinutes = new Date(Date.now() - 10 * 60_000).toISOString();
  check('timeAgo rend du francais, plus « 10m ago »', timeAgo(tenMinutes) === 'il y a 10 min',
    timeAgo(tenMinutes));
});

scenario('6. une date dans le futur ne produit pas une duree negative', (check) => {
  // L'horloge du telephone peut etre en retard sur celle du serveur.
  const now = local(2026, 12, 9, 10, 30);
  const future = local(2026, 12, 9, 10, 35);
  check('futur proche -> « a l\'instant »', formatPostDate(future, now) === 'à l\'instant',
    formatPostDate(future, now));
  check('et aucune duree negative affichee', !formatPostDate(future, now).includes('-'),
    formatPostDate(future, now));
  check('duree relative : idem', formatRelativeDuration(future, now) === 'à l\'instant',
    formatRelativeDuration(future, now));
});

runAll();
