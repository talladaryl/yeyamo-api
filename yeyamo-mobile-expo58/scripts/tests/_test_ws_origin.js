/**
 * T2-A 8 — la connexion temps réel refusée en continu.
 *
 * <p>Constat du journal serveur : `api-gateway SecurityHardeningFilter
 * security_request_rejected code=ORIGIN_NOT_ALLOWED method=GET
 * path=/ws/messaging`, sans discontinuer, pour le client mobile.</p>
 *
 * <p>Cause racine : React Native ne permet pas d'omettre l'en-tête `Origin` sur
 * une WebSocket. Son module le CALCULE depuis l'URL — `wss://api.exemple`
 * devient `https://api.exemple` — et l'envoie toujours, sur Android comme sur
 * iOS, en Expo Go comme en build natif. Le téléphone annonçait donc l'origine de
 * l'API elle-même, absente de `yeyamo.security.allowed-origins`, qui ne liste
 * que des origines de NAVIGATEUR (la console d'administration).</p>
 *
 * <p>C7 avait déjà rencontré ce refus et n'avait fait qu'élargir l'échelle de
 * reconnexion pour cesser d'inonder le journal : le commentaire de
 * `reverb.client.ts` le dit encore. La cause, elle, n'avait pas été traitée.</p>
 *
 * Exécution :  node scripts/tests/_test_ws_origin.js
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
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Partie 5 : l'ouverture d'un bloc est ancrée au DÉBUT DE LIGNE.
 *
 * `SecurityConfig.java` de la passerelle contient des motifs de chemin écrits en
 * littéraux — "/**" entre autres — et une expression régulière ne distingue pas un
 * "/*" dans une chaîne d'un vrai début de commentaire. Elle appariait donc ce
 * littéral avec la fin d'un commentaire situé plus loin et avalait au passage la
 * règle que ce harnais vérifie. Le défaut était LATENT : il a suffi d'ajouter un
 * commentaire dans ce fichier (W.2) pour déplacer l'appariement et faire
 * disparaître `"/ws/messaging".equals(path)`. Tous les vrais commentaires y
 * commencent une ligne ; aucun littéral de chemin ne le fait.
 */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
function serverCode(relative) {
  return strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));
}

const FILTER = 'security-hardening-starter/src/main/java/com/yeyamo/security/hardening/SecurityHardeningFilter.java';
const PROPERTIES = 'security-hardening-starter/src/main/java/com/yeyamo/security/hardening/HardeningProperties.java';

// ---------------------------------------------------------------------------
// La règle, et ses bornes
// ---------------------------------------------------------------------------

scenario('La poignée de main même-origine est acceptée, et elle seule', (check) => {
  const filter = serverCode(FILTER);
  check('la règle existe', /sameOriginWebSocketHandshake\(request, origin\)/.test(filter));
  check('elle exige une poignée de main WebSocket',
    /"websocket"\.equalsIgnoreCase\(request\.getHeader\("Upgrade"\)\)/.test(filter));
  check('elle exige un chemin déclaré',
    /properties\.getWebsocketPaths\(\)\.contains\(uri\)/.test(filter));
  check('elle exige une égalité stricte avec notre propre origine',
    /self\.equalsIgnoreCase\(origin\)/.test(filter));
  check('la liste des origines autorisées reste consultée d\'abord',
    /!allowedOrigin\(origin\) && !sameOriginWebSocketHandshake/.test(filter));
});

scenario('La liste des chemins est fermée par défaut et configurable', (check) => {
  const properties = serverCode(PROPERTIES);
  check('un seul chemin par défaut',
    /websocketPaths = new ArrayList<>\(List\.of\("\/ws\/messaging"\)\)/.test(properties));
  check('elle est configurable', /setWebsocketPaths\(List<String> websocketPaths\)/.test(properties));
});

scenario('L\'origine de la requête est calculée derrière le proxy', (check) => {
  const filter = serverCode(FILTER);
  check('l\'hôte public est lu', /X-Forwarded-Host/.test(filter));
  check('seulement si la configuration le dit',
    /if \(properties\.isTrustForwardedProto\(\)\) \{\n\s*host = firstHeaderValue\(request\.getHeader\("X-Forwarded-Host"\)\);/.test(filter));
  check('un en-tête à plusieurs valeurs est réduit au premier',
    /value\.split\(","\)\[0\]\.trim\(\)/.test(filter));
  check('le schéma suit la même règle que HSTS', /isSecure\(request\) \? "https:\/\/" : "http:\/\/"/.test(filter));
});

// ---------------------------------------------------------------------------
// Le client mobile n'a pas changé
// ---------------------------------------------------------------------------

scenario('Le client mobile reste inchangé : la correction est côté serveur', (check) => {
  const client = read('src/services/socket/reverb.client.ts');
  check('aucun en-tête n\'est forcé', !/headers:\s*\{/.test(client));
  check('le jeton voyage dans la trame CONNECT', /Authorization:Bearer \$\{this\.token\}/.test(client));
  check('les sous-protocoles STOMP sont conservés',
    /\['v12\.stomp', 'v11\.stomp'\]/.test(client));
});

scenario('L\'authentification reste à la poignée de main STOMP, jamais par cookie', (check) => {
  const gateway = serverCode('api-gateway/src/main/java/com/yeyamo_mobile/api/api_gateway/config/SecurityConfig.java');
  check('la Gateway ne fait qu\'ouvrir le tunnel', /"\/ws\/messaging"\.equals\(path\)/.test(gateway));
  const client = read('src/services/socket/reverb.client.ts');
  check('aucun cookie n\'est envoyé', !/document\.cookie|credentials:/.test(client));
});

// ---------------------------------------------------------------------------
// 8.3 — les événements temps réel de C6c arrivent toujours
// ---------------------------------------------------------------------------

scenario('Une fois connecté, tous les événements arrivent sur une seule destination', (check) => {
  const client = read('src/services/socket/reverb.client.ts');
  check('un seul abonnement', /destination:\/user\/queue\/messaging/.test(client));
  check('chaque type est distribué sans filtre',
    /handler\(envelope\.eventType, envelope\.payload\)/.test(client));
  check('une trame illisible n\'interrompt pas le flux', /\} catch \{/.test(client));
  check('le battement de cœur est entretenu', /startHeartbeat\(\)/.test(client));
});

scenario('Les sept gestes de C6c sont toujours publiés par le serveur', (check) => {
  const service = serverCode('messaging-service/src/main/java/com/yeyamo_mobile/api/messaging_service/application/MessagingApplicationService.java');
  const expected = [
    'messaging.message.edited',
    'messaging.message.deleted',
    'messaging.message.pinned',
    'messaging.message.unpinned',
    'messaging.member.blocked',
    'messaging.member.left',
    'messaging.member.removed',
  ];
  for (const type of expected) {
    check(type, service.includes(`events.publish("${type}"`));
  }
});

runAll();
