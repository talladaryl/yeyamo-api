/**
 * CP 8 — des noms, pas des identifiants.
 *
 * <p>Constat de Daryl : « 52 vous avez reçu un message », « 1 vous avez un
 * nouvel abonné ».</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>Les modèles substituaient des identifiants bruts — `{{senderId}}`,
 *       `{{userId}}`, `{{reportId}}` — parce qu'aucun événement ne porte de nom
 *       et qu'aucune route ne permettait d'en résoudre un sans jeton de
 *       visiteur. (Corrigé côté serveur : migration `V12`,
 *       `ActorNameResolver`.)</li>
 *   <li>`PushChannelSender` ÉCRASAIT le corps rendu par « Vous avez reçu un
 *       nouveau message » : même avec un nom dans le modèle, la poussée ne
 *       nommait personne.</li>
 *   <li>Côté application, `mapNotification` ne remplissait jamais `user` : la
 *       liste n'affichait ni avatar ni nom, seulement une icône.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_notification_names.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const { createRunner } = require('./_test_bootstrap');

const { actorIdOf, actorIdsOf } =
  require(PROJECT_ROOT + '/src/features/notifications/notification-actor.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8');
}

// ---------------------------------------------------------------------------
// Qui est l'auteur
// ---------------------------------------------------------------------------

scenario('L\'auteur est lu dans la charge utile, champ par champ', (check) => {
  check('un message : senderId',
    actorIdOf('messaging.message.sent', { senderId: '52', conversationId: 'c1' }) === '52');
  check('un message de groupe aussi',
    actorIdOf('messaging.group.message.sent', { senderId: '52' }) === '52');
  check('un abonnement : followerAuthUserId',
    actorIdOf('social.followed', { followerAuthUserId: '52', followerId: 'f1' }) === '52');
  check('une mention j\'aime : userId',
    actorIdOf('interaction.like.added', { postId: 'p1', userId: '52' }) === '52');
  check('une réponse : authorId',
    actorIdOf('interaction.comment.created', { authorId: '52', postId: 'p1' }) === '52');
  check('les types produit du mobile aussi',
    actorIdOf('MESSAGE_RECEIVED', { senderId: '52' }) === '52'
      && actorIdOf('POST_LIKED', { userId: '52' }) === '52');
});

scenario('Ce qui n\'a pas d\'auteur n\'en invente pas', (check) => {
  check('une décision partenaire', actorIdOf('partner.approved', { ownerUserId: '7' }) === null);
  check('un rappel d\'événement', actorIdOf('EVENT_INVITATION_CREATED', { eventId: 'e1' }) === null);
  check('un type absent', actorIdOf(null, { senderId: '52' }) === null);
  check('une charge utile absente', actorIdOf('messaging.message.sent', null) === null);
  check('un champ vide ne compte pas',
    actorIdOf('messaging.message.sent', { senderId: '   ' }) === null);
  check('un identifiant numérique est accepté',
    actorIdOf('messaging.message.sent', { senderId: 52 }) === '52');
});

scenario('Un seul lot d\'identités pour toute la page', (check) => {
  const page = [
    { type: 'messaging.message.sent', target_metadata: { senderId: '52' } },
    { type: 'messaging.message.sent', target_metadata: { senderId: '52' } },
    { type: 'social.followed', target_metadata: { followerAuthUserId: '7' } },
    { type: 'partner.approved', target_metadata: { ownerUserId: '9' } },
  ];
  const ids = actorIdsOf(page);
  check('deux identifiants distincts, sans doublon', ids.length === 2, ids.join(','));
  check('et pas celui d\'un événement sans auteur', !ids.includes('9'));
});

// ---------------------------------------------------------------------------
// L'affichage
// ---------------------------------------------------------------------------

scenario('La liste affiche enfin un nom, un avatar et le badge', (check) => {
  const hook = read('src/features/notifications/useNotifications.ts');
  check('les identités sont résolues à l\'affichage',
    hook.includes('socialApi.resolveContentAuthorIdentities(actorIds)'));
  check('un échec ne fait rien perdre',
    /catch \{\s*\n\s*return notifications;/.test(hook));
  /*
   * T2-A 1.2. Les deux regles sont parties dans la resolution partagee.
   *
   * <p>Ce hook recomposait « Compte supprime » et la regle du badge pour lui
   * seul -- une troisieme copie, a cote de celles du fil et des stories. Il
   * delegue desormais, et les deux regles sont verifiees la ou elles vivent.</p>
   */
  check('les notifications passent par la resolution partagee',
    hook.includes('mapAuthorIdentity(identity.authUserId, identity)'));
  const resolver = read('src/features/social/author-identity.ts');
  check('un compte supprimé y est nommé comme tel',
    resolver.includes("DELETED_ACCOUNT_NAME = 'Compte supprimé'"));
  check('et ne porte jamais de badge',
    resolver.includes('certified: reachable && identity.certified === true'));

  const row = read('src/components/profile/NotificationItem.tsx');
  check('l\'avatar rond est affiché quand il existe', row.includes('<Avatar'));
  // T2-D D1 : le badge suit le nom, et sa taille est nommée (`sm` = 14) plutôt
  // qu'un nombre libre — six valeurs différentes circulaient avant.
  check('le badge certifié suit le nom', row.includes('<CertifiedBadge size="sm" />'));
});

// ---------------------------------------------------------------------------
// Le serveur, vu d'ici
// ---------------------------------------------------------------------------

scenario('La poussée n\'écrase plus le message rendu', (check) => {
  const sender = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/channel/PushChannelSender.java');
  check('le corps envoyé est celui du modèle',
    sender.includes('payload.put("body",notification.body());'));
  check('le texte générique a disparu du code',
    !/payload\.put\("body",notification\.eventType\(\)\.equals/.test(sender));
  check('un message de groupe garde le type de poussée du message',
    sender.includes('"messaging.message.sent","messaging.group.message.sent"->"MESSAGE_RECEIVED"'));
});

scenario('Le repli est un mot, et la notification part quand même', (check) => {
  const resolver = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/ActorNameResolver.java');
  check('le repli est « Quelqu\'un »', resolver.includes('UNKNOWN_ACTOR = "Quelqu\'un"'));
  check('des délais courts sont posés',
    resolver.includes('setConnectTimeout') && resolver.includes('setReadTimeout'));
  check('un cache court évite la rafale', resolver.includes('cache-ttl-minutes'));
  check('aucun nom ni identifiant n\'est journalisé',
    !/log\.(info|warn|error)\([^)]*\b(name|displayName|authUserId)\b\s*\)/.test(resolver));
  check('seuls des nombres sont journalisés',
    resolver.includes('requested={} resolved={}'));
});

scenario('Aucune donnée personnelle ne part dans un journal', (check) => {
  const policy = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/EventNotificationPolicy.java');
  check('la politique ne journalise pas l\'auteur',
    !/log\./.test(policy) || !/actorName/.test(policy.replace(/\/\*[\s\S]*?\*\//g, '')));
  const resolver = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/ActorNameResolver.java');
  check('ni l\'adresse e-mail', !resolver.includes('email'));
});

runAll();
