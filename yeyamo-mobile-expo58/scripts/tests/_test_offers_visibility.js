/**
 * T2-B 3.1 et 3.2 — les offres, et la confirmation de réservation.
 *
 * <p>Constat de Daryl : une offre annoncée « publiée » n'apparaît nulle part
 * dans Explorer ; et après la réservation d'une offre, aucune confirmation
 * visible.</p>
 *
 * <p><strong>Première hypothèse réfutée par la production.</strong> J'avais mis
 * en cause la clause `exists (créneau futur, OPEN, non complet)` de
 * `findPublishedWithOpenSlots`. Les requêtes de `T2B.md` ont montré que l'offre
 * a bien QUATRE créneaux à venir : elle passe donc cette clause, et
 * `GET /offers` la rend. La cause est ailleurs.</p>
 *
 * <p><strong>La vraie cause de B4.</strong> La grille des catégories d'Explorer
 * est construite UNIQUEMENT à partir de `GET /categories`, c'est-à-dire des
 * catégories de LIEUX de place-service : `hotel`, `restaurant`, `culture`,
 * `loisir`, `commerce`, `nature`. La branche `if (id === 'offers')` de
 * `openCategory` ne pouvait donc JAMAIS s'exécuter — ni celles des événements,
 * des expériences, des œuvres, des artisans, des langues ou des défis. Aucun
 * chemin d'Explorer ne menait aux offres. Pire : `culture` étant un slug réel de
 * catégorie de lieu, appuyer sur « Culture » ouvrait le module culturel au lieu
 * de la liste des lieux culturels.</p>
 *
 * <p><strong>La vraie cause de B7.</strong> Le serveur confirme bien — sans
 * paiement dû, `BookingApplicationService` appelle `booking.confirm()` dans la
 * même transaction et rend `CONFIRMED`. Mais l'application affichait cette
 * confirmation EN BAS d'un écran défilant, après les blocs de paiement : rien ne
 * changeait là où la personne regardait.</p>
 *
 * Exécution :  node scripts/tests/_test_offers_visibility.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
const { emploieLaPhrase, pourquoi } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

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

// ---------------------------------------------------------------------------
// 3.1 — l'entrée qui manquait
// ---------------------------------------------------------------------------

scenario('Explorer a enfin un chemin vers les offres', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  check('les offres sont lues chez le serveur', /usePublicOffers\(null\)/.test(explore));
  // T2b : le rail existe toujours ; son titre est devenu une cle, et la regle
  // exige desormais qu'elle porte une phrase dans les deux langues.
  check('un rail leur est consacré',
    emploieLaPhrase(explore, 'explore.home.bookableTables'),
    pourquoi(explore, 'explore.home.bookableTables'));
  check('« Voir tout » mène à la liste', /router\.push\('\/\(offers\)'\)/.test(explore));
  check('chaque carte ouvre le détail', /\/\(offers\)\/\$\{offer\.id\}/.test(explore));
  check('l\'état vide dit la vraie raison',
    emploieLaPhrase(explore, 'explore.home.noOffer'), pourquoi(explore, 'explore.home.noOffer'));
});

scenario('Les branches mortes de la grille ont disparu', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  // Sept des huit branches ne pouvaient jamais s'exécuter, et la huitième
  // détournait une vraie catégorie de lieu.
  check('plus d\'aiguillage sur des identifiants inexistants',
    !/if \(id === 'offers'\)/.test(explore) && !/if \(id === 'experiences'\)/.test(explore));
  check('« Culture » ouvre de nouveau la liste des lieux',
    !/if \(id === 'culture'\) return router\.push/.test(explore));
  check('une catégorie ouvre toujours ses lieux',
    /const openCategory = \(id: string\) => openPlacesForRegion\(id\);/.test(explore));
});

scenario('La fiche d\'un lieu montre ses offres', (check) => {
  const place = code('src/app/(places)/[id].tsx');
  check('les offres du lieu sont lues', /usePlaceOffers\(/.test(place));
  check('une section leur est consacrée', phrase(place, 'places.offersTitle') && FR.places.offersTitle === 'Offres');

  const api = code('src/features/offers/offers.api.ts');
  check('le filtre par lieu existe côté application', /\.\.\.\(placeId \? \{ placeId \} : \{\}\)/.test(api));

  const controller = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/web/PublicOfferController.java');
  check('et côté serveur', /@RequestParam\(required = false\) java\.util\.UUID placeId/.test(controller));

  const repository = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookableOfferRepository.java');
  check('la requête par lieu garde les conditions de visibilité',
    /findPublishedWithOpenSlotsOfPlace/.test(repository)
      && /o\.placeId = :placeId/.test(repository)
      && /s\.reservedCount < s\.capacity/.test(repository));
});

// ---------------------------------------------------------------------------
// 3.2 — la confirmation
// ---------------------------------------------------------------------------

scenario('La confirmation est une modale, et non un bloc en bas de page', (check) => {
  const book = code('src/app/(offers)/[id]/book.tsx');
  check('une modale existe', /<Modal visible=\{Boolean\(confirmed && booking\)\}/.test(book));
  check('son titre est exact', phrase(book, 'offers.bookingConfirmed') && FR.offers.bookingConfirmed === 'Réservation confirmée');
  check('elle résume l\'offre, la date et la quantité',
    ['offers.offer', 'events.date', 'offers.quantity'].every(key => phrase(book, key) && book.includes("label={t('" + key + "')}")));
  check('elle porte la référence', phrase(book, 'offers.reference') && book.includes('value={booking.reference}'));
  check('« Voir mes réservations » mène à l\'écran des réservations',
    phrase(book, 'offers.seeMyBookings') && book.includes("label={t('offers.seeMyBookings')} onPress={() => router.replace('/(profile)/reservations')}"));
  check('« Fermer » existe', phrase(book, 'common.close') && book.includes("label={t('common.close')}"));
});

scenario('Le montant à régler sur place suit la règle de CP', (check) => {
  const book = code('src/app/(offers)/[id]/book.tsx');
  check('le montant est calculé', /const payableOnSite = amountDue\(/.test(book));
  check('il n\'apparaît que pour une offre payante', /payableOnSite > 0 \?/.test(book));
  check('le libellé est celui demandé', phrase(book, 'offers.amountOnSite') && FR.offers.amountOnSite === 'Montant à régler sur place');
});

scenario('Aucune modale quand le serveur refuse', (check) => {
  const book = code('src/app/(offers)/[id]/book.tsx');
  check('la modale dépend du statut CONFIRMED du serveur',
    /confirmed = booking\?\.status === 'CONFIRMED'/.test(book));
  check('les refus gardent leurs propres blocs',
    phrase(book, 'offers.paymentFailed') && phrase(book, 'offers.confirmationDelayed'));
});

// ---------------------------------------------------------------------------
// Non-régression : les sept modules restent accessibles
// ---------------------------------------------------------------------------

scenario('Chaque module dont la branche morte a été retirée garde une entrée réelle', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  const culture = code('src/app/(explore)/culture.tsx');
  const place = code('src/app/(places)/[id].tsx');
  const eventDetail = code('src/app/(events)/[id].tsx');
  const transmission = code('src/app/(explore)/transmission.tsx');

  check('events : rail « Événements à venir » et fiches lieu/sortie',
    /pathname: '\/\(explore\)\/events'/.test(explore)
      && /\/\(explore\)\/events'\)/.test(place)
      && /\/\(explore\)\/events'\)/.test(eventDetail));
  check('offers : rail dédié et fiche du lieu',
    /router\.push\('\/\(offers\)'\)/.test(explore) && /router\.push\('\/\(offers\)'\)/.test(place));
  check('experiences : accès rétabli dans Explorer',
    /pathname: '\/\(explore\)\/experiences'/.test(explore));
  check('artworks : accès rétabli dans le pôle culturel',
    /route: '\/\(explore\)\/artworks'/.test(culture));
  check('artisans : pôle culturel', /route: '\/\(explore\)\/artisans'/.test(culture));
  check('languages : pôle culturel et transmission',
    /route: '\/\(explore\)\/languages'/.test(culture) && /\/\(explore\)\/languages/.test(transmission));
  check('challenges : écran de transmission', /\/\(explore\)\/challenges/.test(transmission));
});

scenario('Le pôle culturel reste atteignable depuis Explorer', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  check('« Voir tout » du rail culturel y mène', /router\.push\('\/\(explore\)\/culture'\)/.test(explore));
});

runAll();
