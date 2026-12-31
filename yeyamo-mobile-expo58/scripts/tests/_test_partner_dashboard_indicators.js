/**
 * G4 R76 — le tableau de bord partenaire affiche de vrais chiffres, et dit ce
 * qu'il compte.
 *
 * <p><strong>Ce que montrait l'écran.</strong> Trois nombres
 * (`PartnerProfileDashboard.tsx:113-115`) : « Vues », « Établissements »,
 * « Publications », sous un titre « Aperçu aujourd'hui ». Les trois étaient
 * faux ou vides :</p>
 *
 * <ul>
 *   <li>« Vues » additionnait TOUTE la série renvoyée par
 *       `/analytics/partners/{id}/dashboard` et l'appelait « aujourd'hui » ;</li>
 *   <li>« Publications » valait `null` en dur — l'écran affichait donc
 *       toujours « — » ;</li>
 *   <li>et surtout la série elle-même était vide, parce qu'aucun événement
 *       n'était jamais rattaché à un partenaire (voir
 *       `PartnerAnalyticsProjection`).</li>
 * </ul>
 *
 * <p>Aucun montant n'apparaissait nulle part : `grossBookingValue` existait
 * dans la charge utile et n'était lu par aucun écran.</p>
 *
 * <p><strong>Ce qui est RETIRÉ, et pourquoi.</strong> « Vues de vos lieux et de
 * vos événements » n'est pas affiché : aucun événement de domaine ne porte une
 * vue de lieu ni d'événement dans les quarante modules. Un zéro affirmerait que
 * personne n'a regardé ; l'indicateur est donc absent, pas à zéro.</p>
 *
 * Exécution :  node scripts/tests/_test_partner_dashboard_indicators.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('PartnerDashboardIndicatorsTest');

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

const INDICATORS = 'src/components/partner-dashboard/PartnerIndicators.tsx';
const SCREEN = 'src/components/partner-dashboard/PartnerProfileDashboard.tsx';
const API = 'src/features/partner-dashboard/partner.api.ts';
const HOOK = 'src/features/partner-dashboard/usePartnerDashboard.ts';

const { formatAmount, formatCount } = require(
  PROJECT_ROOT + '/src/features/partner-dashboard/dashboard-metrics.ts');

scenario('Chaque libellé dit ce qu’il compte', (check) => {
  const source = code(INDICATORS);
  check('« Vues de vos publications », pas « Vues »',
    source.includes('label="Vues de vos publications"') && !/label="Vues"/.test(source));
  check('« Réservations confirmées »', source.includes('label="Réservations confirmées"'));
  check('« Billets émis »', source.includes('label="Billets émis"'));
  check('« Entrées scannées »', source.includes('label="Entrées scannées"'));
  check('et les entrées scannées précisent leur périmètre',
    source.includes('Réservations et billets'));
  /*
   * Une vue est dedupliquee par spectateur, pour toujours : le libelle le dit,
   * sinon le partenaire lirait « 40 vues » comme quarante ouvertures.
   */
  check('les vues précisent qu’il s’agit de spectateurs uniques',
    source.includes('detail="Spectateurs uniques"'));
});

scenario('Le montant est un dû, jamais une recette', (check) => {
  const source = code(INDICATORS);
  check('« à régler sur place » est écrit sur l’écran', source.includes('à régler sur place'));
  /*
   * PAYMENTS_ENABLED reste faux : rien n'est encaisse. Un libelle comme
   * « revenus » ou « encaisse » mentirait sur la nature du chiffre.
   */
  check('aucun mot d’encaissement', !/encaiss|revenus|chiffre d’affaires/i.test(source));
  /*
   * `toLocaleString('fr-FR')` separe les milliers par une espace INSECABLE
   * etroite, pas par une espace ordinaire : la comparaison normalise donc les
   * espaces avant de comparer, sinon elle echoue sur une difference invisible.
   */
  const sansEspacesFines = (value) => value.replace(/[\s\u00a0\u202f]+/g, ' ');
  check('2 500 FCFA est formaté sans décimale',
    sansEspacesFines(formatAmount(2500)) === '2 500 FCFA', formatAmount(2500));
});

scenario('Un indicateur non calculable est ABSENT, pas à zéro', (check) => {
  const source = code(INDICATORS);
  check('aucune vue de lieu ni d’événement n’est affichée',
    !/Vues de vos lieux|placeViews|eventViews/.test(source));
  /*
   * La preuve que ce chiffre n'existe pas : aucun service n'emet d'evenement
   * de vue sur un lieu ou un evenement. Si l'un apparait un jour, ce scenario
   * devient rouge et l'indicateur doit revenir sur l'ecran.
   */
  const emitted = ['place-service', 'event-service', 'interaction-service']
    .flatMap((service) => {
      const root = path.join(SERVER_ROOT, service, 'src', 'main');
      return fs.existsSync(root) ? walk(root) : [];
    })
    .filter((file) => file.endsWith('.java'))
    .some((file) => /"(place|event)\.[a-z_.]*view/.test(
      fs.readFileSync(file, 'utf8')));
  check('et aucun service n’émet place.viewed ni event.viewed', !emitted);
  check('le tiret, pas un zéro, quand rien n’est mesuré', formatCount(null) === '—',
    formatCount(null));
  check('mais un vrai zéro reste un zéro', formatCount(0) === '0', formatCount(0));
});

scenario('Le partenaire vient du jeton, jamais d’un paramètre client', (check) => {
  const api = code(API);
  check('la route lue est /partners/me/dashboard',
    api.includes('/analytics/partners/me/dashboard'));
  check('aucun identifiant de partenaire n’est passé à cette route',
    !/partners\/\$\{partnerId\}\/me|me\/dashboard\?partnerId/.test(api));
  const hook = code(HOOK);
  check('le crochet ne prend que la période',
    /export function usePartnerDashboard\(periodDays = 30\)/.test(hook));
  check('et il n’attend aucun profil pour partir',
    !/usePartnerDashboard[\s\S]{0,400}profile\.data!\.id/.test(hook));
});

scenario('La période est annoncée, en heure de Douala', (check) => {
  const source = code(INDICATORS);
  check('les 30 derniers jours par défaut', source.includes('30 derniers jours'));
  check('le fuseau est écrit', source.includes('Heure de Douala'));
  check('et le serveur borne la même période',
    serverCode('analytics-service/src/main/java/com/yeyamo_mobile/api/analytics_service/service/AnalyticsQueryService.java')
      .includes('ZoneId.of("Africa/Douala")'));
});

scenario('L’ancien bloc trompeur a disparu', (check) => {
  const screen = code(SCREEN);
  check('plus de « Aperçu aujourd’hui »', !screen.includes('Aperçu aujourd’hui'));
  check('plus de compteur « Publications » toujours nul',
    !/metrics\.publications/.test(screen));
  check('l’écran passe par le composant partagé',
    screen.includes('<PartnerIndicators') && screen.includes('usePartnerDashboard()'));
});

function walk(directory) {
  return fs.readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(directory, entry.name);
    return entry.isDirectory() ? walk(full) : [full];
  });
}

runAll();
