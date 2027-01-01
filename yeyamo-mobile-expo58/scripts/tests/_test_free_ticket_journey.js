/**
 * T2-C 3 — Le parcours du billet gratuit, de bout en bout.
 *
 * <p><strong>Le constat.</strong> La production ne compte aucun billet émis et
 * aucun scan : le parcours n'a jamais fonctionné. Côté application, « Obtenir un
 * billet » n'existait pas — chaque type de billet portait son propre bouton
 * « Participer », qui ouvrait l'écran de paiement avec une quantité de 1. Aucune
 * feuille ne montrait les catégories, leur prix, leurs places restantes ni le
 * total ; et un billet gratuit, qui n'a rien à payer, passait quand même par
 * l'écran de paiement. À la confirmation, un billet gratuit ne déclenchait
 * strictement rien (`if (free) return;`).</p>
 *
 * Exécution :  node scripts/tests/_test_free_ticket_journey.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const {
  TICKET_CATEGORIES,
  resolveTicketCategory,
  ticketCategoryLabel,
  ticketCategoryColor,
  ticketCategoryRank,
} = require(PROJECT_ROOT + '/src/features/ticketing/ticket-category.ts');

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')).replace(/\r\n/g, '\n');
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

scenario('Les cinq catégories, dans l\'ordre et avec leurs libellés', (check) => {
  check('cinq, du niveau d\'entrée au plus élevé',
    TICKET_CATEGORIES.join(',') === 'STANDARD,CLASSIQUE,PREMIUM,VIP,VVIP');
  check('les libellés affichés sont exacts',
    ['Standard', 'Classique', 'Premium', 'VIP', 'VVIP']
      .every((label, index) => ticketCategoryLabel(TICKET_CATEGORIES[index]) === label));
  check('STANDARD est bien le niveau d\'entrée', ticketCategoryRank('STANDARD') === 0);
  check('VVIP le plus élevé', ticketCategoryRank('VVIP') === 4);
  // Le seul type de billet en production porte un code libre.
  check('un code libre retombe sur Standard',
    resolveTicketCategory('CONCERT_TIAKOLA') === 'STANDARD' && ticketCategoryLabel('CONCERT_TIAKOLA') === 'Standard');
  check('un code absent aussi', resolveTicketCategory(null) === 'STANDARD');
  check('une couleur plate distincte par catégorie',
    new Set(TICKET_CATEGORIES.map(ticketCategoryColor)).size === 5);
  check('aucun dégradé : des aplats hexadécimaux',
    TICKET_CATEGORIES.every((kind) => /^#[0-9A-F]{6}$/i.test(ticketCategoryColor(kind))));
});

scenario('La feuille de sélection montre ce qu\'il faut décider', (check) => {
  const sheet = code('src/components/tickets/TicketSelectionSheet.tsx');
  check('les catégories disponibles seulement', /type\.available && type\.remaining > 0/.test(sheet));
  check('triées du niveau d\'entrée au plus élevé', /ticketCategoryRank\(left\.name\) - ticketCategoryRank\(right\.name\)/.test(sheet));
  check('le prix, ou « Gratuit »', sheet.includes("type.price === 0 ? t('common.free')") && phrase(sheet, 'common.free'));
  check('les places restantes', phrase(sheet, 'tickets.remaining') && sheet.includes('count: type.remaining'));
  check('une quantité bornée par les deux limites',
    /Math\.min\(selected\.remaining, remainingForPerson\)/.test(sheet));
  check('le maximum par personne est annoncé', phrase(sheet, 'tickets.maxPerPerson') && sheet.includes('count: maxPerPerson'));
  check('le total est affiché', sheet.includes('formatAmount(total, language)') && sheet.includes('formatNumber(total, language)} ${currency}'));
  check('un total nul le dit explicitement', phrase(sheet, 'tickets.noPaymentAsked') && FR.tickets.noPaymentAsked === 'Aucun paiement ne vous sera demandé.');
  check('le refus du serveur s\'affiche dans la feuille', /refusal \? <Text[\s\S]{0,120}refusal\.message/.test(sheet));
  check('bords à 12 au minimum', !/rounded-(?:none|sm|md)\b/.test(sheet));
});

scenario('La confirmation n\'ouvre aucun paiement pour un total nul', (check) => {
  const screen = code('src/app/(events)/[id].tsx');
  check('un billet gratuit est obtenu sans quitter l\'écran',
    /if \(chosen\.price > 0\)[\s\S]{0,260}checkout/.test(screen));
  check('la commande part directement', /createTicketOrder\.mutateAsync\(\{ ticketTypeId, quantity \}\)/.test(screen));
  check('aucun moyen de paiement n\'est transmis',
    !/mutateAsync\(\{ ticketTypeId, quantity, operator/.test(screen));
  check('la liste des billets est rafraîchie, et elle seule',
    /invalidateQueries\(\{ queryKey: \[\.\.\.ticketingKeys\.all, 'mine'\] \}\)/.test(screen));
  check('un refus laisse la feuille ouverte', /\} catch \{/.test(screen));
});

scenario('La modale « Billet obtenu » est plate et offre deux actions', (check) => {
  const screen = code('src/app/(events)/[id].tsx');
  check('le titre exact', phrase(screen, 'tickets.received') && screen.includes('count: obtainedCount') && FR.tickets.received.one === 'Billet obtenu' && FR.tickets.received.other === 'Billets obtenus');
  check('« Voir mon billet » mène à Mes billets', /router\.push\('\/\(profile\)\/tickets'\)/.test(screen));
  check('« Fermer » existe', screen.includes("accessibilityLabel={t('common.close')}") && phrase(screen, 'common.close'));
  check('aucun dégradé dans la modale', !/LinearGradient/.test(screen));
  check('elle ne s\'ouvre que sur un billet réellement obtenu', /visible=\{obtainedCount > 0\}/.test(screen));
});

scenario('« Mes billets » a deux onglets', (check) => {
  const tickets = code('src/app/(profile)/tickets.tsx');
  check('« Actifs » et « Passés »', /const TABS = \['active', 'past'\] as const;/.test(tickets));
  check('« Actifs » demande VALID au serveur', /active: 'VALID'/.test(tickets));
  check('un billet utilisé rejoint « Passés »', /PAST: TicketStatus\[\] = \['USED'/.test(tickets));
  check('l\'onglet actif est celui par défaut', /useState<\(typeof TABS\)\[number\]>\('active'\)/.test(tickets));
  check('l\'état vide dit lequel des deux est vide', /tab === 'active' \? 'Aucun billet actif' : 'Aucun billet passé'/.test(tickets));
});

scenario('Le serveur refuse ce qu\'il doit refuser', (check) => {
  const handler = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/TicketBusinessExceptionHandler.java');
  check('épuisé → 409 TICKETS_SOLD_OUT',
    /InsufficientInventoryException\.class[\s\S]{0,300}"TICKETS_SOLD_OUT"/.test(handler));
  check('maximum par personne → 409 TICKET_MAX_PER_BUYER',
    /MaxTicketsPerBuyerException\.class[\s\S]{0,300}"TICKET_MAX_PER_BUYER"/.test(handler));
  check('et il porte la limite', /"maximum", exception\.getMaximum\(\)/.test(handler));
  check('événement terminé → 409 EVENT_CLOSED',
    /EventClosedException\.class[\s\S]{0,300}"EVENT_CLOSED"/.test(handler));

  const inventory = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/InventoryService.java');
  check('la fermeture est vérifiée avant toute écriture',
    inventory.indexOf('requireOpenEvent(request.eventId());') < inventory.indexOf('MaxTicketsPerBuyerException('));
  check('un event-service muet refuse au lieu d\'émettre',
    /if \(eventDetails == null\) return;[\s\S]{0,160}eventDetails\.require\(eventId\)\.endAt\(\)/.test(inventory));

  const repository = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/persistence/SpringTicketTypeRepository.java');
  check('la dernière place est protégée par un verrou pessimiste',
    /@Lock\(LockModeType\.PESSIMISTIC_WRITE\)[\s\S]{0,160}findByIdForUpdate/.test(repository));

  const orders = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/OrderService.java');
  check('un total nul ne lit ni opérateur ni numéro',
    /String operator = free \? null :/.test(orders) && /String phoneNumber = free \? null :/.test(orders));
  check('et ne publie aucune demande de paiement',
    orders.indexOf('issuanceService.issueTickets(order.getId());') < orders.indexOf('publishPaymentRequested('));
});

scenario('L\'étiquette de catégorie apparaît aux quatre endroits', (check) => {
  // T2-C 4.4 : sélection, billet, « Mes billets », écran de contrôle.
  const sheet = code('src/components/tickets/TicketSelectionSheet.tsx');
  check('sur la sélection', /ticketCategoryColor\(type\.name\)/.test(sheet) && /ticketCategoryLabel\(type\.name\)/.test(sheet));

  const card = code('src/components/profile/TicketCard.tsx');
  check('sur la carte de « Mes billets »',
    /ticketCategoryColor\(ticket\.category\)/.test(card) && /ticketCategoryLabel\(ticket\.category\)/.test(card));
  check('en aplat, bords à 12', /borderRadius: 12, backgroundColor: ticketCategoryColor/.test(card));

  const scans = code('src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx');
  check('sur l\'écran de contrôle', /categoryV0V1.*ticketCategoryLabel\(response\.category\)/.test(scans));

  const sheetPartner = code('src/components/partner-events/TicketTypeSheet.tsx');
  check('et à la création, pour choisir', /TICKET_CATEGORIES\.map\(\(value\)/.test(sheetPartner));
});

scenario('Le partenaire choisit une catégorie, au plus une fois', (check) => {
  const sheet = code('src/components/partner-events/TicketTypeSheet.tsx');
  check('les cinq catégories sont proposées', /TICKET_CATEGORIES\.map/.test(sheet));
  check('celles déjà définies sont grisées',
    /const taken = initial\?\.category !== value && takenCategories\.includes\(value\)/.test(sheet));
  check('et non sélectionnables', /disabled=\{taken\}/.test(sheet));
  check('le doublon est refusé avant l\'envoi',
    /const categoryValid = initial\?\.category === category \|\| !takenCategories\.includes\(category\)/.test(sheet));
  check('la catégorie part avec le type', /\n      category,\n    \}\);/.test(sheet));
  check('une pré-sélection qui ne propose jamais un doublon', /firstFreeCategory\(/.test(sheet));

  // Le prix reste a zero tant que les paiements sont fermes : regle CP 4.1,
  // inchangee, annoncee avant la saisie.
  check('« Billets payants bientôt disponibles » est dit', /Billets payants bientôt disponibles/.test(sheet));
  check('le prix n\'est pas modifiable', /disabled=\{!fees\.paidTicketsEnabled\}/.test(sheet));

  const create = code('src/app/(partner-dashboard)/events/create.tsx');
  check('les catégories prises sont transmises', /takenCategories=\{\(ticketTypes\.data \?\? \[\]\)\.map\(\(type\) => type\.category\)\}/.test(create));
});

runAll();
