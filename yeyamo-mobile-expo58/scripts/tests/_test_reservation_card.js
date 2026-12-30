/**
 * F3.1 — « Mes reservations » et « Mes billets » sans identifiant technique.
 *
 * <p><strong>Le constat (preuve P6).</strong> La carte d'une reservation
 * affichait, dans cet ordre : « Reservation 8KQ2M4 », puis
 * « Reference activite : 271be567-4f3c-4a28-9a05-0f1b6d3c22e1 », puis
 * « Total : 0 XAF » pour une offre a 2 500 par personne et trois participants,
 * puis « Paiement : NOT_REQUIRED ». Quatre defauts d'un coup : le code de
 * reservation tenait la place du NOM, un identifiant technique etait montre tel
 * quel, le total affiche etait celui du paiement EN LIGNE -- nul, les paiements
 * etant fermes -- et un code brut du serveur passait dans le texte francais. La
 * carte d'un billet avait le meme defaut : titre « Billet », puis
 * « Evenement : 9c4d… ».</p>
 *
 * <p>Ce harnais verifie que les deux cartes portent un nom, un lieu, une date
 * lisible a l'heure de Douala, le nombre de personnes, un etat accentue et le
 * montant a regler SUR PLACE ; que le code de reservation vient en second et
 * plus petit ; et qu'aucun identifiant ni code brut n'est affiche.</p>
 *
 * Execution :  node scripts/tests/_test_reservation_card.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative, root = PROJECT_ROOT) {
  return fs.readFileSync(path.join(root, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Les commentaires sont retires AVANT toute recherche : ce fichier-ci decrit ce
 * qui a ete retire, et une explication qui cite l'ancien libelle ferait echouer
 * sa propre verification. L'ancrage en debut de ligne distingue un commentaire
 * d'une chaine de caracteres qui contiendrait les memes deux signes.
 */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));
const serverCode = (relative) => strip(read(relative, SERVER_ROOT));

const presentation = require(PROJECT_ROOT + '/src/features/profile/reservation-card.ts');
const ticketPresentation = require(PROJECT_ROOT + '/src/features/ticketing/ticket-presentation.ts');

scenario('La date est celle de Douala, en toutes lettres', (check) => {
  // 2027-01-02T09:00:00Z, c'est 10 h 00 a Douala (UTC+1 toute l'annee).
  check('« sam. 2 janv. 2027 a 10 h 00 »',
    presentation.reservationWhen('2027-01-02T09:00:00Z') === 'sam. 2 janv. 2027 à 10 h 00',
    presentation.reservationWhen('2027-01-02T09:00:00Z'));
  check('une date absente ne casse pas la carte',
    presentation.reservationWhen(null) === 'Date non communiquée',
    presentation.reservationWhen(null));
});

scenario('Les etats sont en francais accentue', (check) => {
  const expected = {
    confirmed: 'Confirmée', pending: 'En attente', cancelled: 'Annulée',
    completed: 'Terminée', checked_in: 'Arrivée', no_show: 'Absence constatée',
    cancelled_late: 'Annulée hors délai',
  };
  for (const [status, label] of Object.entries(expected)) {
    check(`${status} → ${label}`, presentation.reservationStatusLabel(status) === label,
      presentation.reservationStatusLabel(status));
  }
  check('un etat inconnu ne montre jamais son code',
    !/[A-Z_]{4,}/.test(presentation.reservationStatusLabel('SOMETHING_NEW')),
    presentation.reservationStatusLabel('SOMETHING_NEW'));
});

scenario('Le montant affiche est celui qu\'on paiera sur place', (check) => {
  // L'espace insecable des milliers est ecrit en clair : la locale du moteur ne
  // decide de rien, ni ici ni sur l'appareil.
  check('7 500 a regler sur place',
    presentation.amountOnSiteLabel(7500) === '7\u00A0500\u00A0FCFA à régler sur place',
    presentation.amountOnSiteLabel(7500));
  check('zero se dit « Gratuit »', presentation.amountOnSiteLabel(0) === 'Gratuit',
    presentation.amountOnSiteLabel(0));
  check('un montant inconnu n\'affiche rien plutot qu\'un zero faux',
    presentation.amountOnSiteLabel(null) === null, String(presentation.amountOnSiteLabel(null)));
});

