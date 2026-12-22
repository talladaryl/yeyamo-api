/**
 * CP 7 — le tableau de bord du partenaire et les options à venir.
 *
 * <p>Constat de Daryl : « Statistiques » n'affichait que les vues.</p>
 *
 * <p>Il n'y avait pourtant rien à inventer : la série quotidienne de
 * `GET /analytics/partners/{id}/dashboard` porte déjà les vues, les
 * réservations, les avis, la note moyenne, la valeur brute et les passages. Les
 * autres indicateurs viennent de routes qui existaient toutes. L'écran se
 * contentait d'en tirer deux chiffres.</p>
 *
 * Exécution :  node scripts/tests/_test_partner_dashboard.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  totalsFor,
  pointsInPeriod,
  dayOf,
  formatCount,
  formatRating,
  formatAmount,
} = require(PROJECT_ROOT + '/src/features/partner-dashboard/dashboard-metrics.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}

/** Le 15 mars 2026 à midi : une référence fixe, pour que rien ne dépende de l'heure. */
const REFERENCE = new Date('2026-03-15T12:00:00Z');

/** Un point de la série, à `daysAgo` jours de la référence. */
function point(daysAgo, overrides) {
  const date = new Date(REFERENCE.getTime() - daysAgo * 86_400_000);
  return Object.assign({
    partnerId: 'p1',
    statDate: date.toISOString().slice(0, 10),
    totalViews: 10,
    totalBookings: 1,
    totalReviews: 0,
    avgRating: 0,
    grossBookingValue: 0,
    totalCheckIns: 0,
  }, overrides || {});
}

// ---------------------------------------------------------------------------
// L'agrégation
// ---------------------------------------------------------------------------

scenario('La fenêtre de 7 jours ne retient que les 7 derniers', (check) => {
  const series = [point(0), point(3), point(6), point(7), point(29)];
  const window = pointsInPeriod(series, 7, REFERENCE);
  check('trois points sur cinq tombent dans la fenêtre',
    window.length === 3, String(window.length));
  check('le 7e jour en arrière est exclu, la fenêtre couvre J-6 à J',
    !window.some((p) => p.statDate === point(7).statDate));
  check('sur 30 jours, tout rentre', pointsInPeriod(series, 30, REFERENCE).length === 5);
});

scenario('Les totaux additionnent ce que le serveur a mesuré', (check) => {
  const series = [
    point(0, { totalViews: 100, totalBookings: 3, grossBookingValue: 30000, totalCheckIns: 2 }),
    point(1, { totalViews: 50, totalBookings: 1, grossBookingValue: 10000, totalCheckIns: 1 }),
    point(20, { totalViews: 999, totalBookings: 9 }),
  ];
  const week = totalsFor(series, 7, REFERENCE);
  check('les vues de la semaine', week.views === 150, String(week.views));
  check('les réservations', week.bookings === 4, String(week.bookings));
  check('la valeur brute', week.grossBookingValue === 40000, String(week.grossBookingValue));
  check('les entrées contrôlées', week.checkIns === 3, String(week.checkIns));
  check('le point à J-20 est hors fenêtre', week.views !== 1149);

  const month = totalsFor(series, 30, REFERENCE);
  check('sur 30 jours, il rentre', month.views === 1149, String(month.views));
});

scenario('La note moyenne est pondérée par le nombre d\'avis', (check) => {
  // Un jour avec 1 avis à 5, un jour avec 9 avis à 4 : la moyenne est 4,1,
  // pas 4,5. Une moyenne de moyennes mentirait.
  const series = [
    point(0, { totalReviews: 1, avgRating: 5 }),
    point(1, { totalReviews: 9, avgRating: 4 }),
  ];
  const totals = totalsFor(series, 7, REFERENCE);
  check('dix avis au total', totals.reviews === 10, String(totals.reviews));
  check('la note vaut 4,1', Math.abs(totals.averageRating - 4.1) < 0.0001, String(totals.averageRating));
});

scenario('Sans mesure, c\'est null — jamais zéro', (check) => {
  const totals = totalsFor([], 7, REFERENCE);
  check('aucune vue mesurée', totals.views === null);
  check('aucune réservation mesurée', totals.bookings === null);
  check('aucune note', totals.averageRating === null);
  check('et la carte affiche un tiret', formatCount(totals.views) === '—');
  // Zéro mesuré reste zéro : c'est une information, pas une absence.
  const measured = totalsFor([point(0, { totalViews: 0 })], 7, REFERENCE);
  check('zéro vue mesurée vaut bien 0', measured.views === 0);
  check('et s\'affiche 0', formatCount(measured.views) === '0');
});

scenario('Une date illisible n\'est pas comptée, et ne fait rien tomber', (check) => {
  check('une date vide ne donne aucun jour', dayOf('') === null);
  check('une date absurde non plus', dayOf('pas-une-date') === null);
  const totals = totalsFor([{ partnerId: 'p1', statDate: 'x', totalViews: 50 }, point(0, { totalViews: 7 })], 7, REFERENCE);
  check('seul le point lisible compte', totals.views === 7, String(totals.views));
});

