/**
 * T2-A 2.1 à 2.3 — une seule règle de blocage, appliquée partout.
 *
 * <p>Constat de production : auth 55 bloque auth 5 depuis le 8 décembre 2026.
 * L'abonnement était bien refusé — 403 `CANNOT_FOLLOW_BLOCKED_USER`, et c'était
 * JUSTE. Le défaut est ailleurs : la messagerie laissait les deux comptes
 * continuer d'échanger, le fil gardait les publications du compte bloqué, et ses
 * commentaires restaient lisibles.</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>Chaque surface posait sa propre question à la table `blocks` ; le
 *       résolveur d'identités et l'en-tête de profil ne la lisaient pas du
 *       tout.</li>
 *   <li>messaging-service n'avait AUCUN moyen de connaître le blocage entre
 *       comptes : son `ConversationBlockEntity` ne vaut que dans un groupe.</li>
 *   <li>Le refus était indifférencié : celui qui avait posé le blocage ne
 *       pouvait ni l'apprendre ni le retirer depuis le profil.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_block_consistency.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  // Fins de ligne normalisées : ces fichiers mêlent LF et CRLF selon l'outil qui
  // les a écrits, et une recherche multi-lignes s'y casserait.
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')).replace(/\r\n/g, '\n');
}
/** Le code seul : les javadoc de ce lot citent le code qu'elles remplacent. */
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//'))
    .join('\n');
}
function code(relative) {
  return strip(read(relative));
}
function serverCode(relative) {
  return strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));
}

// ---------------------------------------------------------------------------
// Une seule règle, côté serveur
// ---------------------------------------------------------------------------