scenario('Le nombre de personnes, et combien sont deja entrees', (check) => {
  check('trois personnes', presentation.partySizeLabel(3, 0) === '3 personnes',
    presentation.partySizeLabel(3, 0));
  check('une personne, au singulier', presentation.partySizeLabel(1, 0) === '1 personne',
    presentation.partySizeLabel(1, 0));
  check('une entree deja faite', presentation.partySizeLabel(3, 1) === '3 personnes · 1 entrée',
    presentation.partySizeLabel(3, 1));
  check('deux entrees', presentation.partySizeLabel(3, 2) === '3 personnes · 2 entrées',
    presentation.partySizeLabel(3, 2));
});

scenario('La carte montre le nom, le lieu et la couverture de l\'offre', (check) => {
  const card = code('src/components/profile/ReservationCard.tsx');
  check('le nom de l\'offre tient le titre', /reservation\.offer_title/.test(card));
  check('le lieu est affiche', /reservation\.offer_location_name/.test(card));
  check('la couverture vient du media de l\'offre', /offer_cover_media_id/.test(card));
  check('la date passe par le formateur de Douala', /reservationWhen\(/.test(card));
  check('et plus par la locale du telephone',
    !/toLocaleDateString|toLocaleTimeString/.test(card));
});

scenario('Aucun identifiant ni code brut sur la carte', (check) => {
  const card = code('src/components/profile/ReservationCard.tsx');
  check('plus de reference d\'activite', !/Référence activité|Reference activite/.test(card));
  check('plus d\'identifiant de lieu affiche', !/reservation\.place\.id/.test(card));
  check('plus d\'identifiant d\'activite affiche', !/reservation\.activity_id/.test(card));
  check('plus d\'etat de paiement brut', !/payment_status/.test(card));
  check('plus de total en ligne, qui vaut zero', !/reservation\.total_amount/.test(card));
  check('plus de mention du serveur', !/backend/i.test(card));
});

scenario('Le code de reservation vient en second, et plus petit', (check) => {
  const card = read('src/components/profile/ReservationCard.tsx');
  const title = card.indexOf('offer_title');
  const reference = card.indexOf('reservation.reference');
  check('le nom est ecrit avant le code', title !== -1 && reference !== -1 && title < reference);
  check('le code est en petit', /text-xs[^>]*>\s*\{?[^}]*reservation\.reference|reservation\.reference[\s\S]{0,80}text-xs/.test(card)
    || /className="[^"]*text-xs[^"]*"[^>]*>\s*Code [^<]*\{reservation\.reference\}/.test(card));
});

scenario('Les couleurs d\'etat viennent du theme', (check) => {
  const card = read('src/components/profile/ReservationCard.tsx');
  check('plus aucune couleur litterale dans la carte',
    (card.match(/#[0-9A-Fa-f]{6}\b/g) ?? []).length === 0);
  const theme = read('src/constants/theme.ts');
  for (const token of ['warning', 'warningSoft']) {
    const count = (theme.match(new RegExp(`\\b${token}:`, 'g')) ?? []).length;
    check(`le jeton ${token} existe dans les deux themes`, count >= 2, `vu ${count}`);
  }
  const harness = read('scripts/tests/_test_theme_tokens.js');
  check('la dette nommee de cette carte est payee',
    !/ReservationCard\.tsx', 'table/.test(harness));
});

scenario('Les champs de la carte arrivent du serveur, en une requete', (check) => {
  const dtos = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingDtos.java');
  for (const field of ['offerTitle', 'offerLocationName', 'offerCoverMediaId', 'amountDueOnSite', 'checkedInCount']) {
    check(`BookingView porte ${field}`, new RegExp(`\\b${field}[,\\n ]`).test(dtos));
  }
  const repository = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/persistence/BookableOfferRepository.java');
  check('une seule requete porte les trois champs de la carte',
    /findCardFieldsByIds/.test(repository) && /LEFT JOIN LATERAL/.test(repository));
  const service = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/BookingApplicationService.java');
  check('la liste decore la page entiere d\'un coup', /offerCards\(page\.getContent\(\)\)/.test(service));

  const api = code('src/features/profile/profile.api.ts');
  for (const field of ['offerTitle', 'offerLocationName', 'offerCoverMediaId', 'amountDueOnSite', 'checkedInCount']) {
    check(`l'application lit ${field}`, new RegExp(`booking\\.${field}`).test(api));
  }
});

scenario('La carte d\'un billet porte le nom de l\'evenement', (check) => {
  check('un titre connu est rendu tel quel',
    ticketPresentation.ticketEventName('Concert de Charlotte Dipanda') === 'Concert de Charlotte Dipanda');
  check('un titre absent ne montre pas l\'identifiant',
    ticketPresentation.ticketEventName(null) === 'Événement',
    ticketPresentation.ticketEventName(null));
  check('les etats sont accentues',
    ticketPresentation.ticketStatusLabel('VALID') === 'À venir'
    && ticketPresentation.ticketStatusLabel('USED') === 'Utilisé'
    && ticketPresentation.ticketStatusLabel('REFUNDED') === 'Remboursé');
  check('un etat inconnu ne montre jamais son code',
    !/[A-Z_]{4,}/.test(ticketPresentation.ticketStatusLabel('SOMETHING_NEW')),
    ticketPresentation.ticketStatusLabel('SOMETHING_NEW'));

  const card = code('src/components/profile/TicketCard.tsx');
  check('le nom de l\'evenement tient le titre', /ticketEventName\(/.test(card));
  check('plus d\'identifiant d\'evenement affiche', !/Événement : \$\{?ticket\.eventId|\{ticket\.eventId\}/.test(card));
  check('la couverture de l\'evenement est affichee', /eventCoverMediaId/.test(card));
  check('la date est celle de l\'evenement, a l\'heure de Douala', /ticketWhen\(/.test(card));
  check('et plus par Intl', !/Intl\.DateTimeFormat/.test(card));
  check('l\'etiquette de categorie reste en place',
    /ticketCategoryColor\(ticket\.category\)/.test(card) && /ticketCategoryLabel\(ticket\.category\)/.test(card));
  check('en aplat, bords a 12', /borderRadius: 12, backgroundColor: ticketCategoryColor/.test(card));
  check('plus aucune couleur litterale',
    (read('src/components/profile/TicketCard.tsx').match(/#[0-9A-Fa-f]{6}\b/g) ?? []).length === 0);
});

scenario('Le serveur fournit ce que la carte du billet affiche', (check) => {
  const controller = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/UserTicketController.java');
  for (const field of ['eventTitle', 'eventStartsAt', 'eventCoverMediaId']) {
    check(`TicketSummary porte ${field}`, new RegExp(`\\b${field}`).test(controller));
  }
  check('les evenements sont resolus une fois chacun, pas une fois par billet',
    /distinct\(\)/.test(controller) && /toMap|Map<String, /.test(controller));

  const details = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/EventDetailsClient.java');
  check('le client interne rapporte la couverture', /coverMediaId/.test(details));
  const capacity = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/controller/InternalEventCapacityController.java');
  check('event-service la donne', /getCoverMediaId\(\)/.test(capacity));

  const types = code('src/features/ticketing/types.ts');
  for (const field of ['eventTitle', 'eventStartsAt', 'eventCoverMediaId']) {
    check(`le type de l'application porte ${field}`, new RegExp(`\\b${field}`).test(types));
  }
});

runAll();
