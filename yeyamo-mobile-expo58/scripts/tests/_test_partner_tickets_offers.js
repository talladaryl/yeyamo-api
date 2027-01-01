/**
 * CP 4 — billets gratuits et offres, côté application.
 *
 * <p>Constats de Daryl : ajouter un type de billet répondait « Service
 * momentanément indisponible », et créer une offre « indisponible pour cette
 * version de l'application ».</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li><strong>Billet</strong> : le message vient du repli du disjoncteur de la
 *       passerelle (`FallbackController`, 503 `SERVICE_UNAVAILABLE`) — la requête
 *       n'atteignait pas ticket-service. Et le formulaire proposait un billet
 *       PAYANT par défaut, que la V1 refuse.</li>
 *   <li><strong>Offre</strong> : `(partner)/choice` ouvrait `(partner)/offer`,
 *       une maquette qui n'appelait aucune API et refusait de publier hors
 *       démonstration. Le vrai écran existait déjà — « Créer un événement »
 *       avait été migré, « Créer une offre » avait été oublié.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_partner_tickets_offers.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { partnerShare, DEFAULT_FEE_SCHEDULE } =
  require(PROJECT_ROOT + '/src/features/partner-shared/fees.ts');
const { buyerAmountDue, paidTicketsAllowed, PAID_TICKETS_DISABLED_CODE } =
  require(PROJECT_ROOT + '/src/features/payments/payments.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8'));
}

// ---------------------------------------------------------------------------
// 4.1 — le billet gratuit
// ---------------------------------------------------------------------------

scenario('Le formulaire propose un billet GRATUIT par défaut', (check) => {
  const sheet = read('src/components/partner-events/TicketTypeSheet.tsx');
  check('en création, la bascule « Gratuit » est active',
    sheet.includes('setFree(initial ? initial.price === 0 : true)'));
  check('en modification, le type garde son propre prix',
    sheet.includes('initial ? initial.price === 0'));
  check('la bascule payante est fermée tant que le serveur ne vend pas',
    sheet.includes('disabled={!fees.paidTicketsEnabled}'));
  check('la règle est annoncée AVANT la saisie',
    sheet.includes('Billets payants bientôt disponibles'));
  check('et elle dit ce qui marche : réservation et QR code',
    sheet.includes('reçoit') && sheet.includes('QR code'));
  check('aucune émoji dans l\'encart',
    !/[\u{1F300}-\u{1FAFF}]/u.test(sheet));
});

scenario('L\'écran ne devine rien : c\'est le serveur qui dit s\'il vend', (check) => {
  const api = read('src/features/partner-events/ticket-types.api.ts');
  check('le drapeau est lu de GET /tickets/fees',
    api.includes('paidTicketsEnabled: fees.paidTicketsEnabled === true'));
  check('et il est facultatif : un serveur antérieur ne le porte pas',
    /paidTicketsEnabled\?: boolean;/.test(api));

  check('le repli hors ligne ne vend pas', DEFAULT_FEE_SCHEDULE.paidTicketsEnabled === false);

  // Aucun drapeau de plus dans l'application : rien a reconstruire le jour ou
  // les paiements s'ouvrent.
  const features = read('src/config/features.ts');
  check('aucun EXPO_PUBLIC_ n\'a été ajouté pour cela',
    !features.includes('PAID_TICKET') && !features.includes('PAYMENTS'));
});

scenario('Le refus du serveur a enfin une phrase française', (check) => {
  const codes = read('src/services/api/server-error-codes.ts');
  const messages = require('./_i18n_phrase').FR.errors.server;
  check('PAID_TICKETS_UNAVAILABLE est un code connu', codes.includes("'PAID_TICKETS_UNAVAILABLE'"));
  check('il est traduit, et dit quoi faire',
    /Billets payants bientôt disponibles.*prix 0/.test(messages.PAID_TICKETS_UNAVAILABLE));
  check('il reste distinct du refus à l\'ACHAT',
    Boolean(messages.PAID_TICKETS_DISABLED) && codes.includes("'PAID_TICKETS_DISABLED'"));
});

scenario('Le barème n\'a pas bougé : la part du partenaire est inchangée', (check) => {
  // Le drapeau ajoute ne doit rien changer au calcul existant.
  check('100 FCFA laissent 95', partnerShare(100, DEFAULT_FEE_SCHEDULE) === 95);
  check('2 500 FCFA laissent 2 387', partnerShare(2500, DEFAULT_FEE_SCHEDULE) === 2387);
  check('un billet gratuit ne rapporte rien', partnerShare(0, DEFAULT_FEE_SCHEDULE) === 0);
  check('la commission totale vaut toujours 4,5 %', DEFAULT_FEE_SCHEDULE.totalDeductedRate === 0.045);
  check('le minimum payant vaut toujours 100', DEFAULT_FEE_SCHEDULE.minimumPaidPrice === 100);
});

scenario('La billetterie gratuite reste ouverte, la payante reste fermée', (check) => {
  check('aucun billet payant ne se vend en V1', paidTicketsAllowed(false) === false);
  check('et le jour où les paiements s\'ouvrent, oui', paidTicketsAllowed(true) === true);
  check('le refus à l\'achat garde son code d\'origine',
    PAID_TICKETS_DISABLED_CODE === 'PAID_TICKETS_DISABLED');
  // Un billet gratuit ne passe jamais par ce garde : son montant dû est nul.
  check('un billet gratuit ne doit rien', buyerAmountDue(0, false) === 0);
});

// ---------------------------------------------------------------------------
// 4.2 — l'offre
// ---------------------------------------------------------------------------

scenario('« Créer une offre » ouvre le VRAI écran', (check) => {
  const choice = read('src/app/(partner)/choice.tsx');
  check('le menu partenaire pointe sur l\'écran branché au serveur',
    choice.includes("offer: '/(partner-dashboard)/offers/create'"));
  check('il ne pointe plus sur la maquette',
    !/offer: '\/\(partner\)\/offer'/.test(choice));
  check('« Créer un événement » pointe toujours au même endroit',
    choice.includes("event: '/(partner-dashboard)/events/create'"));

  const legacy = read('src/app/(partner)/offer.tsx');
  check('l\'ancienne maquette redirige, au lieu de refuser',
    legacy.includes('<Redirect href="/(partner-dashboard)/offers/create" />'));
  check('et son message de refus a disparu',
    !legacy.includes('n’est pas disponible dans cette version'));
  check('un lien profond vers l\'ancienne adresse mène donc à l\'écran qui marche',
    legacy.includes('Redirect'));

  const real = read('src/app/(partner-dashboard)/offers/create.tsx');
  check('le vrai écran appelle bien le serveur', real.includes('useCreateOffer'));
});

scenario('Réserver une offre ne prélève RIEN, et c\'était déjà le cas', (check) => {
  // R2 lot B : `PaymentsPolicy.amountDue` rend zéro quand les paiements sont
  // fermés, des DEUX côtés. Une offre payante est donc créée et visible, et sa
  // réservation est confirmée sans acompte, avec son QR. Rien à corriger ici :
  // refuser la réservation serait une régression de cette décision.
  check('aucun acompte sur une offre payante', buyerAmountDue(5000, false) === 0);
  check('ni sur une offre gratuite', buyerAmountDue(0, false) === 0);
  check('le jour où les paiements s\'ouvrent, le montant brut est dû',
    buyerAmountDue(5000, true) === 5000);
  check('un montant absurde ne devient jamais un prélèvement',
    buyerAmountDue(-10, true) === 0 && buyerAmountDue(Number.NaN, true) === 0);
});

runAll();