scenario('La règle de blocage vit à un seul endroit', (check) => {
  const policy = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/BlockPolicy.java');
  check('la règle existe', /public boolean blocked\(UUID oneProfileId, UUID otherProfileId\)/.test(policy));
  check('elle est symétrique', /existsBlockInEitherDirection/.test(policy));
  check('elle sait qui a posé le blocage', /public boolean blockedByViewer\(/.test(policy));
  check('elle lit en lot pour le fil', /public Set<UUID> hiddenFor\(UUID viewerProfileId\)/.test(policy));
  check('elle ne lit JAMAIS la table des sourdines',
    !/SpringDataMuteRepository|muteRepository/.test(policy));

  const graph = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/SocialGraphService.java');
  check('l\'abonnement l\'utilise', /blockPolicy\.blocked\(followerId, followeeId\)/.test(graph));
  check('le profil l\'utilise', /blockPolicy\.blocked\(viewerProfileId, profileId\)/.test(graph));
  check('la recherche l\'utilise', /blockPolicy\.hiddenFor\(requesterId\)/.test(graph));
  check('les suggestions l\'utilisent', /blockPolicy\.hiddenFor\(userId\)/.test(graph));
  check('aucune surface ne refiltre à la main',
    !/findBlockedIds\(requesterId\)/.test(graph) && !/findBlockerIds\(requesterId\)/.test(graph));
});

scenario('L\'abonnement n\'a pas changé de règle, seulement de message', (check) => {
  const graph = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/SocialGraphService.java');
  check('le code existant est conservé', /CANNOT_FOLLOW_BLOCKED_USER/.test(graph));
  check('un code distinct pour l\'auteur du blocage', /FOLLOW_BLOCKED_BY_VIEWER/.test(graph));
  check('les deux refus restent des 403',
    /FOLLOW_BLOCKED_BY_VIEWER[\s\S]{0,200}HttpStatus\.FORBIDDEN/.test(graph)
      && /CANNOT_FOLLOW_BLOCKED_USER[\s\S]{0,200}HttpStatus\.FORBIDDEN/.test(graph));
});

// ---------------------------------------------------------------------------
// La messagerie
// ---------------------------------------------------------------------------

scenario('La messagerie interroge la même source de vérité', (check) => {
  const client = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/infrastructure/client/SocialBlockClient.java');
  check('elle lit la route interne existante', /\/internal\/users\/social\/hidden/.test(client));
  check('aucune projection locale n\'est créée', !/@Entity|JpaRepository/.test(client));
  check('le refus porte le code attendu', /new MessagingException\("MESSAGING_BLOCKED"/.test(client));
  check('le texte est neutre', /Vous ne pouvez pas échanger avec ce compte\./.test(client));
  check('une vérification impossible refuse', /BLOCKS_UNAVAILABLE/.test(client));
  check('les délais sont courts', /setReadTimeout/.test(client) && /setConnectTimeout/.test(client));
});

scenario('Les trois gestes d\'écriture sont fermés', (check) => {
  const service = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/application/MessagingApplicationService.java');
  check('ouvrir une conversation directe', /requireNotBlocked\(actor, participants\.iterator\(\)\.next\(\)\);/.test(service));
  check('ajouter dans un groupe', /requireNotBlocked\(actor, user\);/.test(service));
  check('envoyer un message', /requireNotBlockedInDirect\(id, actor\);/.test(service));
  check('seules les conversations directes sont concernées',
    /if \(c\.getType\(\) != ConversationType\.DIRECT\) return;/.test(service));
  check('la lecture n\'est jamais fermée',
    !/requireNotBlocked[\s\S]{0,80}public MessageSlice messages/.test(service));

  const handler = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/infrastructure/web/ApiExceptionHandler.java');
  check('le refus est un 403', /case "MESSAGING_BLOCKED" -> HttpStatus\.FORBIDDEN;/.test(handler));
});

// ---------------------------------------------------------------------------
// Le fil et les commentaires
// ---------------------------------------------------------------------------

scenario('Le fil et les commentaires appliquent la même règle', (check) => {
  const feed = serverCode('feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/interfaces/rest/FeedController.java');
  check('le fil filtre les auteurs bloqués', /withoutBlockedAuthors\(auth\.getName\(\)/.test(feed));
  check('le filtre est appliqué APRÈS le cache', /hiddenAuthors\.hiddenFor\(viewer\)/.test(feed));

  const comments = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/interfaces/rest/InteractionController.java');
  check('les commentaires filtrent les auteurs bloqués',
    /!hidden\.contains\(comment\.getAuthorId\(\)\)/.test(comments));
  const commentsClient = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/infrastructure/client/HiddenAuthorClient.java');
  check('un visiteur anonyme ne déclenche aucun appel',
    /viewerAuthUserId\.isBlank\(\)\) return Set\.of\(\);/.test(commentsClient));
  check('lire ne se ferme pas sur une panne : la liste part sans filtre',
    /catch \(RuntimeException unavailable\) \{[\s\S]{0,200}return Set\.of\(\);/.test(commentsClient));
});

// ---------------------------------------------------------------------------
// L'application
// ---------------------------------------------------------------------------

scenario('La saisie est remplacée par la raison, et la conversation reste lisible', (check) => {
  const chat = code('src/app/(chat)/[id].tsx');
  check('le code du serveur est reconnu', /'MESSAGING_BLOCKED'/.test(chat));
  check('la saisie est remplacée', /sendRestricted \|\| blockedExchange \?/.test(chat));
  check('le texte est exactement celui du serveur',
    /'Vous ne pouvez pas échanger avec ce compte\.'/.test(read('src/app/(chat)/[id].tsx')));
  check('aucune alerte n\'invite à réessayer', /setBlockedExchange\(true\);/.test(chat));
  check('rien n\'est masqué dans la conversation', !/blockedExchange \? null/.test(chat));
});

scenario('Le profil distingue les deux sens du blocage', (check) => {
  const screen = code('src/app/(profile)/[username].tsx');
  check('celui qui bloque l\'apprend', /Vous avez bloqué ce compte/.test(screen));
  check('et peut le retirer', /label="Débloquer"/.test(screen));
  check('celui qui subit n\'apprend rien', /unavailable: \{ title: 'Profil indisponible'/.test(screen));
  check('aucun bouton Suivre ni Message dans l\'état de refus',
    /if \(!profile\) return/.test(screen));

  const messages = require('./_i18n_phrase').FR.errors.server;
  check('le message de blocage est traduit', messages.MESSAGING_BLOCKED === "Vous ne pouvez pas échanger avec ce compte.");
});

runAll();
