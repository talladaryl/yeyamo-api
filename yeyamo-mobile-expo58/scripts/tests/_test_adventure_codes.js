/**
 * P3 — Aventure : plus aucun code brut à l'écran.
 *
 * <p><strong>Ce qu'on voyait sur la capture du 27/12.</strong>
 * « NO_COMPATIBLE_CANDIDATES » et
 * « UNKNOWN_PRICE_EXCLUDED_BY_STRICT_BUDGET », tels quels, sous un titre
 * « À noter ». `adventure-plan.tsx` imprimait `warnings.map((warning) => •
 * {warning})` et `noResultsReason` sans aucune traduction : TOUT code renvoyé par
 * recommendation-service atteignait l'écran.</p>
 *
 * <p><strong>Et la cause du planning vide.</strong>
 * `AdventurePlanService.filterCandidates` écartait tout candidat dont le prix
 * n'était pas comparable au budget. La quasi-totalité des lieux de production
 * n'ont pas de prix saisi : le moindre budget vidait donc le planning, puis
 * l'écran affichait le code de l'exclusion.</p>
 *
 * Exécution :  node scripts/tests/_test_adventure_codes.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
/*
 * T2b a deplace ces phrases dans les dictionnaires. La regle vise desormais la
 * GARANTIE -- l'ecran emploie la cle, et la cle rend une phrase dans les deux
 * langues -- au lieu du texte francais, qui n'est plus dans le code.
 */
const { emploieLaPhrase, pourquoi } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

const {
  adventureCodeLabel,
  adventureWarningLabel,
  adventureNoResultsLabel,
  adventureReasonLabel,
  adventureErrorLabel,
  adventureTimeLabel,
  ADVENTURE_GENERIC_NOTE,
  KNOWN_ADVENTURE_CODES,
} = require(PROJECT_ROOT + '/src/features/explore/adventure.codes.ts');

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
const serverCode = (relative) =>
  strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));

const PLANNER = 'recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/application/adventure/AdventurePlanService.java';

// ---------------------------------------------------------------------------
// P3 a — la raison d'absence devient une phrase et deux actions
// ---------------------------------------------------------------------------

scenario('PlannerNeverShowsRawCodesTest — la raison d\'absence est une phrase', (check) => {
  check('le code devient une phrase',
    adventureNoResultsLabel('NO_COMPATIBLE_CANDIDATES')
      === 'Aucun lieu ne correspond encore à vos critères pour ces dates.');
  check('et l\'absence de remplacement aussi',
    adventureNoResultsLabel('NO_COMPATIBLE_REPLACEMENT').startsWith('Aucune autre proposition'));

  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('l\'écran passe par l\'inventaire', /adventureNoResultsLabel\(previewDraft\.preview\.noResultsReason\)/.test(screen));
  check('il n\'imprime plus le code', !/\{previewDraft\.preview\.noResultsReason\}</.test(screen));
  check('deux actions sont proposées',
    emploieLaPhrase(screen, 'adventure.editInterests') && emploieLaPhrase(screen, 'adventure.widenBudget'),
    `${pourquoi(screen, 'adventure.editInterests')} / ${pourquoi(screen, 'adventure.widenBudget')}`);
  check('elles mènent aux critères, à la bonne étape',
    /params: \{ step: 'interests' \}/.test(screen) && /params: \{ step: 'budget' \}/.test(screen));

  const form = code('src/app/(explore)/adventure.tsx');
  check('le formulaire honore cette étape',
    /params\.step === 'interests' \|\| params\.step === 'budget' \? 4 : 1/.test(form));
});

// ---------------------------------------------------------------------------
// P3 b — un prix inconnu n'exclut plus
// ---------------------------------------------------------------------------

scenario('UnknownPriceIsNotExcludedTest — un prix inconnu ne ferme plus la porte', (check) => {
  const planner = serverCode(PLANNER);
  check('la comparaison a TROIS réponses', /private enum BudgetMatch \{ INSIDE, OUTSIDE, UNKNOWN \}/.test(planner));
  check('seul « dehors » exclut', /if \(match == BudgetMatch\.OUTSIDE\) continue;/.test(planner));
  check('« on ne sait pas » est seulement signalé', /if \(match == BudgetMatch\.UNKNOWN\) unknownPriceIncluded = true;/.test(planner));
  check('l\'ancien code a disparu du serveur', !/UNKNOWN_PRICE_EXCLUDED_BY_STRICT_BUDGET/.test(planner));
  check('le nouveau dit l\'information manquante', /warnings\.add\("UNKNOWN_PRICE_INCLUDED"\)/.test(planner));
  check('une devise différente n\'est pas comparée',
    /!criteria\.currencyCode\(\)\.equals\(candidate\.currencyCode\(\)\)\) return BudgetMatch\.UNKNOWN/.test(planner));

  check('la note devient lisible',
    adventureWarningLabel('UNKNOWN_PRICE_INCLUDED') === 'Certains lieux n’affichent pas de prix.');
  check('et l\'ancien code reste traduit, le temps du déploiement',
    adventureWarningLabel('UNKNOWN_PRICE_EXCLUDED_BY_STRICT_BUDGET') === 'Certains lieux n’affichent pas de prix.');

  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('un lieu sans prix le dit', emploieLaPhrase(screen, 'adventure.priceUnknown'),
    pourquoi(screen, 'adventure.priceUnknown'));
  check('et il n\'est pas laissé vide',
    /recommendation\.price != null \?[\s\S]{0,400}adventure\.priceUnknown/.test(screen));
});

