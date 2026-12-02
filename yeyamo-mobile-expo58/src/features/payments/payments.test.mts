/**
 * Test de `payments.ts` (R2 lot B), sous `node` seul.
 *
 *   node --experimental-strip-types src/features/payments/payments.test.mts
 *
 * Ce depot n'a ni Jest ni Vitest, et R2 n'autorise aucune dependance nouvelle.
 * `payments.ts` n'important rien, il tourne tel quel sous Node.
 */

import assert from 'node:assert/strict';

import {
  PAID_TICKETS_DISABLED_CODE,
  PAYMENTS_CLOSED_NOTICE,
  PAYMENTS_DISABLED_CODE,
  artworkOrdersAllowed,
  buyerAmountDue,
  paidTicketsAllowed,
  paymentsClosedNotice,
} from './payments.ts';

let checks = 0;
const check = (label: string, run: () => void) => {
  run();
  checks += 1;
  void label;
};

// ---- buyerAmountDue ------------------------------------------------------

check('paiements fermes : le montant tombe a zero, quel que soit le prix', () => {
  assert.equal(buyerAmountDue(15_000, false), 0);
  assert.equal(buyerAmountDue(100, false), 0);
});

check('paiements ouverts : le montant passe tel quel', () => {
  assert.equal(buyerAmountDue(15_000, true), 15_000);
});

check('un montant absurde est ramene a zero plutot que presente a payer', () => {
  assert.equal(buyerAmountDue(Number.NaN, true), 0);
  assert.equal(buyerAmountDue(Number.POSITIVE_INFINITY, true), 0);
  assert.equal(buyerAmountDue(-500, true), 0);
  assert.equal(buyerAmountDue(0, true), 0);
});

// ---- Les trois parcours --------------------------------------------------

check('billets payants : fermes quand les paiements le sont', () => {
  assert.equal(paidTicketsAllowed(false), false);
  assert.equal(paidTicketsAllowed(true), true);
});

check('commandes d’oeuvres : fermees quand les paiements le sont', () => {
  assert.equal(artworkOrdersAllowed(false), false);
  assert.equal(artworkOrdersAllowed(true), true);
});

// ---- Les messages --------------------------------------------------------

check('paiements ouverts : aucun message pour aucun sujet', () => {
  for (const topic of Object.keys(PAYMENTS_CLOSED_NOTICE) as (keyof typeof PAYMENTS_CLOSED_NOTICE)[]) {
    assert.equal(paymentsClosedNotice(topic, true), null);
  }
});

check('paiements fermes : chaque sujet a sa phrase', () => {
  assert.equal(paymentsClosedNotice('offer', false), PAYMENTS_CLOSED_NOTICE.offer);
  assert.equal(paymentsClosedNotice('paidTicket', false), PAYMENTS_CLOSED_NOTICE.paidTicket);
  assert.equal(paymentsClosedNotice('artworkOrder', false), PAYMENTS_CLOSED_NOTICE.artworkOrder);
  assert.equal(paymentsClosedNotice('partnerFinance', false), PAYMENTS_CLOSED_NOTICE.partnerFinance);
});

check('le message de l’offre dit ce qui est POSSIBLE, pas seulement ce qui ne l’est pas', () => {
  // Un message qui ne dit pas quoi faire ensuite laisse l'utilisateur bloque.
  assert.ok(PAYMENTS_CLOSED_NOTICE.offer.includes('sans acompte'));
  assert.ok(PAYMENTS_CLOSED_NOTICE.paidTicket.includes('gratuits'));
});

check('aucun message ne promet de date', () => {
  // « bientot » tient, « en janvier » engage.
  const months = /janvier|fevrier|février|mars|avril|mai|juin|juillet|aout|août|septembre|octobre|novembre|decembre|décembre|202\d/i;
  for (const sentence of Object.values(PAYMENTS_CLOSED_NOTICE)) {
    assert.equal(months.test(sentence), false, `date promise dans : ${sentence}`);
  }
});

// ---- Les codes d'erreur du serveur ---------------------------------------

check('les deux codes sont ceux que le serveur renvoie', () => {
  assert.equal(PAYMENTS_DISABLED_CODE, 'PAYMENTS_DISABLED');
  assert.equal(PAID_TICKETS_DISABLED_CODE, 'PAID_TICKETS_DISABLED');
});

console.log(`paiements fermes en V1 (R2 lot B): PASS (${checks} verifications)`);
