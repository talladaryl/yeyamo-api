/**
 * T2-A 1.1 à 1.4 — un compte ACTIF n'est jamais « indisponible ».
 *
 * <p>Constat de production : les huit publications du compte auth 4
 * résolvaient `resolvedAuthorId = null` et affichaient « Profil indisponible »,
 * sans photo, pour tous les autres comptes. Son profil est pourtant `ACTIVE` —
 * seule sa visibilité est `FOLLOWERS_ONLY`.</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>`UserProfile.isVisibleTo` exigeait `visibility == PUBLIC` et décidait à
 *       la fois du NOM et du CONTENU ; `AccountState.of` s'en servait pour
 *       masquer l'identité. (Corrigé côté serveur : `isNamedTo`.)</li>
 *   <li>Trois fonctions résolvaient l'auteur, chacune à sa façon : le fil
 *       repliait sur « Profil indisponible », la story sur `fallbackUser`, qui
 *       compose « Utilisateur 4 » — un identifiant interne —, et les
 *       notifications n'affichaient rien.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_author_identity.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const {
  mapAuthorIdentity,
  isAuthorReachable,
  UNKNOWN_ACCOUNT_NAME,
  UNAVAILABLE_ACCOUNT_NAME,
  DELETED_ACCOUNT_NAME,
} = require(PROJECT_ROOT + '/src/features/social/author-identity.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  // Fins de ligne normalisées : ces fichiers mêlent LF et CRLF selon l'outil qui
  // les a écrits, et une recherche multi-lignes s'y casserait.
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/**
 * Le code serveur SEUL.
 *
 * <p>Les javadoc de ce lot citent le code qu'elles remplacent — « le filtre
 * `p.visibility = :visibility` a ete RETIRE » — donc une recherche sur le
 * fichier brut trouverait ce qu'elle cherche à écarter.</p>
 */