// ---------------------------------------------------------------------------
// P3 c — l'inventaire couvre TOUS les codes du planificateur
// ---------------------------------------------------------------------------

scenario('L\'inventaire couvre tous les codes que le serveur peut produire', (check) => {
  const planner = serverCode(PLANNER);
  const handler = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/infrastructure/web/ApiExceptionHandler.java');
  const emitted = new Set();
  for (const source of [planner, handler]) {
    for (const match of source.matchAll(/"([A-Z][A-Z0-9_]{4,})"/g)) emitted.add(match[1]);
  }
  // Les clés de score et les noms de colonnes ne sont pas des codes montrés.
  const shown = [...emitted].filter((candidate) => !/^(SELECT|INSERT|UPDATE|ORDER|ADVENTURE_PLAN_ITEM)/.test(candidate));
  check('le serveur produit bien des codes', shown.length >= 10);
  shown.forEach((candidate) => {
    check(`${candidate} a une phrase`, adventureCodeLabel(candidate) !== ADVENTURE_GENERIC_NOTE);
  });
  check('l\'inventaire ne contient rien d\'inutile', KNOWN_ADVENTURE_CODES.length >= shown.length);
});

scenario('Un code inconnu ne peut pas atteindre l\'écran', (check) => {
  check('un code jamais vu retombe sur une phrase', adventureCodeLabel('CODE_QUI_N_EXISTE_PAS') === ADVENTURE_GENERIC_NOTE);
  check('une valeur absente aussi',
    adventureCodeLabel(null) === ADVENTURE_GENERIC_NOTE && adventureCodeLabel(undefined) === ADVENTURE_GENERIC_NOTE);
  check('la phrase générique ne contient aucun code',
    !/[A-Z]{3,}_/.test(ADVENTURE_GENERIC_NOTE));
  check('chaque famille a son repli',
    adventureWarningLabel('X') === ADVENTURE_GENERIC_NOTE
    && adventureNoResultsLabel('X') === ADVENTURE_GENERIC_NOTE
    && adventureReasonLabel('X') === ADVENTURE_GENERIC_NOTE
    && adventureErrorLabel('X') === ADVENTURE_GENERIC_NOTE);
  check('aucune phrase de l\'inventaire ne contient de soulignés en majuscules',
    KNOWN_ADVENTURE_CODES.every((candidate) => !/[A-Z]{3,}_/.test(adventureCodeLabel(candidate))));
});

// ---------------------------------------------------------------------------
// P3 d — jours numérotés, heures lisibles, titre sans code pays
// ---------------------------------------------------------------------------

scenario('Les jours sont numérotés à partir de 1', (check) => {
  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('la carte du jour compte depuis 1', /adventure\.dayNumber', \{ n: day\.position \+ 1 \}/.test(screen));
  check('plus aucun « Jour 0 »', !/adventure\.dayNumber', \{ n: day\.position \}/.test(screen));
  check('les onglets comptaient déjà depuis 1', /adventure\.dayNumber', \{ n: index \+ 1 \}/.test(screen));
  check('et le numéro est une phrase dans les deux langues', emploieLaPhrase(screen, 'adventure.dayNumber'),
    pourquoi(screen, 'adventure.dayNumber'));

  const planner = serverCode(PLANNER);
  check('le serveur, lui, indexe bien depuis 0', /new AdventureDayResponse\(date, position,/.test(planner),
    'c\'est une position, pas un numéro : la traduction appartient à l\'écran');
});

scenario('Les heures s\'écrivent sans secondes', (check) => {
  check('09:00:00 devient 09:00', adventureTimeLabel('09:00:00') === '09:00');
  check('une heure déjà courte ne change pas', adventureTimeLabel('17:00') === '17:00');
  check('un chiffre seul est complété', adventureTimeLabel('9:05:00') === '09:05');
  check('une valeur absente ne rend rien', adventureTimeLabel(null) === null && adventureTimeLabel(undefined) === null);
  check('une valeur illisible non plus', adventureTimeLabel('bientôt') === null);

  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('l\'écran l\'utilise', /adventureTimeLabel\(criteria\.startTime\)/.test(screen));
  check('plus aucune heure brute', !/\{criteria\.startTime \?\? 'Heure libre'\}/.test(screen));
});

scenario('Le titre est lisible et ne contient jamais le code pays', (check) => {
  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('le code pays a disparu du sous-titre', !/\{criteria\.countryCode\} ·/.test(screen));
  check('le titre nomme le pays quand on le connaît',
    emploieLaPhrase(screen, 'adventure.titleWithCountry') && /\{ country: countryName, period \}/.test(screen),
    pourquoi(screen, 'adventure.titleWithCountry'));
  check('et se replie sur la seule période sinon',
    emploieLaPhrase(screen, 'adventure.titleWithoutCountry') && /\{ period \}/.test(screen),
    pourquoi(screen, 'adventure.titleWithoutCountry'));
  check('le nom vient du référentiel déjà chargé', /useCountries\(\)/.test(screen));
});

runAll();
