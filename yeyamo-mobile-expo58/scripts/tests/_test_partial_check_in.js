/**
 * F3.2 — l'entree PARTIELLE, cote application.
 *
 * <p><strong>Le constat.</strong> L'ecran de controle envoyait
 * {@code POST /bookings/check-in} avec le seul jeton, sans cle de tentative :
 * deux lectures du meme QR pendant l'aller-retour -- ce que fait une camera qui
 * relit le code -- passaient pour deux gestes. Et un groupe de trois qui
 * arrivait en deux fois ne pouvait pas etre traite : la reservation basculait
 * entierement a la premiere lecture. Enfin, le compteur de l'en-tete ajoutait 1
 * par scan, donc un groupe de trois y comptait pour une personne.</p>
 *
 * Execution :  node scripts/tests/_test_partial_check_in.js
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

const detail = require(PROJECT_ROOT + '/src/features/partner-offers/check-in-detail.ts');
const ticketing = require(PROJECT_ROOT + '/src/features/ticketing/ticket-presentation.ts');

scenario('La phrase de l\'ecran dit qui est entre et qui reste', (check) => {
  check('personne encore entree',
    detail.checkInDetail(3, 0, 3) === '3 personnes · 3 restantes',
    String(detail.checkInDetail(3, 0, 3)));
  check('une entree, deux restantes',
    detail.checkInDetail(3, 1, 2) === '3 personnes · 1 entrée · 2 restantes',
    String(detail.checkInDetail(3, 1, 2)));
  check('la derniere restante est au singulier',
    detail.checkInDetail(3, 2, 1) === '3 personnes · 2 entrées · 1 restante',
    String(detail.checkInDetail(3, 2, 1)));
  check('tout le monde est entre : plus de reste annonce',
    detail.checkInDetail(3, 3, 0) === '3 personnes · 3 entrées',
    String(detail.checkInDetail(3, 3, 0)));
  check('sans effectif, aucune phrase plutot qu\'une phrase a trous',
    detail.checkInDetail(null, null, null) === null);
});

scenario('Le compteur de session ajoute les vraies entrees', (check) => {
  check('un groupe de trois compte pour trois', detail.enteredByThisScan(3) === 3);
  check('une personne compte pour une', detail.enteredByThisScan(1) === 1);
  // Un serveur d'avant F3.2 ne rend pas ce nombre : on retombe sur l'ancien
  // comportement, jamais sur zero, qui ferait disparaitre l'entree du compteur.
  check('un serveur muet retombe sur 1', detail.enteredByThisScan(null) === 1);
  check('une valeur absurde ne retire rien', detail.enteredByThisScan(-4) === 1);
});

scenario('Le selecteur propose « tout le groupe » et 1 a 5', (check) => {
  check('six choix', detail.CHECK_IN_PARTY_CHOICES.length === 6);
  check('le premier fait entrer tout le groupe', detail.CHECK_IN_PARTY_CHOICES[0] === null);
  check('son libelle le dit', detail.partyChoiceLabel(null) === 'Tout le groupe');
  check('un, au singulier', detail.partyChoiceLabel(1) === '1 personne');
  check('deux, au pluriel', detail.partyChoiceLabel(2) === '2 personnes');
});

scenario('L\'ecran envoie la cle de tentative et le nombre', (check) => {
  const api = code('src/features/partner-offers/participants.api.ts');
  check('l\'en-tete part avec l\'appel', /'Idempotency-Key': idempotencyKey/.test(api));
  check('le nombre aussi', /\{ token, slotId, people \}/.test(api));
  check('une cle est produite par defaut', /createIdempotencyKey\(\)/.test(api));

  const screen = code('src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx');
  check('une cle NEUVE par geste, pas une par QR',
    /participantsApi\.checkIn\(token, slotId, party, createIdempotencyKey\(\)\)/.test(screen));
  check('le choix du nombre est offert', /onPress=\{changeParty\}/.test(screen));
  check('la phrase vient du module verifie', /checkInDetail\(outcome\.partySize, outcome\.checkedInCount, outcome\.remaining\)/.test(screen));
  check('le compteur ajoute les vraies entrees',
    /setCheckedInCount\(\(count\) => count \+ enteredByThisScan\(outcome\.entered\)\)/.test(screen));
  check('le refus de cle manquante est affichable', /IDEMPOTENCY_KEY_REQUIRED/.test(screen));
});

scenario('Le serveur compte ce qui vient d\'entrer', (check) => {
  const service = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/application/OfferBookingService.java');
  check('le resultat porte le nombre de ce scan', /Integer entered\)/.test(service));
  check('le scan reussi le remplit', /CheckInResult\.of\("CHECKED_IN", booking, entering\)/.test(service));
  check('le rejeu rend le meme nombre',
    /CheckInResult\.of\("CHECKED_IN", booking, replayed\.get\(\)\.getPeople\(\)\)/.test(service));
  check('la cle reste obligatoire', /IDEMPOTENCY_KEY_REQUIRED/.test(service));

  const controller = serverCode('booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/web/OfferBookingController.java');
  check('la route exige l\'en-tete',
    /@RequestHeader\("Idempotency-Key"\)/.test(controller) && !/@RequestHeader\("Idempotency-Key", required = false\)/.test(controller));
  check('et accepte un nombre minore a 1',
    /constraints\.Min\(1\) Integer people/.test(controller));

  const types = code('src/features/partner-offers/partner-offers.types.ts');
  for (const field of ['checkedInCount', 'remaining', 'entered']) {
    check(`le type de l'application porte ${field}`, new RegExp(`\\b${field}\\?`).test(types));
  }
});

scenario('« Billet 2 sur 3 »', (check) => {
  check('la deuxieme place de trois', ticketing.seatLabel(2, 3) === 'Billet 2 sur 3');
  check('un billet seul n\'affiche rien', ticketing.seatLabel(1, 1) === null);
  check('un rang absent n\'affiche rien', ticketing.seatLabel(null, 3) === null);
  check('un rang hors bornes n\'affiche rien', ticketing.seatLabel(4, 3) === null);

  const screen = code('src/app/(profile)/ticket/[id].tsx');
  check('l\'ecran du billet l\'affiche', /seatLabel\(ticket\?\.seatIndex, ticket\?\.orderSize\)/.test(screen));
  check('plus d\'identifiant d\'evenement en titre', !/Événement \$\{ticket\.eventId\}/.test(screen));
  check('la seance est datee a l\'heure de Douala', /ticketWhen\(/.test(screen));
  check('et plus par la locale du telephone', !/toLocaleDateString/.test(screen));

  const service = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketIssuanceService.java');
  check('le rang est deduit, pas stocke', /seatOf\(TicketEntity ticket\)/.test(service));
  check('l\'ordre d\'emission le fixe', /findByOrderIdOrderByCreatedAtAsc/.test(service));
  check('un numero de serie departage deux emissions simultanees',
    /thenComparing\(TicketEntity::getSerialNumber/.test(service));

  const controller = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/UserTicketController.java');
  check('le detail porte le rang et la taille', /Integer seatIndex, Integer orderSize/.test(controller));
  check('une commande d\'un seul billet ne rend aucun rang',
    /seat\[0\] == 0 \? null : seat\[0\]/.test(controller));
});

runAll();