scenario('Les nombres sont au format français', (check) => {
  // `toLocaleString('fr-FR')` sépare les milliers par une espace insécable.
  check('12 450 porte un séparateur de milliers',
    /^12\s?450$/u.test(formatCount(12450)), formatCount(12450));
  check('une note se lit « 4,3 / 5 »', formatRating(4.25) === '4,3 / 5', formatRating(4.25));
  check('un montant porte sa devise',
    /^30\s?000 FCFA$/u.test(formatAmount(30000)), formatAmount(30000));
  check('une absence reste un tiret',
    formatCount(null) === '—' && formatRating(null) === '—' && formatAmount(null) === '—');
  check('une valeur non finie aussi',
    formatCount(Number.NaN) === '—' && formatCount(Number.POSITIVE_INFINITY) === '—');
});

// ---------------------------------------------------------------------------
// L'écran
// ---------------------------------------------------------------------------

scenario('Chaque carte porte son propre état d\'erreur', (check) => {
  const card = read('src/components/partner-dashboard/DashboardCard.tsx');
  check('le message exact de la consigne', card.includes('Impossible de charger cette donnée'));
  check('et son « Réessayer »', card.includes('Réessayer'));
  check('la carte est plate, border-radius 12', card.includes('borderRadius: 12') && !/LinearGradient/.test(card));
  check('icône Feather', card.includes('library="feather"'));
  check('l\'état est annoncé aux lecteurs d\'écran', card.includes('donnée indisponible'));

  const screen = read('src/app/(partner-dashboard)/statistics.tsx');
  // Une requête par source : une panne de l'une n'affecte pas les autres.
  for (const [label, query] of [
    ['analytique', 'analytics.isError'],
    ['établissements', 'establishments.isError'],
    ['abonnés et publications', 'stats.isError'],
    ['événements', 'events.isError'],
    ['offres', 'offers.isError'],
  ]) {
    check(`la carte ${label} a son propre état`, screen.includes(query), query);
  }
  const retries = (screen.match(/onRetry=\{\(\) => void/g) || []).length;
  check('chaque carte sait se relancer seule', retries >= 9, String(retries));
});

scenario('Le tableau de bord ne réutilise QUE des routes existantes', (check) => {
  const screen = read('src/app/(partner-dashboard)/statistics.tsx');
  check('la série analytique', screen.includes('usePartnerAnalyticsPoints'));
  check('les établissements', screen.includes('placesApi.myPlaces'));
  check('les abonnés et publications', screen.includes('useProfileStats'));
  check('les événements à venir', screen.includes("usePartnerEvents('upcoming')"));
  check('les offres actives', screen.includes("usePartnerOffers('active')"));
  check('aucune route inventée', !/apiGet<|apiPost</.test(screen));

  const hook = read('src/features/partner-dashboard/usePartnerDashboard.ts');
  check('la série passe par l\'endpoint existant', hook.includes('partnerApi.analytics('));

  // Ce que le serveur ne sépare pas n'est pas inventé : l'écran le dit.
  check('la limite des vues est annoncée, pas comblée',
    screen.includes('ne sont pas encore séparées entre profil et publications'));
});

scenario('Les deux périodes existent, et comptent la même chose', (check) => {
  const screen = read('src/app/(partner-dashboard)/statistics.tsx');
  check('7 et 30 jours sont proposés', screen.includes('([7, 30] as const)'));
  check('une seule date de référence pour toutes les cartes',
    screen.includes('const reference = useMemo(() => new Date(), [])'));
  check('la période est redite sous chaque chiffre', screen.includes('periodHint'));
});

// ---------------------------------------------------------------------------
// Les options à venir, et l'explorateur
// ---------------------------------------------------------------------------

scenario('« Bientôt » : annoncé, sans aucun appel réseau', (check) => {
  const menu = read('src/app/(profile)/menu.tsx');
  check('« Créer une campagne » est listée', menu.includes("'Créer une campagne'"));
  check('« Créer une publicité » aussi', menu.includes("'Créer une publicité'"));
  check('les deux portent le marqueur', (menu.match(/, 'soon'\]/g) || []).length === 2);
  check('l\'étiquette plate dit « Bientôt »', menu.includes('>Bientôt<'));
  check('un appui affiche « Fonctionnalité à venir »',
    menu.includes("Alert.alert('Fonctionnalité à venir'"));
  check('et ne navigue pas', menu.includes("soon === 'soon' ? announceComingSoon(label) : navigate(route)"));
  check('aucune requête n\'est déclenchée par ces entrées',
    !/announceComingSoon[\s\S]{0,300}(apiGet|apiPost|refetch|mutate)/.test(menu));
  check('la flèche disparaît : rien ne s\'ouvre', menu.includes('{comingSoon ? null : <Icon name="chevron-forward"'));
});

scenario('Un explorateur ne voit ni le tableau de bord ni ces options', (check) => {
  const menu = read('src/app/(profile)/menu.tsx');
  check('les sections partenaire ne sont bâties que pour un partenaire',
    menu.includes("user?.user_type === 'partner'") && menu.includes('buildPartnerSections(features)'));
  check('un explorateur reçoit ses propres sections',
    menu.includes('[explorerPlannerSection, ...explorerSections]'));
  check('« Promotion » vit dans les sections partenaire',
    /buildPartnerSections[\s\S]*'Promotion'/.test(menu));

  const layout = read('src/app/(partner-dashboard)/_layout.tsx');
  check('le groupe entier est gardé', layout.includes('if (!access.canUsePartnerFeatures) return <PartnerStatusScreen />'));
  check('aucun écran enfant n\'est monté sans le droit',
    layout.includes('usePartnerAccess()'));
});

runAll();
