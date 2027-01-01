/**
 * H2 1.2 — les quatre états de la billetterie, jamais « aucun billet » pour un
 * billet qui existe.
 *
 * <p>Constat de production : le concert du 29 décembre affichait « Aucun billet
 * disponible » pour un billet GRATUIT avec 500 places libres. Deux défauts
 * superposés :</p>
 * <ol>
 *   <li>côté serveur, la fin de vente par défaut était le DÉBUT de l'événement,
 *       et c'est un instantané — déplacer l'événement ne la rouvrait pas. En
 *       base, la vente était fermée depuis le 23 décembre, une heure après la
 *       création de la configuration ;</li>
 *   <li>côté écran, `availableTypes` rend une liste vide dans quatre situations
 *       très différentes, et les deux écrans les confondaient toutes.</li>
 * </ol>
 *
 * <p>Ce harnais tourne contre la VRAIE règle d'affichage, `ticketing-notice.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_ticketing_states.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const { createRunner } = require('./_test_bootstrap');

const { ticketingNotice } = require(PROJECT_ROOT + '/src/features/ticketing/ticketing-notice.ts');

const { scenario, runAll } = createRunner();

const code = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

const serverCode = (relative) =>
  fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');

const ticket = { id: 't1', name: 'Standard', price: 0, remaining: 500, available: true, category: 'STANDARD' };

scenario('Des billets en vente : aucun message par-dessus', (check) => {
  const notice = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [ticket], salesState: 'ON_SALE' });

  check('l\'état est ON_SALE', notice.state === 'ON_SALE', notice.state);
  check('aucun titre', notice.title === null);
  check('et l\'achat reste ouvert', notice.purchaseBlocked === false);
});

scenario('Les quatre états ont chacun leur message', (check) => {
  const expected = {
    SOLD_OUT: 'Épuisé',
    SALES_CLOSED: 'Ventes terminées',
    SALES_NOT_OPEN: 'Ventes pas encore ouvertes',
    NO_TICKETS: 'Aucun billet proposé',
  };
  for (const [state, title] of Object.entries(expected)) {
    const notice = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [], salesState: state });
    check(`${state} dit « ${title} »`, notice.title === title, String(notice.title));
    check(`${state} a une explication`, typeof notice.message === 'string' && notice.message.length > 10);
    check(`${state} a une icône`, typeof notice.icon === 'string');
    check(`${state} bloque l'achat`, notice.purchaseBlocked === true);
  }
});

scenario('Jamais « aucun billet » pour un billet qui existe', (check) => {
  // Le cas exact du concert du 29 decembre : 500 places libres, vente fermee.
  const closed = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [], salesState: 'SALES_CLOSED' });

  check('le message parle de la vente, pas de l\'absence de billet',
    closed.title === 'Ventes terminées', String(closed.title));
  check('et ne dit pas « aucun billet »', !closed.title.toLowerCase().includes('aucun'));

  const soldOut = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [], salesState: 'SOLD_OUT' });
  check('« épuisé » non plus', !soldOut.title.toLowerCase().includes('aucun'));
});

scenario('Une réponse d\'avant cette version garde l\'ancien comportement', (check) => {
  // `salesState` absent : on ne sait rien de plus qu'avant, donc on ne dit rien
  // de plus qu'avant. Aucun message invente.
  const withTickets = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [ticket] });
  check('avec des billets : rien à dire', withTickets.title === null && withTickets.state === 'ON_SALE');

  const without = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [] });
  check('sans billet : « Aucun billet proposé », comme avant',
    without.state === 'NO_TICKETS' && without.title === 'Aucun billet proposé');

  check('aucune donnée du tout : le même repli', ticketingNotice(null).state === 'NO_TICKETS');
  check('et aucune exception', ticketingNotice(undefined).state === 'NO_TICKETS');
});

scenario('Des billets présents l\'emportent sur un état contradictoire', (check) => {
  // Si le serveur disait SOLD_OUT tout en rendant des billets, ce sont les
  // billets qui comptent : l'ecran ne doit jamais cacher une offre reelle.
  const notice = ticketingNotice({ eventId: 'e', currency: 'XAF', tickets: [ticket], salesState: 'SOLD_OUT' });

  check('l\'achat reste ouvert', notice.purchaseBlocked === false);
  check('et aucun message ne masque la liste', notice.title === null);
});

scenario('Les deux écrans lisent la même règle', (check) => {
  const list = code('src/app/(events)/[id]/tickets.tsx');
  check('l\'écran des billets l\'utilise', list.includes('ticketingNotice(query.data, language)'));
  check('et n\'écrit plus « Aucun billet disponible »', !list.includes('Aucun billet disponible'));

  const detail = code('src/app/(events)/[id].tsx');
  check('la page de l\'événement l\'utilise', detail.includes('ticketingNotice(ticketing, language)'));
  check('et affiche le bloc même sans billet vendable',
    detail.includes("activityKind === 'EVENT' && ticketNotice.title"));

  const rule = code('src/features/ticketing/ticketing-notice.ts');
  check('la règle n\'invente aucune date', !rule.includes('Date.now') && !rule.includes('new Date'));
  check('aucune couleur en dur', !/#[0-9a-fA-F]{3,6}/.test(rule));
});

scenario('Le serveur tranche les quatre états, pas le téléphone', (check) => {
  const service = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketManagementService.java');

  check('les quatre états existent côté serveur',
    ['ON_SALE', 'SOLD_OUT', 'SALES_CLOSED', 'SALES_NOT_OPEN', 'NO_TICKETS']
      .every((state) => service.includes(state)));
  check('la vente court jusqu\'à la fin de l\'événement',
    service.includes('details.endAt()!=null?details.endAt()'));
  check('et une fin après la fin de l\'événement est refusée',
    service.includes("La vente ne peut pas se terminer apres la fin de l'evenement"));

  const controller = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/PublicTicketTypeController.java');
  /*
   * `nameOf(...)` depuis H2 1.4 : un `salesState` nul — impossible du vrai
   * service, mais rendu par une doublure de test — faisait tomber la route
   * publique de la page d'un événement en 500. Le champ est optionnel côté
   * mobile, donc l'absence de nom est préférable à l'absence de page.
   */
  check('la réponse publique porte l\'état', controller.includes('nameOf(service.salesState(eventId))'));
  check('et un état absent ne fait pas tomber la route',
    controller.includes('return state == null ? null : state.name();'));
  check('en ajout de champ, en fin de record',
    /List<TicketTypeResponse> tickets,\s*\n?\s*String salesState\) \{\}/.test(controller));
});

scenario('Les avis suivent la langue', (check) => {
  const data = { salesState: 'SOLD_OUT', tickets: [] };
  check('anglais', ticketingNotice(data, 'en').title === 'Sold out');
  check('retour en français', ticketingNotice(data, 'fr').title === 'Épuisé');
});

runAll();
