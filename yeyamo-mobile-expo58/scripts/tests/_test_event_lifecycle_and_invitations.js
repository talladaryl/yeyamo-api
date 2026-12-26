/**
 * T2-D 5 — les deux points ouverts de T2-C.
 *
 * <p><strong>5.1 — inviter sans compte.</strong> `StaffInvitationService`
 * refusait l'invitation quand aucun compte ne portait l'adresse
 * (404 `STAFF_ACCOUNT_NOT_FOUND`). Deux conséquences : un organisateur ne
 * pouvait pas inviter son équipe avant qu'elle s'inscrive, et la réponse DISAIT
 * à qui la demandait si une adresse a un compte YeYamo — une série d'adresses
 * donnait la liste des comptes, malgré la limite de vingt recherches par heure.</p>
 *
 * <p><strong>5.2 — mise à jour et annulation.</strong> content-service publiait
 * la publication automatique à `event.published`, puis ne la regardait plus
 * jamais : un événement renommé gardait son ancien titre dans le fil, et un
 * événement ANNULÉ y restait comme s'il allait avoir lieu, bouton d'action
 * compris.</p>
 *
 * Execution :  node scripts/tests/_test_event_lifecycle_and_invitations.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const { createRunner } = require('./_test_bootstrap');

const {
  postReferenceCard,
  CANCELLED_EVENT_LABEL,
} = require(PROJECT_ROOT + '/src/features/post/post-reference.ts');

const { scenario, runAll } = createRunner();

const read = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

const code = (relative) =>
  read(relative)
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

const readServer = (relative) =>
  fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

// ---- 5.2, la carte : une règle pure, éprouvée telle quelle ----------------

scenario('Un événement annulé : la carte le dit et n\'ouvre plus rien', (check) => {
  const cancelled = postReferenceCard({
    referenceType: 'EVENT',
    referenceId: '11111111-1111-4111-8111-111111111111',
    referenceTitle: 'Concert au Palais',
    referenceState: 'CANCELLED',
  });

  check('la carte existe toujours', cancelled !== null);
  check('elle dit « Événement annulé »',
    cancelled.unavailableLabel === CANCELLED_EVENT_LABEL, String(cancelled.unavailableLabel));
  check('elle est marquée annulée', cancelled.cancelled === true);
  check('et elle n\'ouvre rien', cancelled.href === null);
  check('ses actions sont désactivées', cancelled.unavailable === true);
});

scenario('Un événement actif n\'est pas touché', (check) => {
  for (const state of [undefined, null, 'ACTIVE']) {
    const card = postReferenceCard({
      referenceType: 'EVENT',
      referenceId: '11111111-1111-4111-8111-111111111111',
      referenceTitle: 'Concert au Palais',
      referenceState: state,
    });
    check(`${String(state)} : la carte ouvre bien l'événement`, card.href !== null, String(card.href));
    check(`${String(state)} : elle n'est pas marquée annulée`, card.cancelled === false);
    check(`${String(state)} : son libellé d'indisponibilité reste le libellé général`,
      card.unavailableLabel === 'Contenu indisponible');
  }
});

scenario('Un élément introuvable garde son propre message', (check) => {
  // Annulé et introuvable sont deux choses differentes : le message ne doit pas
  // dire « annule » pour un element dont on ne sait rien.
  const missing = postReferenceCard({ referenceType: 'EVENT', referenceId: null });

  check('il reste « Contenu indisponible »',
    missing.unavailableLabel === 'Contenu indisponible', String(missing.unavailableLabel));
  check('et il n\'est pas marqué annulé', missing.cancelled === false);
});

scenario('Les deux écrans passent l\'état à la carte', (check) => {
  const feed = code('src/components/feed/VerticalFeedItem.tsx');
  check('le fil le passe', feed.includes('referenceState={post.reference_state}'));

  const detail = code('src/app/(post)/[id].tsx');
  check('le détail aussi', detail.includes('referenceState={post.reference_state}'));

  const api = code('src/features/feed/feed.api.ts');
  check('l\'API du fil le lit', api.includes('reference_state: item.referenceState ?? null'));
});

// ---- 5.2, la chaîne serveur -----------------------------------------------

scenario('content-service suit la mise à jour et l\'annulation', (check) => {
  const consumer = serverCode(
    'content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/messaging/EventLifecycleConsumer.java');

  check('les deux types d\'événement sont consommés',
    consumer.includes('"event.updated"') && consumer.includes('"event.cancelled"'));
  check('un groupe de consommateurs à part',
    consumer.includes('content-service}-event-lifecycle'));
  check('un message sans date est ignoré', consumer.includes('NO_OCCURRED_AT'));
  check('la publication est reprojetée dans le fil',
    consumer.includes('outbox.append("content.post.updated"'));

  const post = serverCode(
    'content-service/src/main/java/com/yeyamo_mobile/api/content_service/domain/model/Post.java');
  check('un message plus ancien est refusé', post.includes('occurredAt.isAfter(referenceUpdatedAt)'));
  check('la légende n\'est jamais réécrite',
    !/applyReferenceUpdate[\s\S]{0,400}caption=/.test(post));
  check('l\'annulation ne supprime rien',
    !/applyReferenceCancellation[\s\S]{0,300}(deletedAt|archivedAt|mediaIds\.clear)/.test(post));
  check('une couverture nulle ne vide pas la galerie',
    post.includes('if(coverMediaId!=null){mediaIds.clear();'));
});

scenario('Le fil apprend l\'état, et le rend', (check) => {
  const consumer = serverCode(
    'feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/infrastructure/messaging/FeedEventConsumer.java');
  check('la projection lit referenceState', consumer.includes('text(payload, "referenceState", null)'));

  const query = serverCode(
    'feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/application/FeedQueryService.java');
  check('la requête le rend', query.includes('p.referenceState()'));

  // Les INSTRUCTIONS seules : le commentaire de ce fichier cite la convention
  // « pas de TIMESTAMPTZ », donc le lire en entier trouverait ce qu'il ecarte.
  const migration = readServer('feed-service/src/main/resources/db/migration/V13__feed_reference_state.sql')
    .split('\n').filter((line) => !line.trim().startsWith('--')).join('\n');
  check('la migration est idempotente', migration.includes('ADD COLUMN IF NOT EXISTS'));
  check('et portable : pas de TIMESTAMPTZ', !migration.includes('TIMESTAMPTZ'));
  check('elle ne supprime rien', !/\bDELETE\b|\bTRUNCATE\b/.test(migration));
});

// ---- 5.1, l'invitation sans compte ----------------------------------------

scenario('La réponse ne dit plus si une adresse a un compte', (check) => {
  const controller = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/PartnerTicketController.java');

  check('la réponse a une fabrique unique', controller.includes('public static StaffByEmailResponse sent('));
  check('elle ne porte ni identifiant ni nom',
    controller.includes('return new StaffByEmailResponse(null,null,eventId,role,"SENT");'));

  const service = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java');
  /*
   * TROIS depuis H2 1.4, et non plus deux : `inviteByHandle` rend la même
   * fabrique que les deux chemins de `invite`. Ce que la vérification tient est
   * inchangé — aucun chemin ne construit sa propre réponse —, et c'est ce que
   * cette forme exprime désormais, plutôt qu'un compte à figer.
   */
  const built = (service.match(/new StaffByEmailResponse\(/g) ?? []).length;
  check('aucun chemin ne construit sa propre réponse', built === 0, `constructions directes : ${built}`);
  check('les chemins rendent tous la même fabrique',
    (service.match(/StaffByEmailResponse\.sent\(/g) ?? []).length === 3);
  check('une adresse sans compte est gardée', service.includes('rememberForLater('));
  check('et un courriel part', service.includes('publishStaffInvitationPending('));

  /*
   * H2 1.4 : le message a quitté l'écran pour la règle partagée. L'écran du
   * tableau de bord et l'étape « Équipe » du parcours de création lisent le même
   * `teamInviteSentMessage`, donc la phrase ne peut plus diverger entre les deux.
   */
  const rule = code('src/features/partner-events/team-invite.ts');
  check('la phrase couvre les deux cas sans les distinguer',
    rule.includes("Si cette adresse a déjà un compte YeYamo") && rule.includes('Sinon'));
  const screen = code('src/app/(partner-dashboard)/events/[id]/staff.tsx');
  check('l\'écran passe par le composant partagé', screen.includes('<EventTeamInvite eventId={eventId} />'));
  check('et ne nomme plus le compte trouvé', !screen.includes('invited.displayName'));
});

