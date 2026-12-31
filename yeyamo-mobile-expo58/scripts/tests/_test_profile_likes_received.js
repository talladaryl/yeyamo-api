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
  const component = strip(read('src/components/profile/ProfileCounters.tsx'));
  /*
   * G3 R55 — la règle de P4 est RÉVISÉE, et il faut dire pourquoi.
   *
   * <p>P4 avait fait remplacer « Publications » par « J'aime », pour une raison
   * juste : `publications_count` valait la taille de la page déjà chargée, donc
   * un chiffre faux. R55 demande les QUATRE compteurs — Publications, Abonnés,
   * Abonnements, J'aime reçus — et « Publications » revient donc, mais avec un
   * VRAI total compté par content-service (`GET /posts/authors/{id}/count`).</p>
   *
   * <p>Ce qui comptait dans P4 est conservé mot pour mot : les j'aime reçus
   * viennent d'une requête agrégée du serveur, jamais d'un recompte local. Ce
   * qui change, c'est seulement que « Publications » n'est plus un chiffre
   * faux — donc plus une raison de le cacher.</p>
   */
  check('« J’aime reçus » est bien là', /label="J’aime reçus"/.test(component));
  check('« Publications » est revenue, avec les quatre', /label="Publications"/.test(component));
  check('les deux écrans passent par le composant partagé',
    /<ProfileCounters/.test(profile));
  check('les j’aime viennent toujours du total agrégé du serveur',
    /likesReceived=\{stats\.data\?\.likes_received_count \?\? null\}/.test(profile));
  // La regle de fond de P4 : JAMAIS un recompte local.
  check('aucun recompte local des j’aime',
    !/likes_received_count: [a-z]+\.(data|length)/.test(profile));
  check('et les publications viennent du comptage serveur, pas de la page',
    /publications=\{publicationCount\}/.test(profile)
      && /counters\.data\?\.publications/.test(profile));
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

  /*
   * G3 R55. Le formateur a DEMENAGE, il n'a pas disparu : il vit maintenant dans
   * `ProfileCounters`, le composant partage par les deux ecrans. C'est le point
   * de la correction -- il y avait deux formateurs, un par ecran.
   */
  const component = strip(read('src/components/profile/ProfileCounters.tsx'));
  check('le composant partagé utilise le format français', /formatCompteFr\(value\)/.test(component));
  check('l\'ancien abrègement K a disparu des deux écrans',
    !/\$\{\(value \/ 1000\)\.toFixed/.test(strip(read('src/app/(tabs)/profile.tsx')))
      && !/\$\{\(value \/ 1000\)\.toFixed/.test(strip(read('src/app/(profile)/[username].tsx'))));
  check('et plus aucun écran ne formate lui-même',
    !/formatCompteFr\(/.test(strip(read('src/app/(tabs)/profile.tsx'))));
});

runAll();
