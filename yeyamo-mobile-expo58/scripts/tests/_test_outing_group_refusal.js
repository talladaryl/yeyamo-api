/**
 * T2-C 1.2 — C4 : le groupe d'une sortie, et la vraie raison d'un refus.
 *
 * <p><strong>Côté serveur</strong>, `resolveForMember` appelait `reconcile`
 * depuis l'intérieur de son propre `catch` : une exception levée là n'était plus
 * rattrapée et sortait en 500. <strong>Côté mobile</strong>, le même message
 * s'affichait quelle que soit la cause — « Votre participation est confirmée. Le
 * groupe sera accessible dès sa préparation terminée. » — avec un bouton
 * « Réessayer ». Or un 403 veut dire que le compte n'est PAS participant : la
 * participation n'est donc pas confirmée, et réessayer ne change rien.</p>
 *
 * Exécution :  node scripts/tests/_test_outing_group_refusal.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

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

scenario('Le mobile dit la vraie raison du refus', (check) => {
  const screen = code('src/app/(events)/[id].tsx');
  check('un 403 est reconnu', /status === 403\) return 'not-member'/.test(screen));
  check('et se lit « Rejoignez la sortie »', /Rejoignez la sortie pour accéder au groupe/.test(screen));
  check('une indisponibilité est distincte', /isServiceUnavailable\(outingGroup\.error\)/.test(screen));
  check('le message de préparation subsiste pour le 404',
    /Votre participation est confirmée\. Le groupe sera accessible/.test(screen));
  check('« Réessayer » disparaît quand il ne peut rien changer',
    /outingGroupRefusal === 'not-member' \? null : <TouchableOpacity onPress=\{\(\) => void outingGroup\.refetch/.test(screen));
});

scenario('Aucune exception ne sort du chemin de réconciliation', (check) => {
  const service = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/application/OutingGroupAccessService.java');
  check('la réconciliation est elle-même gardée', /reconcileSafely\(actorId, outingId, link\)/.test(service));
  check('elle absorbe tout échec', /catch \(RuntimeException failure\)[\s\S]{0,260}return null;/.test(service));
  check('un refus de messagerie est relancé tel quel', /original instanceof MessagingException\) return original/.test(service));
  check('une panne devient GROUP_UNAVAILABLE', /new MessagingException\("GROUP_UNAVAILABLE"/.test(service));
  check('et la cause réelle reste journalisée', /event=OUTING_GROUP_ACCESS_FAILED/.test(service));

  const handler = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/infrastructure/web/ApiExceptionHandler.java');
  check('GROUP_UNAVAILABLE est rendu 503', /"GROUP_UNAVAILABLE" -> HttpStatus\.SERVICE_UNAVAILABLE/.test(handler));
});

scenario('La billetterie d\'un événement sans billets répond 200 et non 500', (check) => {
  const service = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketManagementService.java');
  const method = service.slice(service.indexOf('typesForPartnerEvent(String event,String partner){'));
  const body = method.slice(0, method.indexOf('\n }'));
  check('plus de orElseThrow sur cette route', !/findByEventId\(event\)\.orElseThrow\(\)/.test(body));
  check('une liste vide quand il n\'y a pas de billetterie', /if\(c==null\)return List\.of\(\);/.test(body));
  check('le refus reste lu avant la liste', body.indexOf('SecurityException') < body.indexOf('findBySaleConfigurationId'));

  const handler = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/TicketBusinessExceptionHandler.java');
  check('un refus de droit est rendu 403', /SecurityException\.class[\s\S]{0,400}HttpStatus\.FORBIDDEN/.test(handler));
  check('une ressource absente est rendue 404', /NoSuchElementException\.class[\s\S]{0,400}HttpStatus\.NOT_FOUND/.test(handler));
  check('le message rendu ne nomme ni partenaire ni événement',
    /Vous n'avez pas l'autorisation d'accéder à cette billetterie\./.test(handler));
});

scenario('PENDING_REVIEW est le seul statut d\'attente écrit', (check) => {
  const statuses = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/enums/EventStatus.java');
  check('l\'alias existe toujours pour la lecture', /\bPENDING,/.test(statuses));
  check('la canonisation est écrite une seule fois', /this == PENDING \? PENDING_REVIEW : this/.test(statuses));
  check('une seule lecture pour les deux', /this == PENDING \|\| this == PENDING_REVIEW/.test(statuses));

  const service = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java');
  check('la création n\'écrit plus l\'alias', !/: EventStatus\.PENDING\)/.test(service));
  check('la garde de publication passe par la lecture unique', /!event\.getStatus\(\)\.isAwaitingReview\(\)/.test(service));

  const admin = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/AdminEventService.java');
  check('une demande d\'administration est canonisée', /EventStatus target=requested\.canonical\(\)/.test(admin));
});

runAll();