scenario('L\'adresse n\'est jamais conservée, ni journalisée', (check) => {
  const migration = readServer('ticket-service/src/main/resources/db/migration/V10__pending_staff_invitations.sql');
  const statements = migration.split('\n').filter((line) => !line.trim().startsWith('--')).join('\n');

  check('la table garde une empreinte', statements.includes('email_hash VARCHAR(64)'));
  check('et aucune colonne d\'adresse', !/\bemail\b(?!_hash)/.test(statements));
  check('elle est idempotente', statements.includes('CREATE TABLE IF NOT EXISTS'));
  check('portable : pas de TIMESTAMPTZ', !statements.includes('TIMESTAMPTZ'));
  check('aucun index partiel', !/CREATE INDEX[\s\S]*WHERE/.test(statements));

  const service = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java');
  // Les lignes de journal de ce service, et ce qu'elles portent.
  const logged = service.split('\n').filter((line) => line.includes('log.info') || line.includes('log.warn'));
  check('aucune ligne de journal ne porte l\'adresse',
    logged.every((line) => !line.includes('email')), logged.join(' | '));

  const consumer = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/PendingStaffInvitationConsumer.java');
  const consumerLogs = consumer.split('\n').filter((line) => line.includes('log.info') || line.includes('log.warn'));
  check('le consommateur non plus',
    consumerLogs.every((line) => !line.includes('email')), consumerLogs.join(' | '));
});

scenario('L\'invitation devient une affectation, avec la fenêtre de T2-C', (check) => {
  const consumer = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/PendingStaffInvitationConsumer.java');

  check('il écoute la création de compte', consumer.includes('"user.created".equals(eventType)'));
  check('la correspondance se fait sur l\'empreinte', consumer.includes('InvitedEmail.hash(email)'));
  check('la fenêtre est celle de T2-C',
    consumer.includes('StaffInvitationService.DOORS_OPEN_BEFORE_START')
      && consumer.includes('StaffInvitationService.GRACE_AFTER_END'));
  check('une invitation expirée ne donne rien', consumer.includes('STAFF_INVITATION_EXPIRED'));
  check('un échec n\'arrête pas l\'inscription', consumer.includes('STAFF_INVITATION_POSTPONED'));
  check('le compte est notifié', consumer.includes('outbox.publishStaffInvited('));

  const templates = readServer(
    'notification-service/src/main/resources/db/migration/V15__pending_staff_invitation_templates.sql');
  check('le courriel porte le texte demandé',
    templates.includes("Vous êtes invité à rejoindre l''équipe de contrôle de {{eventTitle}} sur YeYamo. Créez votre compte avec cette adresse pour accéder au scan."));
  check('la migration est idempotente sur la clé métier',
    templates.includes('ON CONFLICT (event_type, channel, locale) DO NOTHING'));
});

runAll();