function serverCode(relative) {
  return readServer(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//'))
    .join('\n');
}
/** Le corps d'une methode Java, de sa signature a la ligne de fermeture. */
function javaMethod(relative, signature) {
  const source = serverCode(relative);
  const start = source.indexOf(signature);
  if (start < 0) return '';
  const end = source.indexOf('\n    }', start);
  return source.slice(start, end < 0 ? source.length : end);
}
/** Le code seul : les commentaires citent les mêmes libellés que le code. */
function code(relative) {
  return read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//'))
    .join('\n');
}

const ACTIVE_IDENTITY = {
  profileId: '21e30b0e-bffc-443a-951d-6ce7bdf680d9',
  authUserId: '4',
  displayName: 'Ancien compte',
  avatarUrl: 'https://cdn.example/a.jpg',
  isFollowing: false,
  accountState: 'ACTIVE',
  certified: true,
};

// ---------------------------------------------------------------------------
// La résolution, une seule fois pour tout
// ---------------------------------------------------------------------------

scenario('Un compte actif garde son nom, son avatar et son badge', (check) => {
  const author = mapAuthorIdentity('4', ACTIVE_IDENTITY);
  check('le profil est ouvrable', author.id === ACTIVE_IDENTITY.profileId);
  check('le nom est celui du serveur', author.display_name === 'Ancien compte');
  check('l\'avatar est conservé', author.avatar_url === 'https://cdn.example/a.jpg');
  check('le badge est conservé', author.certified === true);
  check('l\'auteur est joignable', isAuthorReachable(author) === true);
});

scenario('Un compte sans identité rendue n\'affiche jamais un identifiant', (check) => {
  const author = mapAuthorIdentity('4', undefined);
  check('le nom de repli est lisible', author.display_name === UNKNOWN_ACCOUNT_NAME);
  check('ce n\'est pas « Utilisateur 4 »', !/Utilisateur/.test(author.display_name));
  check('l\'identifiant n\'apparaît pas dans le nom', !author.display_name.includes('4'));
  check('le nom n\'est jamais vide', typeof author.display_name === 'string' && author.display_name.length > 0);
  check('aucun profil à ouvrir', isAuthorReachable(author) === false);
  check('aucun badge', author.certified === false);
});

scenario('Un compte masqué et un compte effacé gardent leur traitement', (check) => {
  const masked = mapAuthorIdentity('55', { ...ACTIVE_IDENTITY, authUserId: '55', profileId: null, accountState: 'UNAVAILABLE', displayName: UNAVAILABLE_ACCOUNT_NAME });
  check('un compte masqué reste « Profil indisponible »', masked.display_name === UNAVAILABLE_ACCOUNT_NAME);
  check('sans avatar', masked.avatar_url === null);
  check('sans badge', masked.certified === false);
  const deleted = mapAuthorIdentity('54', { ...ACTIVE_IDENTITY, authUserId: '54', accountState: 'DELETED', displayName: 'Peu importe' });
  check('un compte effacé reste « Compte supprimé »', deleted.display_name === DELETED_ACCOUNT_NAME);
  check('sans avatar non plus', deleted.avatar_url === null);
});

scenario('Un nom vide rendu par le serveur ne produit jamais un nom vide', (check) => {
  const blank = mapAuthorIdentity('4', { ...ACTIVE_IDENTITY, displayName: '   ' });
  check('le repli prend le relais', blank.display_name === UNKNOWN_ACCOUNT_NAME);
  const blankMasked = mapAuthorIdentity('4', { ...ACTIVE_IDENTITY, displayName: '', accountState: 'UNAVAILABLE' });
  check('un compte masqué garde son libellé', blankMasked.display_name === UNAVAILABLE_ACCOUNT_NAME);
});

// ---------------------------------------------------------------------------
// Une seule résolution, plus trois
// ---------------------------------------------------------------------------

scenario('Le fil, les stories et les notifications partagent la même fonction', (check) => {
  const feed = code('src/features/feed/feed.api.ts');
  const story = code('src/features/story/story.api.ts');
  const notifications = code('src/features/notifications/useNotifications.ts');
  check('le fil délègue', /return mapAuthorIdentity\(authUserId, identity\);/.test(feed));
  check('les stories délèguent', /return mapAuthorIdentity\(story\.authorId, identity\);/.test(story));
  check('les notifications délèguent', /mapAuthorIdentity\(identity\.authUserId, identity\)/.test(notifications));
  check('la story n\'appelle plus fallbackUser pour un auteur',
    !/fallbackUser\(story\.authorId\)/.test(story));
  check('aucune des trois ne recompose « Profil indisponible »',
    !/display_name: 'Profil indisponible'/.test(feed)
      && !/display_name: 'Profil indisponible'/.test(story)
      && !/display_name: 'Profil indisponible'/.test(notifications));
});

// ---------------------------------------------------------------------------
// La règle, côté serveur
// ---------------------------------------------------------------------------

scenario('Le serveur ne masque plus un profil sur sa seule visibilité', (check) => {
  const profile = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/domain/model/UserProfile.java');
  const state = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/domain/model/AccountState.java');
  const graph = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/SocialGraphService.java');
  check('le domaine distingue le nom du contenu', /public boolean isNamedTo\(String requesterAuthUserId\)/.test(profile));
  check('isVisibleTo existe toujours, pour le contenu', /public boolean isVisibleTo\(String requesterAuthUserId\)/.test(profile));
  check('l\'état du compte s\'appuie sur isNamedTo', /profile\.isNamedTo\(viewerAuthUserId\)/.test(state));
  check('le lot d\'identités filtre sur isNamedTo', /profile\.isNamedTo\(viewerAuthUserId\)/.test(graph));
  check('le lot d\'identités ne filtre plus sur isVisibleTo',
    !/\.filter\(profile -> profile\.isVisibleTo\(viewerAuthUserId\)\)/.test(graph));
});

scenario('La recherche trouve un compte actif, public ou non', (check) => {
  const repository = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/infrastructure/persistence/SpringDataUserProfileRepository.java');
  const adapter = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/infrastructure/persistence/JpaUserProfileRepositoryAdapter.java');
  check('la requête ne filtre plus la visibilité',
    !/p\.visibility = :visibility/.test(repository));
  check('elle filtre toujours le statut', /where p\.status = :status/.test(repository));
  check('l\'adaptateur appelle la nouvelle requête', /repository\.searchActive\(/.test(adapter));
});

scenario('Le rattrapage d\'identité n\'écrase rien et n\'envoie pas de bienvenue', (check) => {
  const backfill = serverCode('auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/event/UserIdentityBackfill.java');
  const outbox = serverCode('auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/event/AuthEventOutbox.java');
  const consumer = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/infrastructure/messaging/UserCreatedEventConsumer.java');
  const emitter = javaMethod(
    'auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/event/AuthEventOutbox.java',
    'public void identityBackfilled(');
  check('un type d\'événement dédié', /user\.identity_backfill/.test(outbox));
  check('il porte le marqueur de rejeu', /p\.put\("replay", true\);/.test(outbox));
  check('il ne porte ni e-mail ni téléphone',
    emitter.length > 0 && !/p\.put\("email"/.test(emitter) && !/p\.put\("phone"/.test(emitter));
  check('user-service le consomme', /user\.identity_backfill/.test(consumer));
  check('un compte de console est exclu', /CONSOLE_ROLES/.test(backfill));
  check('un compte jamais connecté est exclu', /getLastLoginAt\(\) == null/.test(backfill));
  check('une seule exécution', /marks\.existsById\(RUN_ID\)/.test(backfill));
});

// ---------------------------------------------------------------------------
// Le profil privé, côté application
// ---------------------------------------------------------------------------

scenario('Un profil privé est nommé, et son contenu est annoncé fermé', (check) => {
  const screen = code('src/app/(profile)/[username].tsx');
  check('le drapeau est lu', /profile\.content_visible === false/.test(screen));
  check('le message existe', /Ce compte est privé/.test(screen));
  check('il invite à s\'abonner', /Abonnez-vous pour voir ses publications/.test(screen));
  const api = code('src/features/social/social.api.ts');
  check('le drapeau vient du serveur', /content_visible: profile\.contentVisible !== false/.test(api));
});

scenario('Celui qui a posé le blocage peut le retirer, pas celui qui le subit', (check) => {
  const screen = code('src/app/(profile)/[username].tsx');
  check('le code du serveur est reconnu', /PROFILE_BLOCKED_BY_VIEWER/.test(screen));
  check('le titre nomme l\'auteur du blocage', /Vous avez bloqué ce compte/.test(screen));
  check('un bouton Débloquer est offert', /label="Débloquer"/.test(screen));
  check('l\'autre sens garde un refus neutre', /unavailable: \{ title: 'Profil indisponible'/.test(screen));
});

// ---------------------------------------------------------------------------
// Contrôle de sécurité : c'est le SERVEUR qui ferme le contenu
// ---------------------------------------------------------------------------

scenario('Le serveur refuse le contenu d\'un profil fermé, pas seulement l\'application', (check) => {
  const graph = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/application/SocialGraphService.java');
  check('la règle existe côté serveur', /public boolean canSeeContentOf\(String viewerAuthUserId, String authorAuthUserId\)/.test(graph));
  check('FOLLOWERS_ONLY exige un abonnement', /case FOLLOWERS_ONLY -> viewerProfileId != null/.test(graph));
  check('PRIVATE ne s\'ouvre à personne d\'autre', /case PRIVATE -> false;/.test(graph));
  check('le lot anonyme existe', /public List<String> publicContentAuthors\(List<String> authUserIds\)/.test(graph));

  const internal = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/InternalSocialVisibilityController.java');
  check('la route interne est exposée', /@GetMapping\("\/content-access"\)/.test(internal));
  check('la route de lot aussi', /@GetMapping\("\/public-authors"\)/.test(internal));

  const posts = serverCode('content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostController.java');
  check('les publications d\'un auteur sont filtrées', /if\(!users\.canSeeAuthorContent\(viewer,authorId\)\)return List\.of\(\);/.test(posts));

  const publicFeed = serverCode('feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/interfaces/rest/PublicFeedController.java');
  check('le fil public anonyme est filtré', /onlyPublicAuthors\(service\.publicFeed\(page, size\)\)/.test(publicFeed));
  check('les publications publiques d\'un auteur aussi', /onlyPublicAuthors\(service\.publicFeedByAuthor\(userId, page, size\)\)/.test(publicFeed));

  const client = serverCode('content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/client/UserServiceClient.java');
  check('une vérification impossible refuse', /throw new ContentException\("UPSTREAM_UNAVAILABLE"/.test(client));
});

scenario('Une réponse « nommée » ne porte rien de plus que ce qui est permis', (check) => {
  const dto = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/dto/UserProfileSummaryResponse.java');
  check('la biographie ne sort pas', /contentVisible \? p\.getBio\(\) : null/.test(dto));
  check('la clé de contenu non plus', /contentVisible \? p\.getAuthUserId\(\) : null/.test(dto));
  check('les abonnés non plus', /contentVisible \? followersCount : 0/.test(dto));
  check('les abonnements non plus', /contentVisible \? followingCount : 0/.test(dto));

  const screen = code('src/app/(profile)/[username].tsx');
  check('l\'application n\'affiche aucun compteur pour un compte fermé',
    /profile\.content_visible === false\n\s*\? null/.test(screen));
});

runAll();
