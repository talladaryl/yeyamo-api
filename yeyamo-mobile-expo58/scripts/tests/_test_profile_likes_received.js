/**
 * P4 — Le profil affiche les « j'aime » reçus, et non le nombre de publications.
 *
 * <p><strong>Ce qu'il affichait.</strong> « Abonnements · Abonnés · Publications ».
 * Et « Publications » ne venait même pas du serveur : `profile.api.ts` posait
 * `publications_count: 0` et l'écran recalculait la taille de la page déjà
 * chargée. Un nombre de publications ne dit rien de ce qu'un compte apporte.</p>
 *
 * <p>Le nombre abrégé, lui, s'écrivait « 1.5K » : un point décimal et un K
 * majuscule, deux conventions anglaises dans une interface française.</p>
 *
 * Exécution :  node scripts/tests/_test_profile_likes_received.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const { formatCompteFr } = require(PROJECT_ROOT + '/src/utils/format.ts');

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

scenario('ProfileShowsTotalLikesReceivedTest — la statistique a changé', (check) => {
  const profile = strip(read('src/app/(tabs)/profile.tsx'));
  check('« J’aime » remplace « Publications »', /label="J’aime"/.test(profile));
  check('la statistique « Publications » a disparu', !/label="Publications"/.test(profile));
  check('elle lit le total venu du serveur', /stats\.data\?\.likes_received_count \?\? null/.test(profile));
  check('et non un recompte local', !/<Stat value=\{publicationCount\}/.test(profile));
});

scenario('La source de vérité est interaction-service, en une requête agrégée', (check) => {
  const repository = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/infrastructure/persistence/SpringRelationRepository.java');
  check('un seul comptage sur un lot', /select count\(r\) from RelationEntity r/.test(repository));
  check('filtré sur le type LIKE par le paramètre', /where r\.type = :type and r\.postId in :postIds/.test(repository));

  const service = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/application/LikesReceivedService.java');
  check('le service compte sur le lot entier', /relations\.countOnPosts\(postIds, RelationType\.LIKE\)/.test(service));
  check('il ne compte jamais publication par publication', !/for \(UUID postId/.test(service));
  check('les identifiants viennent de content-service', /posts\.publishedPostIdsOf\(key\)/.test(service));

  const content = serverCode('content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/InternalPostController.java');
  check('la route interne existe', /@GetMapping\("\/author\/\{authorId\}\/published-ids"\)/.test(content));
  check('elle ne rend que des identifiants', /record AuthorPostIdsResponse\(String authorId, java\.util\.List<UUID> postIds\)/.test(content));

  const repo = serverCode('content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/persistence/SpringPostRepository.java');
  check('la requête est une projection, pas un chargement d\'entités',
    /select p\.id from PostEntity p/.test(repo));
  check('les brouillons sont exclus', /p\.status = :status/.test(repo));
});

scenario('Le total est mis en cache et invalidé à chaque j\'aime', (check) => {
  const service = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/application/LikesReceivedService.java');
  check('la lecture passe par le cache', /cache\.get\(key\)\.orElseGet/.test(service));
  check('un zéro provisoire n\'est pas mis en cache', /if \(postIds\.isEmpty\(\)\) \{[\s\S]{0,400}?return 0L;/.test(service));

  const commands = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/application/InteractionCommandService.java');
  check('un j\'aime posé invalide', /_PERSISTED/.test(commands) && /if\(type==RelationType\.LIKE\)invalidateLikesReceived\(postId\)/.test(commands));
  check('un j\'aime retiré aussi',
    (commands.match(/invalidateLikesReceived\(postId\)/g) ?? []).length >= 2);
  check('c\'est le total de l\'AUTEUR qui est effacé', /likesReceived\.invalidate\(authorPosts\.ownerOf\(postId\)\)/.test(commands));
  // Le `strip` retire les commentaires : on vérifie la garde elle-même.
  check('une panne du voisin ne fait pas échouer le j\'aime',
    /try\{likesReceived\.invalidate\(authorPosts\.ownerOf\(postId\)\);\}/.test(commands)
    && /catch\(RuntimeException ignored\)/.test(commands));

  const cache = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/infrastructure/cache/RedisLikesReceivedCacheAdapter.java');
  check('la clé est par compte', /"interaction:user:" \+ authorId \+ ":likes-received"/.test(cache));
  check('une panne de Redis n\'est jamais une erreur', (cache.match(/catch \(RuntimeException failure\)/g) ?? []).length === 3);
});

scenario('La visibilité suit celle du reste du profil', (check) => {
  const controller = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/interfaces/rest/InteractionController.java');
  check('chacun lit son propre total par une route dédiée', /@GetMapping\("\/me\/likes-received"\)/.test(controller));
  check('le total d\'un autre compte passe par le filtre de blocage',
    /hiddenAuthors\.hiddenFor\(viewer\)\.contains\(userId\)/.test(controller));
  check('un compte bloqué ne lit rien', /return new LikesReceivedResponse\(userId,0L\)/.test(controller));
  check('la réponse ne porte qu\'un identifiant et un nombre',
    /record LikesReceivedResponse\(String userId,long likesReceived\)/.test(controller));

  const api = code('src/features/profile/profile.api.ts');
  check('l\'application interroge sa propre route', /'\/interactions\/me\/likes-received'/.test(api));
  check('les deux requêtes partent en parallèle', /await Promise\.all\(\[/.test(api));
  check('un échec n\'efface pas les deux autres chiffres', /\.catch\(\(\) => null\)/.test(api));
});

scenario('Le nombre est abrégé à la française au-delà de mille', (check) => {
  check('sous mille, le nombre entier', formatCompteFr(999) === '999');
  check('1200 devient « 1,2 k »', formatCompteFr(1200) === '1,2 k');
  check('jamais « 1,0 k »', formatCompteFr(1000) === '1 k');
  check('jamais un point décimal', !String(formatCompteFr(1200)).includes('.'));
  check('jamais un K majuscule', !/K/.test(String(formatCompteFr(1200))));
  check('au-delà du million, « 1,5 M »', formatCompteFr(1_500_000) === '1,5 M');
  check('une valeur absente rend un tiret',
    formatCompteFr(null) === '—' && formatCompteFr(undefined) === '—');
  check('une valeur aberrante aussi', formatCompteFr(-5) === '—' && formatCompteFr(Number.NaN) === '—');

  const profile = strip(read('src/app/(tabs)/profile.tsx'));
  check('la statistique utilise le format partagé', /formatCompteFr\(value\)/.test(profile));
  check('l\'ancien abrègement a disparu', !/\$\{\(value \/ 1000\)\.toFixed\(1\)\}K/.test(profile));
});

runAll();
